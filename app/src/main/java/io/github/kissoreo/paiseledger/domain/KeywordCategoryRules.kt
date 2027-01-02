package io.github.kissoreo.paiseledger.domain

/** A user-editable deterministic mapping from narration keywords to an existing category. */
data class KeywordCategoryRule(
    val id: String,
    val keywords: List<String>,
    val categoryName: String,
    /** Null means either transaction kind; income/expense rules are explicit. */
    val requiredKind: TransactionKind? = null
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
        KeywordCategoryRule(
            "salary",
            listOf("salary"),
            "Salary",
            requiredKind = TransactionKind.INCOME
        ),
        KeywordCategoryRule("rent", listOf("rent"), "Rent"),
        KeywordCategoryRule(
            "groceries",
            listOf("grocery", "groceries", "supermarket"),
            "Groceries"
        ),
        KeywordCategoryRule(
            "transport",
            listOf("uber", "ola"),
            "Transport"
        ),
        KeywordCategoryRule("fuel", listOf("fuel", "petrol"), "Fuel"),
        KeywordCategoryRule(
            "bank-charges",
            listOf(
                "SMS CHARGES", "sms charge", "bank fee", "bank fees",
                "bank charge", "bank charges", "service charge", "service charges"
            ),
            "Bank Charges",
            requiredKind = TransactionKind.EXPENSE
        ),
        KeywordCategoryRule("shopping", listOf("shopping"), "Shopping")
    )

    /** Exact pre-stage-4 defaults, used only to upgrade untouched saved rule text. */
    val legacyDefaults: List<KeywordCategoryRule> = defaults.filter { it.id != "bank-charges" }
        .mapNotNull { rule ->
        when (rule.id) {
            "fuel" -> null
            "salary" -> rule.copy(requiredKind = null)
            "transport" -> rule.copy(keywords = rule.keywords + listOf("fuel", "petrol"))
            else -> rule
        }
    }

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
                val left = splitQualifier(line.substring(0, separator))
                val right = splitQualifier(line.substring(separator + 1))
                require(left.kind == null || right.kind == null || left.kind == right.kind) {
                    "Conflicting transaction-kind qualifiers"
                }
                val keywords = left.text.split(',').map { it.trim() }
                require(keywords.isNotEmpty() && keywords.all { it.isNotEmpty() }) {
                    "Enter at least one non-blank keyword"
                }
                rules += KeywordCategoryRule(
                    id = "rule-${rules.size + 1}",
                    keywords = keywords,
                    categoryName = right.text,
                    requiredKind = left.kind ?: right.kind
                )
            } catch (error: IllegalArgumentException) {
                throw KeywordRuleException("Line ${index + 1}: ${error.message}")
            }
        }
        return rules
    }

    fun format(rules: List<KeywordCategoryRule>): String = rules.joinToString("\n") { rule ->
        val qualifier = when (rule.requiredKind) {
            TransactionKind.INCOME -> " (credit only)"
            TransactionKind.EXPENSE -> " (expense only)"
            null -> ""
        }
        "${rule.keywords.joinToString(", ")}$qualifier > ${rule.categoryName}"
    }

    private data class Qualifier(val text: String, val kind: TransactionKind?)

    private fun splitQualifier(value: String): Qualifier {
        val qualifier = Regex(
            "\\s*\\((credit|expense)\\s+only\\)\\s*$",
            RegexOption.IGNORE_CASE
        ).find(value) ?: return Qualifier(value.trim(), null)
        val kind = if (qualifier.groupValues[1].equals("credit", ignoreCase = true)) {
            TransactionKind.INCOME
        } else {
            TransactionKind.EXPENSE
        }
        return Qualifier(value.substring(0, qualifier.range.first).trim(), kind)
    }
}
