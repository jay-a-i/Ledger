package com.ledger.app.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Money is stored as integer paise (minor units), never as floating point.
 *
 * This mirrors — and fixes — the web version: the FastAPI backend kept
 * `Numeric(15, 2)` decimals, but `Frontend/app.js` converted them with
 * `Number(...)` for display and totals, reintroducing float rounding.
 * 1 rupee = 100 paise, so `1250.50` rupees is stored as `125050`.
 */
object Money {

    private val inrFormat: NumberFormat =
        NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }

    /** ₹1,250.00 style formatting for a paise amount. */
    fun format(paise: Long): String = inrFormat.format(BigDecimal(paise).movePointLeft(2))

    /** Plain "1250.50" (no symbol/grouping), for CSV export and text fields. */
    fun toDecimalString(paise: Long): String =
        BigDecimal(paise).movePointLeft(2).setScale(2, RoundingMode.UNNECESSARY).toPlainString()

    /**
     * Parses user input such as "1250", "1250.5", "1,250.50" or "-40.25"
     * into paise. Returns null for anything that is not a valid amount
     * with at most 2 decimal places, so callers can show an error.
     */
    fun parseToPaise(raw: String): Long? {
        val cleaned = raw.trim().replace(",", "").replace("₹", "").trim()
        if (cleaned.isEmpty()) return null
        return try {
            val value = BigDecimal(cleaned)
            // Reject more than 2 decimal places instead of silently rounding money.
            value.movePointRight(2).longValueExact()
        } catch (e: NumberFormatException) {
            null
        } catch (e: ArithmeticException) {
            null
        }
    }
}

/** Date/time helpers. Timestamps are stored as epoch milliseconds (UTC). */
object LedgerDates {

    private val zone: ZoneId get() = ZoneId.systemDefault()

    private val dateTimeFormat: DateTimeFormatter =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(Locale("en", "IN"))

    private val dateFormat: DateTimeFormatter =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale("en", "IN"))

    fun formatDateTime(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).atZone(zone).format(dateTimeFormat)

    fun formatDate(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).atZone(zone).format(dateFormat)

    fun formatDate(date: LocalDate): String = date.format(dateFormat)

    fun toLocalDate(epochMs: Long): LocalDate =
        Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()

    fun toLocalDateTime(epochMs: Long) =
        Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDateTime()

    /** Start of [date] in the phone's local timezone, as epoch ms. */
    fun startOfDayMs(date: LocalDate): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()

    /** Epoch ms for a local date + time picked in the entry dialog. */
    fun toEpochMs(date: LocalDate, time: java.time.LocalTime): Long =
        date.atTime(time).atZone(zone).toInstant().toEpochMilli()
}
