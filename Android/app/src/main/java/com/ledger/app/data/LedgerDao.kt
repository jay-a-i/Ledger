package com.ledger.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface LedgerDao {

    // ---- Accounts -------------------------------------------------------

    @Query(
        """
        SELECT a.account_id AS account_id,
               a.account_name AS account_name,
               a.initial_balance_paise AS initial_balance_paise,
               a.created_at_ms AS created_at_ms,
               a.initial_balance_paise + COALESCE(SUM(e.credit_paise - e.debit_paise), 0)
                   AS current_balance_paise
        FROM accounts AS a
        LEFT JOIN ledger_entries AS e ON e.account_id = a.account_id
        GROUP BY a.account_id
        ORDER BY a.account_id ASC
        """
    )
    fun observeAccounts(): Flow<List<AccountWithBalance>>

    @Query("SELECT * FROM accounts ORDER BY account_id ASC")
    suspend fun getAllAccountsOnce(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE account_id = :accountId")
    suspend fun getAccountOnce(accountId: Long): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccount(account: AccountEntity): Long

    @Query("UPDATE accounts SET account_name = :name, initial_balance_paise = :initialBalancePaise WHERE account_id = :accountId")
    suspend fun updateAccount(accountId: Long, name: String, initialBalancePaise: Long)

    /** Deletes the account; its entries go too via ON DELETE CASCADE. */
    @Delete
    suspend fun deleteAccount(account: AccountEntity)

    @Query("DELETE FROM accounts WHERE account_id = :accountId")
    suspend fun deleteAccountById(accountId: Long)

    @Query("DELETE FROM ledger_entries")
    suspend fun deleteAllEntries()

    @Query("DELETE FROM accounts")
    suspend fun deleteAllAccounts()

    // ---- Entries --------------------------------------------------------

    /**
     * All entries for one account in chronological order (date, then id —
     * the same ordering the backend uses in `accountAPI.list_entries`).
     *
     * Running balances, date-range filtering and search are applied in
     * `LedgerViewModel` instead of SQL: Room's compile-time SQL verifier
     * rejects the subquery + window-function form the web backend uses,
     * and for a personal ledger the in-memory pass over one account's
     * entries is trivially cheap. Computing balances over *all* entries
     * before filtering keeps filtered views correct, just like the
     * backend's subquery.
     */
    @Query(
        """
        SELECT * FROM ledger_entries
        WHERE account_id = :accountId
        ORDER BY entry_date_ms ASC, entry_id ASC
        """
    )
    fun observeEntriesAsc(accountId: Long): Flow<List<LedgerEntryEntity>>

    @Query(
        """
        SELECT * FROM ledger_entries
        WHERE account_id = :accountId
        ORDER BY entry_date_ms ASC, entry_id ASC
        """
    )
    suspend fun getEntriesOnce(accountId: Long): List<LedgerEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: LedgerEntryEntity): Long

    @Query(
        """
        UPDATE ledger_entries
        SET entry_date_ms = :entryDateMs,
            details = :details,
            credit_paise = :creditPaise,
            debit_paise = :debitPaise
        WHERE entry_id = :entryId AND account_id = :accountId
        """
    )
    suspend fun updateEntry(
        entryId: Long,
        accountId: Long,
        entryDateMs: Long,
        details: String,
        creditPaise: Long,
        debitPaise: Long
    )

    @Query("DELETE FROM ledger_entries WHERE entry_id = :entryId")
    suspend fun deleteEntryById(entryId: Long)
}
