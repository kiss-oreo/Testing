package io.github.kissoreo.paiseledger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatementReferenceRulesTest {
    @Test
    fun `reference labels accept optional punctuation without crossing lines`() {
        assertEquals(
            "T000123",
            StatementReferenceRules.extractTransactionId("Transaction ID. T000123")
        )
        assertEquals(
            "T000456",
            StatementReferenceRules.extractTransactionId("Transaction ID T000456")
        )
        assertEquals(
            "FAKE-UTR-123456",
            StatementReferenceRules.extractUtr("UTR. FAKE-UTR-123456")
        )
        assertEquals(
            "FAKE-UTR-654321",
            StatementReferenceRules.extractUtr("UTR FAKE-UTR-654321")
        )
        assertNull(StatementReferenceRules.extractTransactionId("Transaction ID\nUTR: FAKE-UTR-123456"))
    }

    @Test
    fun `references are removed but shop identity ignores their values`() {
        val first = "Paid to Fake Shop | Transaction ID: T000123 | UTR: FAKE-UTR-123456"
        val second = "Paid to Fake Shop | Transaction ID. T000999 | UTR FAKE-UTR-999999"

        assertEquals("Paid to Fake Shop", StatementReferenceRules.removeReferences(first))
        assertEquals(
            StatementReferenceRules.shopKey(first),
            StatementReferenceRules.shopKey(second)
        )
        assertTrue(StatementReferenceRules.isShopPayment(first))
        assertEquals("Fake Shop", StatementReferenceRules.shopName(second))
        assertEquals(
            "Fake Shop",
            StatementReferenceRules.shopName("Fake Shop | Transaction ID: T000123")
        )
        assertTrue(StatementReferenceRules.isShopPayment("Fake Shop"))
    }
}
