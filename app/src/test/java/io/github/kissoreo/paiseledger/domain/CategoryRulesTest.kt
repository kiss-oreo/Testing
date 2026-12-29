package io.github.kissoreo.paiseledger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CategoryRulesTest {
    @Test
    fun `category names are trimmed and blank names are rejected`() {
        assertEquals("Fake category", CategoryRules.normalizeName("  Fake category  "))
        assertNull(CategoryRules.normalizeName(" \t "))
        assertNull(CategoryRules.normalizeName(""))
    }

    @Test
    fun `categories with transactions or budgets cannot be deleted`() {
        assertFalse(CategoryRules.canDelete(transactionCount = 1, budgetCount = 0))
        assertFalse(CategoryRules.canDelete(transactionCount = 0, budgetCount = 1))
        assertTrue(CategoryRules.canDelete(transactionCount = 0, budgetCount = 0))
    }
}
