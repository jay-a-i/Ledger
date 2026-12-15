package com.ledger.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ledger.app.data.EntryWithBalance
import com.ledger.app.data.LedgerDatabase
import com.ledger.app.data.LedgerDates
import com.ledger.app.data.LedgerRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

data class LedgerFilters(
    val fromDate: LocalDate? = null,
    val toDate: LocalDate? = null,
    val search: String = ""
)

/**
 * UI state holder for the single-activity app.
 *
 * Everything the web app did over HTTP + JWT is now a direct call to the
 * local repository: there is no sign-in, no token expiry, and every
 * mutation is written to the on-phone SQLite database immediately.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LedgerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = LedgerRepository(LedgerDatabase.getInstance(application))

    val accounts: StateFlow<List<com.ledger.app.data.AccountWithBalance>> =
        repository.observeAccounts()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val selectedAccountIdState = MutableStateFlow<Long?>(null)
    val selectedAccountId: StateFlow<Long?> = selectedAccountIdState

    private val filtersState = MutableStateFlow(LedgerFilters())
    val filters: StateFlow<LedgerFilters> = filtersState

    /**
     * Entries for the selected account with the active date/search filter.
     * Date bounds become local-day boundaries (start of `fromDate` to the
     * start of the day after `toDate`), so "To" includes the whole day in
     * the phone's timezone — unlike the web backend's UTC day filter.
     */
    val entries: StateFlow<List<EntryWithBalance>> =
        combine(selectedAccountIdState, filtersState, accounts) { accountId, filters, accountList ->
            Triple(accountId, filters, accountList)
        }.flatMapLatest { (accountId, filters, accountList) ->
            if (accountId == null) {
                flowOf(emptyList())
            } else {
                val fromMs = filters.fromDate?.let { LedgerDates.startOfDayMs(it) }
                val toMsExclusive = filters.toDate?.plusDays(1)
                    ?.let { LedgerDates.startOfDayMs(it) }
                val needle = filters.search.trim().lowercase(Locale.ROOT)
                repository.observeEntriesAsc(accountId).map { rawEntries ->
                    // Running balance over ALL entries first (chronological,
                    // opening balance included), then filter — so a filtered
                    // view still shows correct balances, like the backend.
                    var balance = accountList.find { it.accountId == accountId }
                        ?.initialBalancePaise ?: 0L
                    val withBalances = rawEntries.map { entry ->
                        balance += entry.creditPaise - entry.debitPaise
                        EntryWithBalance(
                            entryId = entry.entryId,
                            accountId = entry.accountId,
                            entryDateMs = entry.entryDateMs,
                            details = entry.details,
                            creditPaise = entry.creditPaise,
                            debitPaise = entry.debitPaise,
                            balancePaise = balance
                        )
                    }
                    withBalances.filter { entry ->
                        (fromMs == null || entry.entryDateMs >= fromMs) &&
                            (toMsExclusive == null || entry.entryDateMs < toMsExclusive) &&
                            (needle.isEmpty() ||
                                entry.details.lowercase(Locale.ROOT).contains(needle))
                    }.reversed() // newest first for the phone UI
                }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ---- Navigation / filters -------------------------------------------

    fun selectAccount(accountId: Long?) {
        selectedAccountIdState.value = accountId
        filtersState.value = LedgerFilters()
    }

    fun setSearch(search: String) {
        filtersState.value = filtersState.value.copy(search = search)
    }

    fun setFromDate(date: LocalDate?) {
        filtersState.value = filtersState.value.copy(fromDate = date)
    }

    fun setToDate(date: LocalDate?) {
        filtersState.value = filtersState.value.copy(toDate = date)
    }

    fun clearFilters() {
        filtersState.value = LedgerFilters()
    }

    // ---- Accounts --------------------------------------------------------

    fun createAccount(name: String, initialBalancePaise: Long, onCreated: (Long) -> Unit) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty() && cleanName.length <= 100)
        viewModelScope.launch {
            val id = repository.createAccount(cleanName, initialBalancePaise)
            onCreated(id)
        }
    }

    fun updateAccount(accountId: Long, name: String, initialBalancePaise: Long) {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty() && cleanName.length <= 100)
        viewModelScope.launch {
            repository.updateAccount(accountId, cleanName, initialBalancePaise)
        }
    }

    fun deleteAccount(accountId: Long) {
        viewModelScope.launch {
            repository.deleteAccount(accountId)
            if (selectedAccountIdState.value == accountId) {
                selectedAccountIdState.value = null
                filtersState.value = LedgerFilters()
            }
        }
    }

    // ---- Entries ----------------------------------------------------------

    fun createEntry(
        accountId: Long,
        entryDateMs: Long,
        details: String,
        creditPaise: Long,
        debitPaise: Long
    ) {
        validateEntry(details, creditPaise, debitPaise)
        viewModelScope.launch {
            repository.createEntry(accountId, entryDateMs, details.trim(), creditPaise, debitPaise)
        }
    }

    fun updateEntry(
        entryId: Long,
        accountId: Long,
        entryDateMs: Long,
        details: String,
        creditPaise: Long,
        debitPaise: Long
    ) {
        validateEntry(details, creditPaise, debitPaise)
        viewModelScope.launch {
            repository.updateEntry(entryId, accountId, entryDateMs, details.trim(), creditPaise, debitPaise)
        }
    }

    fun deleteEntry(entryId: Long) {
        viewModelScope.launch { repository.deleteEntry(entryId) }
    }

    private fun validateEntry(details: String, creditPaise: Long, debitPaise: Long) {
        require(details.trim().isNotEmpty() && details.trim().length <= 255) {
            "Entry details cannot be blank"
        }
        // Same rule as the backend's EntryFields validator: exactly one side positive.
        require((creditPaise > 0 && debitPaise == 0L) || (debitPaise > 0 && creditPaise == 0L)) {
            "Provide one positive credit or debit amount, not both"
        }
    }

    // ---- Export / backup (called from file-picker coroutines in the UI) ---

    suspend fun buildAccountCsv(accountId: Long): String = repository.buildAccountCsv(accountId)

    suspend fun buildBackupJson(): String = repository.buildBackupJson()

    suspend fun restoreBackupJson(jsonText: String) {
        repository.restoreFromBackupJson(jsonText)
        selectedAccountIdState.value = null
        filtersState.value = LedgerFilters()
    }
}
