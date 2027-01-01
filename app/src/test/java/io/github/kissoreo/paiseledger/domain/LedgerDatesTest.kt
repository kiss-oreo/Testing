package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LedgerDatesTest {
    @Test
    fun `uses day month year display format`() {
        val date = LocalDate.of(2026, 12, 29)
        assertEquals("29/12/2026", LedgerDates.format(date))
        assertEquals(date, LedgerDates.parseDisplay("29/12/2026"))
    }

    @Test
    fun `rejects impossible display dates`() {
        assertThrows(Exception::class.java) { LedgerDates.parseDisplay("31/02/2026") }
    }

    @Test
    fun `formats epoch day without a timezone conversion`() {
        val date = LocalDate.of(2026, 1, 15)
        assertEquals("15/01/2026", LedgerDates.formatEpochDay(date.toEpochDay()))
    }
}
