package io.github.kissoreo.paiseledger.domain

/** Validation shared by category add, rename, and delete operations. */
object CategoryRules {
    /** Returns a trimmed, non-blank name, or null when the input is invalid. */
    fun normalizeName(name: String): String? = name.trim().takeIf { it.isNotBlank() }

    /** A category with dependent records must not be deleted. */
    fun canDelete(transactionCount: Int, budgetCount: Int): Boolean =
        transactionCount == 0 && budgetCount == 0
}
