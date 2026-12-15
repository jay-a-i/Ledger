package com.ledger.app.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/**
 * Single entry point to the local database. The ViewModel talks only to
 * this class; export/backup build their file contents here so the UI stays
 * free of storage details.
 */
class LedgerRepository(private val database: LedgerDatabase) {

    private val dao: LedgerDao get() = database.ledgerDao()

    fun observeAccounts(): Flow<List<AccountWithBalance>> = dao.observeAccounts()

    fun observeEntriesAsc(accountId: Long): Flow<List<LedgerEntryEntity>> =
        dao.observeEntriesAsc(accountId)

    suspend fun createAccount(name: String, initialBalancePaise: Long): Long =
        dao.insertAccount(AccountEntity(name = name, initialBalancePaise = initialBalancePaise))

    suspend fun updateAccount(accountId: Long, name: String, initialBalancePaise: Long) =
        dao.updateAccount(accountId, name, initialBalancePaise)

    suspend fun deleteAccount(accountId: Long) = dao.deleteAccountById(accountId)

    suspend fun createEntry(
        accountId: Long,
        entryDateMs: Long,
        details: String,
        creditPaise: Long,
        debitPaise: Long
    ): Long = dao.insertEntry(
        LedgerEntryEntity(
            accountId = accountId,
            entryDateMs = entryDateMs,
            details = details,
            creditPaise = creditPaise,
            debitPaise = debitPaise
        )
    )

    suspend fun updateEntry(
        entryId: Long,
        accountId: Long,
        entryDateMs: Long,
        details: String,
        creditPaise: Long,
        debitPaise: Long
    ) = dao.updateEntry(entryId, accountId, entryDateMs, details, creditPaise, debitPaise)

    suspend fun deleteEntry(entryId: Long) = dao.deleteEntryById(entryId)

    // ---- Export: CSV for one account ------------------------------------

    /**
     * Chronological CSV for one account, with the running balance after
     * each entry (same ordering rule as everywhere else: date, then id).
     */
    suspend fun buildAccountCsv(accountId: Long): String {
        val account = dao.getAccountOnce(accountId)
            ?: throw IllegalArgumentException("Account not found")
        val entries = dao.getEntriesOnce(accountId)
        val sb = StringBuilder()
        sb.appendLine("date,details,credit,debit,balance")
        var balance = account.initialBalancePaise
        for (entry in entries) {
            balance += entry.creditPaise - entry.debitPaise
            val date = Instant.ofEpochMilli(entry.entryDateMs)
                .atZone(ZoneId.systemDefault()).toLocalDateTime().toString()
            sb.appendLine(
                listOf(
                    csvField(date),
                    csvField(entry.details),
                    Money.toDecimalString(entry.creditPaise),
                    Money.toDecimalString(entry.debitPaise),
                    Money.toDecimalString(balance)
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    // ---- Backup: whole-database JSON ------------------------------------
    //
    // On-phone storage is private but fragile (uninstall, lost phone).
    // Backup/restore lets the owner keep a copy in Downloads/Drive/etc.
    // Format version 1:
    // { "app": "ledger", "version": 1, "exported_at_ms": ...,
    //   "accounts": [ { account_id, name, initial_balance_paise,
    //                   created_at_ms, entries: [ { entry_id, entry_date_ms,
    //                   details, credit_paise, debit_paise } ] } ] }

    suspend fun buildBackupJson(): String {
        val root = JSONObject()
        root.put("app", "ledger")
        root.put("version", 1)
        root.put("exported_at_ms", System.currentTimeMillis())
        val accountsJson = JSONArray()
        for (account in dao.getAllAccountsOnce()) {
            val accountJson = JSONObject()
            accountJson.put("account_id", account.accountId)
            accountJson.put("name", account.name)
            accountJson.put("initial_balance_paise", account.initialBalancePaise)
            accountJson.put("created_at_ms", account.createdAtMs)
            val entriesJson = JSONArray()
            for (entry in dao.getEntriesOnce(account.accountId)) {
                val entryJson = JSONObject()
                entryJson.put("entry_id", entry.entryId)
                entryJson.put("entry_date_ms", entry.entryDateMs)
                entryJson.put("details", entry.details)
                entryJson.put("credit_paise", entry.creditPaise)
                entryJson.put("debit_paise", entry.debitPaise)
                entriesJson.put(entryJson)
            }
            accountJson.put("entries", entriesJson)
            accountsJson.put(accountJson)
        }
        root.put("accounts", accountsJson)
        return root.toString(2)
    }

    /**
     * Replaces everything currently on the phone with the backup's
     * contents, preserving account/entry ids. Throws
     * [IllegalArgumentException] with a readable message for a file that
     * is not a valid Ledger backup; the current data is left untouched
     * in that case (parsing/validation happens before any write, and the
     * writes themselves run in one transaction).
     */
    suspend fun restoreFromBackupJson(jsonText: String) {
        val accounts = mutableListOf<AccountEntity>()
        val entriesByAccount = mutableMapOf<Long, MutableList<LedgerEntryEntity>>()
        try {
            val root = JSONObject(jsonText)
            require(root.optString("app") == "ledger") { "This file is not a Ledger backup." }
            require(root.optInt("version", -1) == 1) { "Unsupported backup version." }
            val accountsJson = root.getJSONArray("accounts")
            for (i in 0 until accountsJson.length()) {
                val accountJson = accountsJson.getJSONObject(i)
                val accountId = accountJson.getLong("account_id")
                val name = accountJson.getString("name").trim()
                require(name.isNotEmpty() && name.length <= 100) { "A backup account has an invalid name." }
                accounts += AccountEntity(
                    accountId = accountId,
                    name = name,
                    initialBalancePaise = accountJson.getLong("initial_balance_paise"),
                    createdAtMs = accountJson.optLong("created_at_ms", System.currentTimeMillis())
                )
                val entries = mutableListOf<LedgerEntryEntity>()
                val entriesJson = accountJson.optJSONArray("entries") ?: JSONArray()
                for (j in 0 until entriesJson.length()) {
                    val entryJson = entriesJson.getJSONObject(j)
                    val details = entryJson.getString("details").trim()
                    val credit = entryJson.getLong("credit_paise")
                    val debit = entryJson.getLong("debit_paise")
                    require(details.isNotEmpty() && details.length <= 255) {
                        "A backup entry has invalid details."
                    }
                    require((credit > 0 && debit == 0L) || (debit > 0 && credit == 0L)) {
                        "A backup entry must have exactly one of credit/debit positive."
                    }
                    entries += LedgerEntryEntity(
                        entryId = entryJson.getLong("entry_id"),
                        accountId = accountId,
                        entryDateMs = entryJson.getLong("entry_date_ms"),
                        details = details,
                        creditPaise = credit,
                        debitPaise = debit
                    )
                }
                entriesByAccount[accountId] = entries
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException("This file is not a valid Ledger backup.", e)
        }

        database.withTransaction {
            dao.deleteAllEntries()
            dao.deleteAllAccounts()
            for (account in accounts) {
                dao.insertAccount(account)
                for (entry in entriesByAccount[account.accountId].orEmpty()) {
                    dao.insertEntry(entry)
                }
            }
        }
    }

    private fun csvField(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
}
