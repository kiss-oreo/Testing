package io.github.kissoreo.paiseledger.domain

import java.util.Locale

/** Payee and remark evidence extracted from an UPI narration. */
data class UpiNarration(
    val payee: String? = null,
    val remark: String? = null
)

/**
 * Cleans UPI narrations without using network data or guessing a category.
 * Slash-delimited statements commonly put a transaction ID before the payee and
 * a timestamp after the remark; neither belongs in category evidence.
 */
object UpiNarrationRules {
    private val upiMarker = Regex("""\bUPI\b""", RegexOption.IGNORE_CASE)
    private val timestamp = Regex(
        """(?i)(?:\b\d{4}[-/]\d{1,2}[-/]\d{1,2}(?:[ T]\d{1,2}:\d{2}(?::\d{2})?)?\b|\b\d{1,2}[-/]\d{1,2}[-/]\d{4}(?:[ T]\d{1,2}:\d{2}(?::\d{2})?)?\b|\b\d{1,2}:\d{2}(?::\d{2})?\b)"""
    )
    private val referenceLabel = Regex(
        """(?i)\b(?:UTR|TXN|Transaction\s+ID|Reference|Ref)\b"""
    )
    private val remarkLabel = Regex(
        """(?i)\b(?:remark|note|narration|description)\s*[:#-]?\s*"""
    )
    private val genericSegments = setOf(
        "upi", "neft", "imps", "debit", "credit", "payment", "paid", "to",
        "from", "sent", "received", "transaction", "ref", "id", "txn", "utr"
    )

    fun parse(description: String): UpiNarration? {
        val value = description.replace('\r', ' ').replace('\n', ' ').trim()
        val marker = upiMarker.find(value) ?: return null
        val segments = value.split(Regex("""[/|]"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val upiIndex = segments.indexOfFirst { upiMarker.containsMatchIn(it) }
        if (upiIndex >= 0 && segments.size > upiIndex + 1) {
            val inline = upiMarker.replace(segments[upiIndex], "")
                .trim(' ', ':', '-', '|', '•')
            val tail = buildList {
                if (inline.isNotBlank()) add(inline)
                addAll(segments.drop(upiIndex + 1))
            }
            val meaningful = tail.map(::sanitizeSegment)
                .filter { it.isNotBlank() && !isMetadataSegment(it) }
            return fromParts(meaningful)
        }

        // Some banks use spaces rather than slashes. A explicit remark label is
        // the reliable boundary; without one, retain the whole payee narration.
        val afterMarker = value.substring(marker.range.last + 1)
        val remarkMatch = remarkLabel.find(afterMarker)
        val payeePart = if (remarkMatch == null) {
            afterMarker
        } else {
            afterMarker.substring(0, remarkMatch.range.first)
        }
        val remarkPart = remarkMatch?.let {
            afterMarker.substring(it.range.last + 1)
        }.orEmpty()
        val payee = cleanSpaced(payeePart)
            .removePrefixRegex("^(?:payment\\s+)?(?:paid\\s+)?(?:to|from)\\s+")
            .removePrefixRegex("^(?:payment|paid|sent|received|debit|credit)\\s+")
            .trim()
        val remark = cleanSpaced(remarkPart)
        return UpiNarration(
            payee = payee.takeIf { it.isNotBlank() && !isMetadataSegment(it) },
            remark = remark.takeIf { it.isNotBlank() && !isMetadataSegment(it) }
        )
    }

    /** Returns only safe narration for matching, while retaining the UPI marker. */
    fun clean(description: String): String {
        val parsed = parse(description)
        if (parsed == null) return description
        return buildList {
            add("UPI")
            parsed.payee?.let(::add)
            parsed.remark?.let(::add)
        }.joinToString(" ")
    }

    private fun fromParts(parts: List<String>): UpiNarration {
        val payee = parts.firstOrNull()
        val remark = parts.drop(1).joinToString(" ").trim().ifEmpty { null }
        return UpiNarration(payee = payee, remark = remark)
    }

    private fun sanitizeSegment(segment: String): String {
        var value = segment.trim(' ', ':', '-', '|', '•')
        value = remarkLabel.replace(value, "")
        value = timestamp.replace(value, " ")
        return value.replace(Regex("""\s+"""), " ").trim(' ', ':', '-', '|', '•')
    }

    private fun cleanSpaced(value: String): String {
        var cleaned = timestamp.replace(value, " ")
        // Remove a reference label and its value before removing any remaining
        // label text, but never consume the next line or a payee/remark field.
        cleaned = Regex(
            """(?i)\b(?:UTR|TXN|Transaction\s+ID|Reference|Ref)\s*[:#.-]?\s*[A-Z0-9][A-Z0-9-]{2,}"""
        ).replace(cleaned, " ")
        cleaned = referenceLabel.replace(cleaned, " ")
        return cleaned.replace(Regex("""\s+"""), " ")
            .trim(' ', ':', '-', '|', '•')
    }

    private fun isMetadataSegment(value: String): Boolean {
        val normalized = value.trim().lowercase(Locale.ROOT)
        if (normalized in genericSegments) return true
        if (timestamp.matches(value.trim()) || referenceLabel.containsMatchIn(value)) return true
        if (normalized.length >= 6 && normalized.all { it.isDigit() }) return true
        // IDs such as T000123 and FAKE-TXN-123 are not payee or remark text.
        if (value.length >= 6 && value.any { it.isDigit() } &&
            value.none { it.isWhitespace() } && value.all { it.isLetterOrDigit() || it == '-' }
        ) return true
        return false
    }

    private fun String.removePrefixRegex(pattern: String): String =
        replace(Regex(pattern, RegexOption.IGNORE_CASE), "")
}
