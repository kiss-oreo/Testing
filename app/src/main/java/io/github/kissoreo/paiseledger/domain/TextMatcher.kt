package io.github.kissoreo.paiseledger.domain

import java.util.Locale

/**
 * Deterministic, case-insensitive text matching with conservative English
 * singular/plural equivalence. No model or network is involved.
 */
object TextMatcher {
    private val separators = Regex("[^\\p{L}\\p{N}]+")

    /** Matches whole words with plural equivalence, while retaining substring search. */
    fun contains(text: String, query: String): Boolean {
        val normalizedQuery = normalize(query)
        if (normalizedQuery.isBlank()) return true
        val normalizedText = normalize(text)
        // Keep the existing useful partial-word search behavior.
        if (normalizedText.contains(normalizedQuery)) return true
        return containsWords(text, query)
    }

    fun matchesAny(fields: List<String?>, query: String): Boolean {
        if (normalize(query).isBlank()) return true
        return fields.any { field -> field != null && contains(field, query) }
    }

    /** Compares complete token sequences, including singular/plural variants. */
    fun sameWords(first: String, second: String): Boolean {
        val firstTokens = tokens(first)
        val secondTokens = tokens(second)
        if (firstTokens.isEmpty() || secondTokens.isEmpty()) return false
        return firstTokens.size == secondTokens.size &&
            firstTokens.indices.all { index -> tokensEquivalent(firstTokens[index], secondTokens[index]) }
    }

    fun containsWords(text: String, phrase: String): Boolean {
        val textTokens = tokens(text)
        val phraseTokens = tokens(phrase)
        if (phraseTokens.isEmpty()) return true
        if (phraseTokens.size > textTokens.size) return false
        return (0..(textTokens.size - phraseTokens.size)).any { start ->
            phraseTokens.indices.all { offset ->
                tokensEquivalent(textTokens[start + offset], phraseTokens[offset])
            }
        }
    }

    fun tokensEquivalent(first: String, second: String): Boolean {
        val firstToken = normalize(first)
        val secondToken = normalize(second)
        if (firstToken.isBlank() || secondToken.isBlank() || firstToken.contains(' ') ||
            secondToken.contains(' ')
        ) {
            return false
        }
        val firstForms = forms(firstToken)
        val secondForms = forms(secondToken)
        return firstForms.any { form -> form in secondForms }
    }

    private fun tokens(value: String): List<String> =
        normalize(value).split(' ').filter { it.isNotBlank() }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace(separators, " ")
        .trim()

    /** Generate possible singular forms instead of aggressively stemming every word. */
    private fun forms(token: String): Set<String> {
        val forms = linkedSetOf(token)
        if (token.length > 4 && token.endsWith("ies")) {
            forms += token.dropLast(3) + "y"
        }
        if (token.length > 4 && token.endsWith("es")) {
            forms += token.dropLast(2)
        }
        if (token.length > 4 && token.endsWith("ves")) {
            forms += token.dropLast(3) + "f"
            forms += token.dropLast(3) + "fe"
        }
        if (token.length > 3 && token.endsWith("s") &&
            !token.endsWith("ss") && !token.endsWith("us") && !token.endsWith("is")
        ) {
            forms += token.dropLast(1)
        }
        return forms
    }
}
