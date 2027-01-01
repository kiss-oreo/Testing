package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import io.github.kissoreo.paiseledger.domain.KeywordCategoryRule
import io.github.kissoreo.paiseledger.domain.KeywordCategoryRules
import io.github.kissoreo.paiseledger.domain.KeywordRuleException

/** Offline persistence for deterministic keyword rules; no transaction text is stored here. */
class KeywordRuleStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun load(): List<KeywordCategoryRule> {
        val saved = preferences.getString(RULES_KEY, null)
        val rules = saved?.let {
            try {
                KeywordCategoryRules.parse(it)
            } catch (_: KeywordRuleException) {
                // Fail closed to the reviewed defaults rather than using a corrupt rule list.
                return KeywordCategoryRules.defaults
            }
        } ?: KeywordCategoryRules.defaults
        val version = preferences.getInt(DEFAULTS_VERSION_KEY, 0)
        if (version < DEFAULTS_VERSION && saved != null &&
            KeywordCategoryRules.format(rules) ==
            KeywordCategoryRules.format(KeywordCategoryRules.legacyDefaults)
        ) {
            // Only migrate the exact old defaults. A user's custom/edited text is
            // preserved and simply marked as current; Restore defaults remains available.
            save(KeywordCategoryRules.defaults)
            return KeywordCategoryRules.defaults
        }
        if (version < DEFAULTS_VERSION) {
            preferences.edit().putInt(DEFAULTS_VERSION_KEY, DEFAULTS_VERSION).commit()
        }
        return rules
    }

    fun save(rules: List<KeywordCategoryRule>): Boolean = preferences.edit()
        .putString(RULES_KEY, KeywordCategoryRules.format(rules))
        .putInt(DEFAULTS_VERSION_KEY, DEFAULTS_VERSION)
        .commit()

    private companion object {
        const val PREFERENCES_NAME = "keyword_category_rules"
        const val RULES_KEY = "rules_text"
        const val DEFAULTS_VERSION_KEY = "defaults_version"
        const val DEFAULTS_VERSION = 2
    }
}
