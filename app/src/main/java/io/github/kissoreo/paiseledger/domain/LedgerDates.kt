package io.github.kissoreo.paiseledger.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

object LedgerDates {
    /** The app's single display/input date format: DD/MM/YYYY. */
    val displayFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)

    fun format(date: LocalDate): String = date.format(displayFormatter)

    fun parseDisplay(value: String): LocalDate = LocalDate.parse(value.trim(), displayFormatter)

    fun formatEpochDay(epochDay: Long): String = format(LocalDate.ofEpochDay(epochDay))

    fun monthKey(month: YearMonth): String = month.toString()
}
