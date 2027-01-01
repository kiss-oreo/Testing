package io.github.kissoreo.paiseledger.domain

import java.util.Locale

/**
 * Shop identity used for matching only. It never becomes a transaction reference
 * or a saved narration. Transaction IDs and UTRs are removed before keying.
 */
object ShopNameMatcher {
    private val genericTokens = setOf(
        "bank", "credit", "debit", "deposit", "withdrawal", "transaction",
        "payment", "paid", "to", "from", "upi", "imps", "neft", "online",
        "purchase", "ref", "reference", "order", "receipt", "txn", "id",
        "bill", "recharge"
    )

    /** A case/punctuation-insensitive merchant key without reference IDs. */
    fun key(description: String): String? {
        val explicitShop = StatementReferenceRules.shopName(description)
        val raw = explicitShop ?: StatementReferenceRules.removeReferences(description)
        val tokens = normalize(raw).split(' ')
            .filter { it.isNotBlank() && !isGeneric(it) }
        return tokens.joinToString(" ").ifBlank { null }
    }

    /** A display label for correction storage; the key remains the persistent identity. */
    fun displayName(description: String): String? {
        val explicitShop = StatementReferenceRules.shopName(description)
        if (!explicitShop.isNullOrBlank()) return explicitShop
        return StatementReferenceRules.removeReferences(description)
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { null }
    }

    fun exact(first: String, second: String): Boolean {
        val firstKey = key(first) ?: return false
        val secondKey = key(second) ?: return false
        return sameTokens(firstKey, secondKey)
    }

    /**
     * Very similar means a one-edit typo (two edits only for long names), after
     * generic narration removal. Different numeric suffixes never match.
     */
    fun similar(first: String, second: String): Boolean {
        if (exact(first, second)) return false
        val firstKey = key(first) ?: return false
        val secondKey = key(second) ?: return false
        val firstTokens = firstKey.split(' ')
        val secondTokens = secondKey.split(' ')
        val firstNumbers = firstTokens.filter { token -> token.any { it.isDigit() } }
        val secondNumbers = secondTokens.filter { token -> token.any { it.isDigit() } }
        if (firstNumbers != secondNumbers) return false
        if (firstTokens.size == secondTokens.size) {
            val changed = firstTokens.indices.filter {
                !TextMatcher.tokensEquivalent(firstTokens[it], secondTokens[it])
            }
            if (changed.size == 1) {
                val index = changed.single()
                if (firstTokens[index].length == 1 || secondTokens[index].length == 1) return false
            }
        }
        if (firstKey.none { it.isLetter() } || secondKey.none { it.isLetter() }) return false
        if (minOf(firstKey.length, secondKey.length) < 4) return false
        val allowedEdits = if (maxOf(firstKey.length, secondKey.length) >= 12) 2 else 1
        return editDistanceAtMost(firstKey, secondKey, allowedEdits) ||
            isSingleAdjacentTransposition(firstKey, secondKey)
    }

    private fun isSingleAdjacentTransposition(first: String, second: String): Boolean {
        if (first.length != second.length) return false
        val differences = first.indices.filter { first[it] != second[it] }
        if (differences.size != 2 || differences[1] != differences[0] + 1) return false
        val firstIndex = differences[0]
        val secondIndex = differences[1]
        return first[firstIndex] == second[secondIndex] &&
            first[secondIndex] == second[firstIndex]
    }

    private fun sameTokens(first: String, second: String): Boolean {
        val firstTokens = first.split(' ')
        val secondTokens = second.split(' ')
        return firstTokens.size == secondTokens.size && firstTokens.indices.all { index ->
            TextMatcher.tokensEquivalent(firstTokens[index], secondTokens[index])
        }
    }

    private fun isGeneric(token: String): Boolean = genericTokens.any { generic ->
        TextMatcher.tokensEquivalent(token, generic)
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    private fun editDistanceAtMost(first: String, second: String, limit: Int): Boolean {
        if (kotlin.math.abs(first.length - second.length) > limit) return false
        var previous = IntArray(second.length + 1) { it }
        for (firstIndex in first.indices) {
            val current = IntArray(second.length + 1)
            current[0] = firstIndex + 1
            var rowMinimum = current[0]
            for (secondIndex in second.indices) {
                val substitution = previous[secondIndex] +
                    if (first[firstIndex] == second[secondIndex]) 0 else 1
                current[secondIndex + 1] = minOf(
                    previous[secondIndex + 1] + 1,
                    current[secondIndex] + 1,
                    substitution
                )
                rowMinimum = minOf(rowMinimum, current[secondIndex + 1])
            }
            if (rowMinimum > limit) return false
            previous = current
        }
        return previous[second.length] <= limit
    }
}
