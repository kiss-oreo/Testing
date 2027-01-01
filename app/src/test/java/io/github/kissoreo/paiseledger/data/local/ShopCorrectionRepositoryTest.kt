package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.kissoreo.paiseledger.domain.AiCategoryProposal
import io.github.kissoreo.paiseledger.domain.CategoryChoice
import io.github.kissoreo.paiseledger.domain.CategoryMatchReason
import io.github.kissoreo.paiseledger.domain.CategorySuggestionInference
import io.github.kissoreo.paiseledger.domain.CategorySuggestionRules
import io.github.kissoreo.paiseledger.domain.CsvCategoryRules
import io.github.kissoreo.paiseledger.domain.CsvReviewRow
import io.github.kissoreo.paiseledger.domain.CsvTransaction
import io.github.kissoreo.paiseledger.domain.ShopNameMatcher
import io.github.kissoreo.paiseledger.domain.TransactionKind
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShopCorrectionRepositoryTest {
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
        description: String,
        categoryId: Long? = null
    ) = CsvReviewRow(
        rowNumber = rowNumber,
        categoryId = categoryId,
        transaction = CsvTransaction(
            amountPaise = 100_000L,
            kind = TransactionKind.EXPENSE,
            description = description,
            occurredOn = LocalDate.of(2026, 1, 15)
        )
    )

    @Test
    fun `manual correction is remembered for the same shop without UTR`() {
        val food = category("Food")
        val description = "Paid to Zqx Shop | Transaction ID: T000123"
        val imported = row(1, description, food).copy(
            reference = "FAKE-UTR-123456",
            transactionId = "T000123"
        )

        val saved = runBlocking { repository.save(listOf(imported)) }

        assertNull(saved.error)
        val corrections = runBlocking { repository.correctionHistory() }
        assertEquals(1, corrections.size)
        assertTrue(corrections.single().isCorrection)
        assertEquals(
            ShopNameMatcher.key("Paid to Zqx Shop | UTR: FAKE-UTR-999999"),
            ShopNameMatcher.key(corrections.single().description)
        )
    }

    @Test
    fun `automatic word assignment is saved but not learned`() = runBlocking {
        val hardware = category("Hardware")
        val original = row(1, "Havells")
        val result = CategorySuggestionInference { _, _ -> "Food" }.run(
            listOf(original),
            listOf(CategoryChoice(hardware, "Hardware")),
            modelAvailable = false
        )
        val applied = CategorySuggestionRules.applySuggestions(listOf(original), result.suggestions)

        val saved = repository.save(applied)

        assertNull(saved.error)
        val transactions = database.transactionDao().observeAll().first()
        assertEquals(1, transactions.size)
        assertFalse(transactions.single().categoryConfirmed)
        assertTrue(repository.correctionHistory().isEmpty())
    }

    @Test
    fun `accepted similar proposal becomes a persistent correction`() {
        val food = category("Food")
        val proposed = row(1, "Zqx Shpo").copy(
            aiProposal = AiCategoryProposal(food),
            aiCheck = true,
            matchReason = CategoryMatchReason.SIMILAR
        )
        val accepted = CsvCategoryRules.acceptAiProposal(listOf(proposed), 1)

        val saved = runBlocking { repository.save(accepted) }

        assertNull(saved.error)
        val corrections = runBlocking { repository.correctionHistory() }
        assertEquals(1, corrections.size)
        assertEquals(food, corrections.single().categoryId)
    }

}
