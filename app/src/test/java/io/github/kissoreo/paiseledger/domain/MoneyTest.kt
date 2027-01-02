package io.github.kissoreo.paiseledger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MoneyTest {
    @Test
    fun `formats Indian digit grouping in paise`() {
        assertEquals("₹0.00", InrMoney.format(0L))
        assertEquals("₹0.01", InrMoney.format(1L))
        assertEquals("₹123.45", InrMoney.format(12_345L))
        assertEquals("₹1,234.56", InrMoney.format(123_456L))
        assertEquals("₹12,34,567.89", InrMoney.format(123_456_789L))
        assertEquals("₹1,23,45,678.90", InrMoney.format(1_234_567_890L))
    }

    @Test
    fun `formats negative values without floating point`() {
        assertEquals("-₹12,34,567.89", InrMoney.format(-123_456_789L))
        assertEquals("-₹0.01", InrMoney.format(-1L))
    }

    @Test
    fun `parses Indian and conventional grouped amounts`() {
        assertEquals(123_456_789L, InrMoney.parse("₹12,34,567.89"))
        assertEquals(12_345_670L, InrMoney.parse("1,23,456.7"))
        assertEquals(123_456L, InrMoney.parse("1234.56"))
        assertEquals(123_456L, InrMoney.parse("1,234.56"))
        assertEquals(1L, InrMoney.parse("0.01"))
        assertEquals(0L, InrMoney.parse(".00"))
        assertEquals(50L, InrMoney.parse(".5"))
        assertEquals(-1_234L, InrMoney.parse("-12.34"))
    }

    @Test
    fun `rejects malformed amounts`() {
        assertThrows(IllegalArgumentException::class.java) { InrMoney.parse("") }
        assertThrows(IllegalArgumentException::class.java) { InrMoney.parse(".") }
        assertThrows(IllegalArgumentException::class.java) { InrMoney.parse("12,34") }
        assertThrows(IllegalArgumentException::class.java) { InrMoney.parse("1.234") }
        assertThrows(IllegalArgumentException::class.java) { InrMoney.parse("one rupee") }
    }

    @Test
    fun `money arithmetic stays in minor units`() {
        val salary = Money(500_000L)
        val rent = Money(125_000L)
        assertEquals(Money(375_000L), salary - rent)
        assertEquals(Money(625_000L), salary + rent)
        assertThrows(IllegalArgumentException::class.java) {
            Money(100L, "invalid")
        }
    }
}
