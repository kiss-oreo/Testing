package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import io.github.kissoreo.paiseledger.domain.KeywordCategoryRule
import io.github.kissoreo.paiseledger.domain.KeywordCategoryRules
import io.github.kissoreo.paiseledger.domain.KeywordRuleException

/** Offline persistence for deterministic keyword rules; no transaction text is stored here. */
class KeywordRuleStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun load(): List<KeywordCategoryRule> {
        val saved = preferences.getString(RULES_KEY, null) ?: return KeywordCategoryRules.defaults
        return try {
            KeywordCategoryRules.parse(saved)
        } catch (_: KeywordRuleException) {
            // Fail closed to the reviewed defaults rather than using a corrupt rule list.
            KeywordCategoryRules.defaults
        }
    }

    fun save(rules: List<KeywordCategoryRule>): Boolean = preferences.edit()
        .putString(RULES_KEY, KeywordCategoryRules.format(rules))
        .commit()

    private companion object {
        const val PREFERENCES_NAME = "keyword_category_rules"
        const val RULES_KEY = "rules_text"
    }
}
