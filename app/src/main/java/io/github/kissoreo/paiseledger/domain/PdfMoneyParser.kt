package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.Locale

/** PDF-specific decoding around the app's strict, integer-paise INR parser. */
object PdfMoneyParser {
    private val dateFormatters = listOf(
        dateFormatter("dd-MM-uuuu", Locale.ROOT),
        dateFormatter("dd/MM/uuuu", Locale.ROOT),
        dateFormatter("dd MMM uuuu", Locale.ENGLISH),
        dateFormatter("d MMM uuuu", Locale.ENGLISH),
        dateFormatter("MMM d, uuuu", Locale.ENGLISH),
        dateFormatter("MMM d uuuu", Locale.ENGLISH)
    )

    fun parseDate(raw: String): LocalDate? {
        val value = raw.trim().replace(Regex("\\s+"), " ")
        return dateFormatters.firstNotNullOfOrNull { formatter ->
            try {
                LocalDate.parse(value, formatter)
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    fun formatForReview(date: LocalDate): String = LedgerDates.format(date)

    /**
     * Parses ₹/Rs amounts, Indian or conventional comma grouping, and accounting
     * parentheses. The returned value is signed paise; callers validate direction.
     */
    fun parseInrPaise(raw: String): Long? {
        var value = raw.trim()
            .replace("\u00a0", " ")
            .replace('−', '-')
            .replace(Regex("\\s+"), "")
        if (value.isEmpty()) return null

        var parenthesized = false
        if (value.startsWith("(") && value.endsWith(")")) {
            parenthesized = true
            value = value.substring(1, value.length - 1)
        }
        value = value.replace(Regex("(?i)^rs\\.?"), "")
        value = value.replace(Regex("(?i)(dr|cr)\\.?$"), "")
        value = value.replace(Regex("(?i)^(dr|cr)\\.?"), "")
        if (value.isEmpty()) return null

        return try {
            val parsed = InrMoney.parse(value)
            if (parenthesized) {
                if (parsed == Long.MIN_VALUE) null else -parsed
            } else {
                parsed
            }
        } catch (_: Exception) {
            null
        }
    }

    fun formatInr(paise: Long): String = InrMoney.format(paise)

    private fun dateFormatter(pattern: String, locale: Locale): DateTimeFormatter =
        DateTimeFormatter.ofPattern(pattern, locale).withResolverStyle(ResolverStyle.STRICT)
}
