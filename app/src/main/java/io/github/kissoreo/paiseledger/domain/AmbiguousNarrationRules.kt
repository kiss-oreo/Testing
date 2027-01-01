package io.github.kissoreo.paiseledger.domain

import java.util.Locale

/**
 * Narrations that do not identify a spending category without a saved choice or
 * an explicit user rule. In particular, a UPI name is not evidence for Food/Bills.
 */
object AmbiguousNarrationRules {
    private val refundWords = setOf(
        "refund", "refunds", "reversal", "reversed", "chargeback", "chargebacks", "cashback"
    )

    fun isRefund(description: String): Boolean {
        val tokens = tokens(description)
        return tokens.any { token ->
            refundWords.any { TextMatcher.tokensEquivalent(token, it) }
        }
    }

    fun isUpi(description: String): Boolean =
        tokens(description).any { TextMatcher.tokensEquivalent(it, "upi") }

    fun isShopPayment(description: String): Boolean =
        StatementReferenceRules.isShopPayment(description)

    fun isAmbiguous(description: String): Boolean = isUpi(description) || isRefund(description)

    private fun tokens(description: String): List<String> = description
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .split(' ')
        .filter { it.isNotBlank() }
}
