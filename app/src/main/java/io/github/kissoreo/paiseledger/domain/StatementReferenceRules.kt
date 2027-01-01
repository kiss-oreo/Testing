package io.github.kissoreo.paiseledger.domain

import java.util.Locale

/**
 * Extracts statement references without treating them as narration. The patterns
 * deliberately do not cross a line boundary: a label on one line must not consume
 * the next field as its value.
 */
object StatementReferenceRules {
    private val transactionIdPattern = Regex(
        """\bTransaction[ \t]+ID(?:[ \t]+(?:NO|NUMBER|REF|REFERENCE))?[ \t]*[:#.-]?[ \t]*([A-Z0-9][A-Z0-9-]{2,})""",
        RegexOption.IGNORE_CASE
    )
    private val utrPattern = Regex(
        """\bUTR(?:[ \t]+(?:NO|NUMBER|REF|REFERENCE))?[ \t]*[:#.-]?[ \t]*([A-Z0-9][A-Z0-9-]{5,})""",
        RegexOption.IGNORE_CASE
    )
    private val punctuatedReferencePattern = Regex(
        """\b(?:Transaction[ \t]+ID|UTR)(?:[ \t]+(?:NO|NUMBER|REF|REFERENCE))?[ \t]*[:#.-][ \t]*[A-Z0-9][A-Z0-9-]*""",
        RegexOption.IGNORE_CASE
    )
    private val danglingReferencePattern = Regex(
        """\b(?:Transaction[ \t]+ID|UTR)(?:[ \t]+(?:NO|NUMBER|REF|REFERENCE))?[ \t]*[:#.-]?(?=[ \t]*(?:\||$))""",
        RegexOption.IGNORE_CASE
    )
    private val shopPrefix = Regex(
        """\b(?:paid\s+to|received\s+from|payment\s+to|sent\s+to)\s+""",
        RegexOption.IGNORE_CASE
    )
    private val genericShopPayment = Regex(
        """\b(?:shop|merchant)\b.*\b(?:payment|transaction)\b|\b(?:payment|transaction)\b.*\b(?:shop|merchant)\b""",
        RegexOption.IGNORE_CASE
    )
    private val shopNarration = Regex(
        """\b(?:shop|merchant)\b""",
        RegexOption.IGNORE_CASE
    )

    fun extractTransactionId(text: String): String? =
        transactionIdPattern.find(text)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotBlank() }

    fun extractUtr(text: String): String? =
        utrPattern.find(text)?.groupValues?.get(1)?.let(::normalizeUtr)

    fun normalizeUtr(value: String): String? {
        val normalized = value.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), "")
        return normalized.takeIf { value ->
            value.length >= 6 && value.all { char ->
                char.isLetterOrDigit() || char == '-'
            }
        }
    }

    /** Removes Transaction ID and UTR fields while retaining the merchant narration. */
    fun removeReferences(text: String): String {
        val withoutIds = transactionIdPattern.replace(text, "")
        val withoutReferences = utrPattern.replace(withoutIds, "")
            .let { punctuatedReferencePattern.replace(it, "") }
            .let { danglingReferencePattern.replace(it, "") }
        return withoutReferences
            .replace(Regex("\\s*\\|\\s*"), " ")
            .replace(Regex("\\s+"), " ")
            .trim(' ', '|', '•', ':', '-')
    }

    /** Safe payee/remark evidence for deterministic matching and AI prompts. */
    fun categoryNarration(description: String): String {
        val clean = removeReferences(description)
        return if (UpiNarrationRules.parse(clean) != null) {
            UpiNarrationRules.clean(clean)
        } else {
            clean
        }
    }

    /** Returns the merchant portion of an explicit PhonePe/shop narration. */
    fun shopName(description: String): String? {
        val clean = removeReferences(description)
        UpiNarrationRules.parse(clean)?.payee?.let { return it }
        val prefix = shopPrefix.find(clean)
        val remainder = if (prefix != null) {
            clean.substring(prefix.range.last + 1)
        } else {
            // CSV review rows may contain only the merchant narration.
            if (!shopNarration.containsMatchIn(clean)) return null
            clean
        }
        val name = remainder
            .split(Regex("(?i)\\b(?:DEBIT|CREDIT)\\b|₹|\\bRs\\.?"))
            .firstOrNull().orEmpty()
            .trim(' ', '|', '•', ':', '-')
        return name.ifBlank { null }
    }

    /** A case/whitespace/punctuation-insensitive key; reference IDs are not part of it. */
    fun shopKey(description: String): String? = shopName(description)
        ?.lowercase(Locale.ROOT)
        ?.replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        ?.replace(Regex("\\s+"), " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    fun isShopPayment(description: String): Boolean =
        shopName(description) != null || genericShopPayment.containsMatchIn(description)
}
