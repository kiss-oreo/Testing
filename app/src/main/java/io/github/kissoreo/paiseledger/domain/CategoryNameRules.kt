package io.github.kissoreo.paiseledger.domain

import java.util.Locale

/** Validation and conservative near-duplicate handling for proposed category names. */
object CategoryNameRules {
    const val MAX_NAME_CHARACTERS = 40
    const val MAX_NAME_WORDS = 4

    /** Returns a short, safe display name, or null for unsafe/ambiguous input. */
    fun normalizeName(name: String): String? {
        val trimmed = name.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isEmpty() || trimmed.length > MAX_NAME_CHARACTERS ||
            trimmed.equals("Unsure", ignoreCase = true) ||
            trimmed.any { it.isISOControl() } ||
            !trimmed.first().isLetterOrDigit() || !trimmed.last().isLetterOrDigit()
        ) {
            return null
        }
        val allowedPunctuation = setOf('&', '/', '-', '\'')
        if (trimmed.any { character ->
                !character.isLetterOrDigit() && !character.isWhitespace() &&
                    character !in allowedPunctuation
            }
        ) {
            return null
        }
        if (trimmed.split(' ').count { it.isNotBlank() } > MAX_NAME_WORDS) return null
        return trimmed
    }

    /** A case/punctuation-insensitive key used only for grouping, not persistence. */
    fun key(name: String): String = name
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    /** Bill/Bills and case/punctuation variants are near-duplicates. */
    fun equivalent(first: String, second: String): Boolean {
        if (key(first).isEmpty() || key(second).isEmpty()) return false
        if (TextMatcher.sameWords(first, second)) return true
        // Also cover simple plural spellings not handled by the ledger's
        // conservative stemming (for example Fee/Fees).
        val firstKey = key(first)
        val secondKey = key(second)
        return !firstKey.contains(' ') && !secondKey.contains(' ') &&
            firstKey.length > 2 && secondKey.length > 2 &&
            (firstKey + "s" == secondKey || secondKey + "s" == firstKey)
    }

    /** Rejects sentence-like AI replies while allowing useful short names. */
    fun isPlausibleNewName(name: String): Boolean {
        val proseWords = setOf(
            "a", "an", "the", "i", "you", "we", "category", "suggest", "suggestion",
            "return", "use", "think", "please", "because", "is", "are", "to", "from",
            "this", "that", "not", "no", "yes", "maybe", "perhaps", "unknown", "unsure",
            "or", "and", "with"
        )
        return key(name).split(' ').none { it in proseWords }
    }

    fun existingMatches(
        name: String,
        categories: List<CategoryChoice>
    ): List<CategoryChoice> = categories.filter { equivalent(it.name, name) }

    /**
     * Reuses one existing name when unambiguous. Null means invalid input or
     * multiple existing near-duplicates, which must be reviewed rather than guessed.
     */
    fun canonicalName(name: String, categories: List<CategoryChoice>): String? {
        val usableCategories = categories.filter {
            !it.name.equals("Unsure", ignoreCase = true) &&
                it.name.none { character -> character.isISOControl() }
        }
        // Existing user-created names may contain punctuation that a new short
        // name cannot use. Match those names before applying new-name validation.
        val directMatches = existingMatches(name, usableCategories)
        val directExact = directMatches.filter { key(it.name) == key(name.trim()) }
        if (directExact.size == 1) return directExact.single().name
        if (directMatches.size == 1) return directMatches.single().name

        val normalized = normalizeName(name) ?: return null
        val matches = existingMatches(normalized, usableCategories)
        val exact = matches.filter { key(it.name) == key(normalized) }
        return when {
            exact.size == 1 -> exact.single().name
            matches.size == 1 -> matches.single().name
            matches.isEmpty() -> normalized
            else -> null
        }
    }
}
