package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.kissoreo.paiseledger.domain.TransactionKind
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TransactionDaoTest {
    @Test
    fun `DAO search uses case insensitive singular plural matching`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val billCategoryId = runBlocking {
                database.categoryDao().insert(CategoryEntity(name = "Bill"))
            }
            val foodCategoryId = runBlocking {
                database.categoryDao().insert(CategoryEntity(name = "Food"))
            }
            val descriptionTransactionId = runBlocking {
                database.transactionDao().insert(
                    transaction("TNEB bill payment", "", foodCategoryId, 15)
                )
            }
            val categoryTransactionId = runBlocking {
                database.transactionDao().insert(
                    transaction("TNEB payment", "", billCategoryId, 16)
                )
            }
            val noteTransactionId = runBlocking {
                database.transactionDao().insert(
                    transaction("Fake purchase", "Monthly CATEGORY", foodCategoryId, 17)
                )
            }

            val pluralMatches = runBlocking {
                database.transactionDao().search("BILLS").first()
            }
            assertEquals(
                listOf(categoryTransactionId, descriptionTransactionId),
                pluralMatches.map { it.id }
            )

            val noteMatches = runBlocking {
                database.transactionDao().search("categories").first()
            }
            assertEquals(listOf(noteTransactionId), noteMatches.map { it.id })
        } finally {
            database.close()
        }
    }

    private fun transaction(
        description: String,
        note: String,
        categoryId: Long,
        day: Int
    ) = TransactionEntity(
        amountPaise = 100_000L,
        kind = TransactionKind.EXPENSE,
        categoryId = categoryId,
        description = description,
        occurredOn = LocalDate.of(2026, 1, day),
        note = note
    )
}
