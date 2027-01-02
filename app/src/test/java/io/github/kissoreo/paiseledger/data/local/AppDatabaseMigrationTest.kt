package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDatabaseMigrationTest {
    private companion object {
        const val TEST_DATABASE = "migration-test.db"
    }

    @Test
    fun `Room migrations preserve transactions and add ledger tables`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(TEST_DATABASE)
        val occurredOn = LocalDate.of(2026, 1, 15)

        try {
            createVersionOneDatabase(context, occurredOn)

            // Opening the real Room database makes Room run all additive migrations,
            // and validate the resulting v4 schema. No destructive fallback is used.
            val database = Room.databaseBuilder(
                context,
                AppDatabase::class.java,
                TEST_DATABASE
            )
                .addMigrations(
                    AppDatabase.MIGRATION_1_2,
                    AppDatabase.MIGRATION_2_3,
                    AppDatabase.MIGRATION_3_4
                )
                .build()
            try {
                val transaction = runBlocking { database.transactionDao().findById(1L) }
                assertNotNull(transaction)
                assertEquals(123_456_789L, transaction!!.amountPaise)
                assertEquals("INR", transaction.currency)
                assertEquals("Fake test purchase", transaction.description)
                assertEquals("Fake test note", transaction.note)
                assertEquals(occurredOn, transaction.occurredOn)
                assertTrue(transaction.categoryConfirmed)

                val categories = runBlocking { database.categoryDao().observeAll().first() }
                val budgets = runBlocking { database.budgetDao().observeAll().first() }
                assertEquals(0, categories.size)
                assertEquals(0, budgets.size)
                assertEquals(
                    0,
                    runBlocking { database.shopCorrectionDao().getAll().size }
                )
                assertEquals(
                    4,
                    database.openHelper.readableDatabase.version
                )
            } finally {
                database.close()
            }
        } finally {
            context.deleteDatabase(TEST_DATABASE)
        }
    }

    private fun createVersionOneDatabase(context: Context, occurredOn: LocalDate) {
        val databaseFile = context.getDatabasePath(TEST_DATABASE)
        databaseFile.parentFile?.mkdirs()
        val database = SQLiteDatabase.openOrCreateDatabase(databaseFile.absolutePath, null)
        try {
            database.version = 1
            database.execSQL(
                "CREATE TABLE transactions (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "amountPaise INTEGER NOT NULL, " +
                    "currency TEXT NOT NULL, " +
                    "kind TEXT NOT NULL, " +
                    "categoryId INTEGER NOT NULL, " +
                    "description TEXT NOT NULL, " +
                    "occurredOn INTEGER NOT NULL, " +
                    "note TEXT NOT NULL)"
            )
            database.execSQL(
                "CREATE INDEX index_transactions_categoryId ON transactions (categoryId)"
            )
            database.execSQL(
                "CREATE INDEX index_transactions_occurredOn ON transactions (occurredOn)"
            )
            database.execSQL(
                "INSERT INTO transactions " +
                    "(amountPaise, currency, kind, categoryId, description, occurredOn, note) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any>(
                    123_456_789L,
                    "INR",
                    "EXPENSE",
                    7L,
                    "Fake test purchase",
                    occurredOn.toEpochDay(),
                    "Fake test note"
                )
            )
        } finally {
            database.close()
        }
    }
}
