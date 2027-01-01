package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.kissoreo.paiseledger.domain.KeywordCategoryRule
import io.github.kissoreo.paiseledger.domain.KeywordCategoryRules
import io.github.kissoreo.paiseledger.domain.TransactionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeywordRuleStoreTest {
    @Test
    fun `exact legacy defaults receive fuel and credit-only salary once`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("keyword_category_rules", Context.MODE_PRIVATE)
        preferences.edit().clear()
            .putString("rules_text", KeywordCategoryRules.format(KeywordCategoryRules.legacyDefaults))
            .putInt("defaults_version", 1)
            .commit()
        try {
            val loaded = KeywordRuleStore(context).load()

            assertEquals(
                KeywordCategoryRules.format(KeywordCategoryRules.defaults),
                KeywordCategoryRules.format(loaded)
            )
            assertEquals(
                TransactionKind.INCOME,
                loaded.single { it.categoryName == "Salary" }.requiredKind
            )
            assertTrue(loaded.any { it.categoryName == "Fuel" })
            assertTrue(loaded.any { it.categoryName == "Bank Charges" })
        } finally {
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun `custom legacy rules are preserved instead of overwritten`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("keyword_category_rules", Context.MODE_PRIVATE)
        preferences.edit().clear()
            .putString("rules_text", "Airtel > Food")
            .putInt("defaults_version", 1)
            .commit()
        try {
            val loaded = KeywordRuleStore(context).load()

            assertEquals(1, loaded.size)
            assertEquals("Food", loaded.single().categoryName)
        } finally {
            preferences.edit().clear().commit()
        }
    }

    @Test
    fun `edited rules persist offline`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("keyword_category_rules", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        try {
            val store = KeywordRuleStore(context)
            val rules = listOf(
                KeywordCategoryRule("rule-1", listOf("TNEB", "Airtel"), "Bills")
            )

            assertTrue(store.save(rules))
            val loaded = KeywordRuleStore(context).load()
            assertEquals(1, loaded.size)
            assertEquals(rules.single().keywords, loaded.single().keywords)
            assertEquals(rules.single().categoryName, loaded.single().categoryName)
        } finally {
            preferences.edit().clear().commit()
        }
    }
}
