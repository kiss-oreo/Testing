package io.github.kissoreo.paiseledger.domain

import java.math.BigInteger

/** The only currency supported by this app. Amounts are always integer paise. */
const val INR: String = "INR"

data class Money(
    val amountPaise: Long,
    val currency: String = INR
) {
    init {
        require(currency == INR) { "Only INR is supported" }
    }

    operator fun plus(other: Money): Money {
        require(currency == other.currency)
        return Money(Math.addExact(amountPaise, other.amountPaise), currency)
    }

    operator fun minus(other: Money): Money {
        require(currency == other.currency)
        return Money(Math.subtractExact(amountPaise, other.amountPaise), currency)
    }
}

object InrMoney {
    private val groupedInteger = Regex(
        "^(?:\\d+|\\d{1,3}(?:,\\d{2})*,\\d{3}|\\d{1,3}(?:,\\d{3})+)$"
    )

    /** Formats paise with Indian grouping, for example 123456789L -> ₹12,34,567.89. */
    fun format(amountPaise: Long): String {
        val value = BigInteger.valueOf(amountPaise)
        val negative = value.signum() < 0
        val absolute = value.abs()
        val rupeesAndPaise = absolute.divideAndRemainder(BigInteger.valueOf(100))
        val groupedRupees = groupIndian(rupeesAndPaise[0].toString())
        val paise = rupeesAndPaise[1].toString().padStart(2, '0')
        return (if (negative) "-" else "") + "₹" + groupedRupees + "." + paise
    }

    /**
     * Parses a rupee amount into paise without floating point.
     * Accepts plain digits and Indian or conventional comma grouping.
     */
    fun parse(input: String): Long {
        var value = input.trim()
            .replace("₹", "")
            .replace("Rs.", "")
            .replace("Rs", "")
            .replace(" ", "")
            .replace("\u00a0", "")
        if (value.isEmpty()) throw IllegalArgumentException("Amount is empty")

        var negative = false
        if (value.startsWith("+") || value.startsWith("-")) {
            negative = value[0] == '-'
            value = value.substring(1)
        }
        if (value.isEmpty()) throw IllegalArgumentException("Amount is empty")

        val parts = value.split('.')
        require(parts.size <= 2) { "Too many decimal separators" }
        val integerPart = parts[0]
        val fractionPart = parts.getOrElse(1) { "" }
        // Bank statements sometimes print an opening balance as `.00` rather
        // than `0.00`. A decimal fraction still makes that form unambiguous.
        val leadingDecimal = integerPart.isEmpty() && parts.size == 2 && fractionPart.isNotEmpty()
        require(integerPart.isNotEmpty() || leadingDecimal) { "Invalid rupee amount" }
        require(integerPart.isEmpty() || groupedInteger.matches(integerPart)) {
            "Invalid rupee amount"
        }
        require(fractionPart.length <= 2 && fractionPart.all { it.isDigit() }) {
            "Amount must have at most two decimal places"
        }

        val rupees = if (integerPart.isEmpty()) 0L else integerPart.replace(",", "").toLong()
        val fractionPaise = when (fractionPart.length) {
            0 -> 0L
            1 -> (fractionPart[0].digitToInt() * 10).toLong()
            2 -> fractionPart.toLong()
            else -> throw IllegalArgumentException("Invalid decimal places")
        }
        val result = try {
            Math.addExact(Math.multiplyExact(rupees, 100L), fractionPaise)
        } catch (error: ArithmeticException) {
            throw IllegalArgumentException("Amount is too large", error)
        }
        return if (negative) Math.negateExact(result) else result
    }

    private fun groupIndian(rupees: String): String {
        if (rupees.length <= 3) return rupees
        val lastThree = rupees.takeLast(3)
        val leading = rupees.dropLast(3)
        val groups = mutableListOf<String>()
        var end = leading.length
        while (end > 0) {
            val start = maxOf(0, end - 2)
            groups.add(0, leading.substring(start, end))
            end = start
        }
        return groups.joinToString(",") + "," + lastThree
    }
}
