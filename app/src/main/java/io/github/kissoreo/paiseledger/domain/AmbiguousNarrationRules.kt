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

    fun isAmbiguous(description: String): Boolean {
        val tokens = description
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .split(' ')
            .filter { it.isNotBlank() }
        val upi = tokens.any { TextMatcher.tokensEquivalent(it, "upi") }
        val refund = tokens.any { token ->
            refundWords.any { TextMatcher.tokensEquivalent(token, it) }
        }
        // Conservative fallback: an unrecognized UPI narration may be a payment
        // to a person. It stays Unsure unless history or an explicit rule resolves it.
        return upi || refund
    }
}
