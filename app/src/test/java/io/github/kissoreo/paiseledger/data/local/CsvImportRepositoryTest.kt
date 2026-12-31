package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.kissoreo.paiseledger.domain.AiCategoryProposal
import io.github.kissoreo.paiseledger.domain.CsvCategoryRules
import io.github.kissoreo.paiseledger.domain.CsvReviewRow
import io.github.kissoreo.paiseledger.domain.CsvTransaction
import io.github.kissoreo.paiseledger.domain.TransactionKind
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CsvImportRepositoryTest {
    private lateinit var database: AppDatabase
    private lateinit var repository: CsvImportRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repository = CsvImportRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun category(name: String): Long = runBlocking {
        database.categoryDao().insert(CategoryEntity(name = name))
    }

    private fun row(
        rowNumber: Int,
        categoryId: Long?,
        description: String,
        included: Boolean = true
    ) = CsvReviewRow(
        rowNumber = rowNumber,
        categoryId = categoryId,
        included = included,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = TransactionKind.EXPENSE,
            description = description,
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `save uses each reviewed row category and ignores excluded rows`() {
        val firstCategory = category("Fake food")
        val secondCategory = category("Fake travel")
        val rows = listOf(
            row(2, firstCategory, "Fake first"),
            row(3, secondCategory, "Fake second"),
            row(4, null, "Fake excluded", included = false)
        )

        val result = runBlocking { repository.save(rows) }

        assertNull(result.error)
        assertEquals(2, result.insertedCount)
        val saved = runBlocking { database.transactionDao().observeAll().first() }
        assertEquals(2, saved.size)
        assertEquals(firstCategory, saved.single { it.description == "Fake first" }.categoryId)
        assertEquals(secondCategory, saved.single { it.description == "Fake second" }.categoryId)
    }

    @Test
    fun `save blocks a selected row without category and identifies it`() {
        val categoryId = category("Fake existing")
        val rows = listOf(
            row(2, categoryId, "Fake valid"),
            row(3, null, "Fake missing"),
            row(4, null, "Fake excluded", included = false)
        )

        val result = runBlocking { repository.save(rows) }

        assertNotNull(result.error)
        assertTrue(result.error.orEmpty().contains("3"))
        assertFalse(result.error.orEmpty().contains("4"))
        assertEquals(0, runBlocking { database.transactionDao().observeAll().first().size })
    }

    @Test
    fun `save blocks an invalid category without inserting other rows`() {
        val categoryId = category("Fake valid")
        val rows = listOf(
            row(2, categoryId, "Fake valid"),
            row(3, 999L, "Fake deleted category")
        )

        val result = runBlocking { repository.save(rows) }

        assertTrue(result.error.orEmpty().contains("no longer exists"))
        assertTrue(result.error.orEmpty().contains("3"))
        assertEquals(0, runBlocking { database.transactionDao().observeAll().first().size })
    }

    @Test
    fun `save blocks selected zero amounts and ignores excluded zero amounts`() {
        val categoryId = category("Fake existing")
        val zero = CsvTransaction(
            amountPaise = 0L,
            kind = TransactionKind.EXPENSE,
            description = "Fake zero",
            occurredOn = LocalDate.of(2026, 1, 15)
        )
        val rows = listOf(
            row(2, categoryId, "Fake zero").copy(transaction = zero),
            row(3, categoryId, "Fake valid"),
            row(4, null, "Fake excluded zero", included = false).copy(transaction = zero)
        )

        val result = runBlocking { repository.save(rows) }

        assertTrue(result.error.orEmpty().contains("2"))
        assertFalse(result.error.orEmpty().contains("4"))
        assertEquals(0, runBlocking { database.transactionDao().observeAll().first().size })
    }

    @Test
    fun `save blocks an unconfirmed AI proposal until it is accepted`() {
        val categoryId = category("Fake food")
        val proposed = row(2, null, "Fake AI narration").copy(
            aiProposal = AiCategoryProposal(categoryId),
            aiCheck = true
        )

        val blocked = runBlocking { repository.save(listOf(proposed)) }

        assertNotNull(blocked.error)
        assertTrue(blocked.error.orEmpty().contains("AI - check"))
        assertEquals(0, runBlocking { database.transactionDao().observeAll().first().size })

        val accepted = CsvCategoryRules.acceptAiProposal(listOf(proposed), 2)
        val saved = runBlocking { repository.save(accepted) }
        assertNull(saved.error)
        assertEquals(1, saved.insertedCount)
    }

    @Test
    fun `adding a category does not alter review rows`() {
        val rows = listOf(row(2, null, "Fake review"))
        val originalRows = rows.toList()

        val categoryId = runBlocking { repository.addCategory("  Fake new category  ") }

        assertNotNull(categoryId)
        assertEquals(originalRows, rows)
        assertNull(rows.single().categoryId)
        val savedCategory = runBlocking {
            database.categoryDao().observeAll().first().single { it.id == categoryId }
        }
        assertEquals("Fake new category", savedCategory.name)
    }
}
