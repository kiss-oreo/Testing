package io.github.kissoreo.paiseledger.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeywordCategoryRulesTest {
    @Test
    fun `defaults include the requested bill health and food rules`() {
        fun categoryFor(keyword: String): String = KeywordCategoryRules.defaults
            .single { keyword in it.keywords }
            .categoryName

        assertEquals("Bills", categoryFor("TNEB"))
        assertEquals("Bills", categoryFor("Airtel"))
        assertEquals("Bills", categoryFor("recharge"))
        assertEquals("Health", categoryFor("medical"))
        assertEquals("Health", categoryFor("pharmacy"))
        assertEquals("Food", categoryFor("biryani"))
        assertEquals("Food", categoryFor("tea"))
        assertEquals("Food", categoryFor("restaurant"))
        assertEquals("Food", categoryFor("hotel"))
    }

    @Test
    fun `rule text can be edited and round tripped`() {
        val text = "TNEB, Airtel, recharge > Bills\n" +
            "medical, pharmacy > Health\n" +
            "biryani, tea, restaurant, hotel > Food"

        val rules = KeywordCategoryRules.parse(text)

        assertEquals(3, rules.size)
        assertEquals(text, KeywordCategoryRules.format(rules))
        assertEquals(rules, KeywordCategoryRules.parse(KeywordCategoryRules.format(rules)))
    }

    @Test
    fun `invalid rule text is rejected with a line number`() {
        val error = runCatching { KeywordCategoryRules.parse("TNEB Bills") }.exceptionOrNull()
        assertTrue(error is KeywordRuleException)
        assertTrue(error?.message.orEmpty().contains("Line 1"))

        val blankKeyword = runCatching {
            KeywordCategoryRules.parse("TNEB, > Bills")
        }.exceptionOrNull()
        assertTrue(blankKeyword is KeywordRuleException)
    }

    @Test
    fun `blank text deliberately disables all keyword rules`() {
        assertTrue(KeywordCategoryRules.parse("  \n# no rules\n").isEmpty())
        assertEquals("", KeywordCategoryRules.format(emptyList()))
    }
}
