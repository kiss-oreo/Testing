package io.github.kissoreo.paiseledger.data.local

import androidx.room.TypeConverter
import io.github.kissoreo.paiseledger.domain.TransactionKind
import java.time.LocalDate
import java.time.YearMonth

class LedgerConverters {
    @TypeConverter
    fun kindFromString(value: String): TransactionKind = TransactionKind.valueOf(value)

    @TypeConverter
    fun kindToString(value: TransactionKind): String = value.name

    @TypeConverter
    fun dateFromEpochDay(value: Long): LocalDate = LocalDate.ofEpochDay(value)

    @TypeConverter
    fun dateToEpochDay(value: LocalDate): Long = value.toEpochDay()

    @TypeConverter
    fun monthFromString(value: String): YearMonth = YearMonth.parse(value)

    @TypeConverter
    fun monthToString(value: YearMonth): String = value.toString()
}
