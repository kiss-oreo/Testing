package io.github.kissoreo.paiseledger.domain

/** A user-editable deterministic mapping from narration keywords to an existing category. */
data class KeywordCategoryRule(
    val id: String,
    val keywords: List<String>,
    val categoryName: String
) {
    init {
        require(id.isNotBlank() && id.none { it == '|' || it == '>' || it.isWhitespace() }) {
            "Rule ID must be a non-blank token"
        }
        require(keywords.isNotEmpty()) { "A rule needs at least one keyword" }
        require(keywords.all { validKeyword(it) }) { "Keywords must be non-blank and use safe separators" }
        require(validCategory(categoryName)) { "Category name uses an unsupported separator" }
    }

    private fun validKeyword(value: String): Boolean = value == value.trim() &&
        value.isNotEmpty() && value.none { it == ',' || it == '|' || it == '>' || it == '\r' || it == '\n' }

    private fun validCategory(value: String): Boolean = value == value.trim() &&
        value.isNotEmpty() && value.none { it == '|' || it == '>' || it == '\r' || it == '\n' }
}

class KeywordRuleException(message: String) : IllegalArgumentException(message)

/** Text format: one rule per line, with comma-separated keywords and a category after >. */
object KeywordCategoryRules {
    /** Defaults are data, not hidden AI rules; every entry can be edited or removed. */
    val defaults: List<KeywordCategoryRule> = listOf(
        KeywordCategoryRule(
            "bills",
            listOf("TNEB", "Airtel", "recharge", "electricity", "utility", "bill"),
            "Bills"
        ),
        KeywordCategoryRule("health", listOf("medical", "pharmacy"), "Health"),
        KeywordCategoryRule(
            "food",
            listOf("biryani", "tea", "restaurant", "hotel", "dining"),
            "Food"
        ),
        KeywordCategoryRule("salary", listOf("salary"), "Salary"),
        KeywordCategoryRule("rent", listOf("rent"), "Rent"),
        KeywordCategoryRule(
            "groceries",
            listOf("grocery", "groceries", "supermarket"),
            "Groceries"
        ),
        KeywordCategoryRule(
            "transport",
            listOf("uber", "ola", "fuel", "petrol"),
            "Transport"
        ),
        KeywordCategoryRule("shopping", listOf("shopping"), "Shopping")
    )

    fun parse(text: String): List<KeywordCategoryRule> {
        val rules = mutableListOf<KeywordCategoryRule>()
        text.lineSequence().forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            try {
                val separator = line.indexOf('>')
                require(separator > 0 && separator == line.lastIndexOf('>')) {
                    "Use one > between keywords and category"
                }
                val keywords = line.substring(0, separator)
                    .split(',')
                    .map { it.trim() }
                require(keywords.isNotEmpty() && keywords.all { it.isNotEmpty() }) {
                    "Enter at least one non-blank keyword"
                }
                val categoryName = line.substring(separator + 1).trim()
                rules += KeywordCategoryRule(
                    id = "rule-${rules.size + 1}",
                    keywords = keywords,
                    categoryName = categoryName
                )
            } catch (error: IllegalArgumentException) {
                throw KeywordRuleException("Line ${index + 1}: ${error.message}")
            }
        }
        return rules
    }

    fun format(rules: List<KeywordCategoryRule>): String = rules.joinToString("\n") { rule ->
        "${rule.keywords.joinToString(", ")} > ${rule.categoryName}"
    }
}
