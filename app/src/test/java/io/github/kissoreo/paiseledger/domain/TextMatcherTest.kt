package io.github.kissoreo.paiseledger.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMatcherTest {
    @Test
    fun `singular plural and capitals match in both directions`() {
        assertTrue(TextMatcher.contains("TNEB BILL payment", "bills"))
        assertTrue(TextMatcher.contains("TNEB bills payment", "BILL"))
        assertTrue(TextMatcher.contains("Airtel RECHARGES", "recharge"))
        assertTrue(TextMatcher.contains("Airtel recharge", "RECHARGES"))
        assertTrue(TextMatcher.contains("Monthly categories", "category"))
        assertTrue(TextMatcher.contains("Monthly category", "CATEGORIES"))
        assertTrue(TextMatcher.tokensEquivalent("Bill", "BILLS"))
        assertTrue(TextMatcher.tokensEquivalent("city", "CITIES"))
        assertTrue(TextMatcher.tokensEquivalent("knife", "KNIVES"))
    }

    @Test
    fun `whole phrase matching handles plural words without crossing word boundaries`() {
        assertTrue(TextMatcher.containsWords("TNEB bills payment", "bill payment"))
        assertTrue(TextMatcher.containsWords("TNEB bill payments", "bills payment"))
        assertFalse(TextMatcher.containsWords("TNEB billing payment", "bill payment"))
        assertFalse(TextMatcher.containsWords("TNEB bill", "bill payment"))
    }

    @Test
    fun `search fields use the same deterministic matcher`() {
        assertTrue(TextMatcher.matchesAny(listOf("Fake note", "Airtel RECHARGES"), "recharge"))
        assertTrue(TextMatcher.matchesAny(listOf(null, "Monthly BILLS"), "bill"))
        assertFalse(TextMatcher.matchesAny(listOf("Fake note", "Airtel recharge"), "rent"))
        assertTrue(TextMatcher.matchesAny(listOf(null), "  "))
    }

    @Test
    fun `complete narration comparison also ignores case and plural form`() {
        assertTrue(TextMatcher.sameWords("  TNEB BILL payment ", "tneb bills payment"))
        assertFalse(TextMatcher.sameWords("TNEB bill", "TNEB bill payment"))
        assertFalse(TextMatcher.sameWords(" ", " "))
        assertFalse(TextMatcher.tokensEquivalent("bill payment", "bills"))
    }
}
