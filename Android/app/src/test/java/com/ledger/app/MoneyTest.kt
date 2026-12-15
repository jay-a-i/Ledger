package com.ledger.app

import com.ledger.app.data.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {

    @Test
    fun parseToPaise_acceptsPlainAndGroupedAmounts() {
        assertEquals(125050L, Money.parseToPaise("1250.50"))
        assertEquals(125000L, Money.parseToPaise("1,250"))
        assertEquals(50L, Money.parseToPaise("0.5"))
        assertEquals(-4025L, Money.parseToPaise("-40.25"))
        assertEquals(0L, Money.parseToPaise("0.00"))
    }

    @Test
    fun parseToPaise_rejectsInvalidMoney() {
        assertNull(Money.parseToPaise(""))
        assertNull(Money.parseToPaise("abc"))
        // More than 2 decimal places must be rejected, never silently rounded.
        assertNull(Money.parseToPaise("1.234"))
    }

    @Test
    fun toDecimalString_roundTrips() {
        assertEquals("1250.50", Money.toDecimalString(125050L))
        assertEquals("-5.00", Money.toDecimalString(-500L))
        assertEquals("0.00", Money.toDecimalString(0L))
    }
}
