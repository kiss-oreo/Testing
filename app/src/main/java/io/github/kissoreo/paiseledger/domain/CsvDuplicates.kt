package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import java.util.Locale

/** Flags possible duplicates without deleting or changing any transaction. */
object CsvDuplicates {
    private data class Key(
        val occurredOn: LocalDate,
        val amountPaise: Long,
        val kind: TransactionKind,
        val description: String
    )

    private val utrPattern = Regex(
        """\bUTR(?:\s+(?:NO|NUMBER|REF|REFERENCE))?\s*[:#-]?\s*([A-Z0-9][A-Z0-9-]{5,})""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Marks exact/near duplicate rows and repeated UTRs. Unreadable rows stay
     * excluded and never contribute a key or reference to AI/history/saving.
     */
    fun mark(
        rows: List<CsvReviewRow>,
        existing: List<CsvTransaction>,
        existingReferences: Set<String> = emptySet()
    ): List<CsvReviewRow> {
        val existingKeys = existing.map(::key).toSet()
        val existingUtrs = (existing.mapNotNull { extractUtr(it.description) } +
            existingReferences.map(::normalizeUtr)).filterNotNull().toSet()
        val seen = mutableSetOf<Key>()
        val seenUtrs = mutableSetOf<String>()
        return rows.map { row ->
            if (row.unreadable) {
                row.copy(duplicate = false, included = false)
                return@map
            }
            val rowKey = key(row.transaction)
            val rowUtr = row.reference?.let(::normalizeUtr)
                ?: extractUtr(row.transaction.description)
            val repeatedKey = !seen.add(rowKey)
            val repeatedUtr = rowUtr != null && !seenUtrs.add(rowUtr)
            val duplicate = rowKey in existingKeys ||
                (rowUtr != null && rowUtr in existingUtrs) || repeatedKey || repeatedUtr
            row.copy(duplicate = duplicate, included = !duplicate)
        }
    }

    /** Rechecks warnings after an edit while preserving the reviewed inclusion choice. */
    fun recheck(
        rows: List<CsvReviewRow>,
        existing: List<CsvTransaction>,
        existingReferences: Set<String> = emptySet()
    ): List<CsvReviewRow> {
        val marked = mark(rows, existing, existingReferences)
        return rows.mapIndexed { index, row ->
            row.copy(
                duplicate = marked[index].duplicate,
                included = if (row.unreadable) false else row.included
            )
        }
    }

    /** Normalizes references for comparisons with saved PDF import notes. */
    fun normalizeUtr(value: String): String? {
        val normalized = value.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), "")
        return normalized.takeIf { it.length >= 6 && it.all { char -> char.isLetterOrDigit() || char == '-' } }
    }

    fun extractUtr(text: String): String? {
        val match = utrPattern.find(text) ?: return null
        return normalizeUtr(match.groupValues[1])
    }

    private fun key(transaction: CsvTransaction): Key = Key(
        occurredOn = transaction.occurredOn,
        amountPaise = transaction.amountPaise,
        kind = transaction.kind,
        description = transaction.description.trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ROOT)
    )
}
