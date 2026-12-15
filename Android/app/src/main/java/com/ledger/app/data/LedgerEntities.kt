package com.ledger.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local mirror of the web/PostgreSQL schema (`Backend/db/orm_models.py`),
 * with three deliberate changes for a single-user, on-phone app:
 *
 * 1. No `users` table and no passwords/JWT — there is one user: the owner
 *    of the phone, and the app sandbox already isolates the database file.
 * 2. Money is integer paise (`*_paise`) instead of `Numeric(15, 2)`, so
 *    amounts are exact everywhere and need no type converters.
 * 3. Timestamps are epoch milliseconds instead of timezone-aware datetimes;
 *    display converts back to the phone's local timezone. Date filtering
 *    uses local-day boundaries (see LedgerDao), fixing the web version's
 *    UTC-day filter, which could put a late-evening IST entry on the
 *    previous day.
 */
@Entity(
    tableName = "accounts",
    indices = [Index(value = ["account_name"])]
)
data class AccountEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "account_id") val accountId: Long = 0,
    @ColumnInfo(name = "account_name") val name: String,
    @ColumnInfo(name = "initial_balance_paise") val initialBalancePaise: Long = 0,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "ledger_entries",
    foreignKeys = [
        ForeignKey(
            entity = AccountEntity::class,
            parentColumns = ["account_id"],
            childColumns = ["account_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["account_id"]), Index(value = ["entry_date_ms"])]
)
data class LedgerEntryEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "entry_id") val entryId: Long = 0,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "entry_date_ms") val entryDateMs: Long = System.currentTimeMillis(),
    /** The web app's `payer_payee` column, shown as "Details". */
    @ColumnInfo(name = "details") val details: String,
    /** Exactly one of credit/debit is positive; the other is 0 (enforced in the UI/ViewModel). */
    @ColumnInfo(name = "credit_paise") val creditPaise: Long = 0,
    @ColumnInfo(name = "debit_paise") val debitPaise: Long = 0
)

/** An account plus its derived current balance: opening balance + Σ(credit − debit). */
data class AccountWithBalance(
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "account_name") val name: String,
    @ColumnInfo(name = "initial_balance_paise") val initialBalancePaise: Long,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
    @ColumnInfo(name = "current_balance_paise") val currentBalancePaise: Long
)

/** A ledger entry plus the running balance immediately after it, chronologically. */
data class EntryWithBalance(
    @ColumnInfo(name = "entry_id") val entryId: Long,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "entry_date_ms") val entryDateMs: Long,
    @ColumnInfo(name = "details") val details: String,
    @ColumnInfo(name = "credit_paise") val creditPaise: Long,
    @ColumnInfo(name = "debit_paise") val debitPaise: Long,
    @ColumnInfo(name = "balance_paise") val balancePaise: Long
)
