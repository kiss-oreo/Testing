package io.github.kissoreo.paiseledger.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import io.github.kissoreo.paiseledger.domain.INR
import io.github.kissoreo.paiseledger.domain.TransactionKind
import java.time.LocalDate
import java.time.YearMonth

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["categoryId"], name = "index_transactions_categoryId"),
        Index(value = ["occurredOn"], name = "index_transactions_occurredOn")
    ]
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountPaise: Long,
    val currency: String = INR,
    val kind: TransactionKind,
    val categoryId: Long,
    val description: String,
    val occurredOn: LocalDate,
    val note: String = "",
    /** False for automatic word/history fills; true for manual or accepted choices. */
    @ColumnInfo(defaultValue = "1")
    val categoryConfirmed: Boolean = true
) {
    init {
        require(amountPaise >= 0) { "Transaction amount cannot be negative" }
        require(currency == INR) { "Only INR is supported" }
    }
}

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String
)

/** A manual shop correction, keyed without transaction IDs or UTRs. */
@Entity(tableName = "shop_category_corrections")
data class ShopCategoryCorrectionEntity(
    @PrimaryKey val shopKey: String,
    val categoryId: Long,
    val categoryName: String,
    val shopName: String
)

@Entity(
    tableName = "budgets",
    indices = [
        Index(
            value = ["categoryId", "month"],
            name = "index_budgets_categoryId_month",
            unique = true
        )
    ]
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val month: YearMonth,
    val amountPaise: Long,
    val currency: String = INR
) {
    init {
        require(amountPaise >= 0) { "Budget amount cannot be negative" }
        require(currency == INR) { "Only INR is supported" }
    }
}
