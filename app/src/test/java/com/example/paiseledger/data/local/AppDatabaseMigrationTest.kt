package com.example.paiseledger.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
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

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java.canonicalName
    )

    @Test
    fun `migration one to two preserves transactions and adds ledger tables`() {
        val occurredOn = LocalDate.of(2026, 1, 15).toEpochDay()
        val versionOne = helper.createDatabase(TEST_DATABASE, 1)
        try {
            versionOne.execSQL(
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
            versionOne.execSQL(
                "CREATE INDEX index_transactions_categoryId ON transactions (categoryId)"
            )
            versionOne.execSQL(
                "CREATE INDEX index_transactions_occurredOn ON transactions (occurredOn)"
            )
            versionOne.execSQL(
                "INSERT INTO transactions " +
                    "(amountPaise, currency, kind, categoryId, description, occurredOn, note) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?)",
                arrayOf(
                    123_456_789L,
                    "INR",
                    "EXPENSE",
                    7L,
                    "Fake test purchase",
                    occurredOn,
                    "Fake test note"
                )
            )
        } finally {
            versionOne.close()
        }

        val migrated = helper.runMigrationsAndValidate(
            TEST_DATABASE,
            2,
            true,
            AppDatabase.MIGRATION_1_2
        )
        try {
            migrated.query("SELECT amountPaise, currency, description, note FROM transactions").use { cursor ->
                assertEquals(1, cursor.getCount())
                assertEquals(true, cursor.moveToFirst())
                assertEquals(123_456_789L, cursor.getLong(0))
                assertEquals("INR", cursor.getString(1))
                assertEquals("Fake test purchase", cursor.getString(2))
                assertEquals("Fake test note", cursor.getString(3))
            }
            migrated.query("SELECT COUNT(*) FROM categories").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            migrated.query("SELECT COUNT(*) FROM budgets").use { cursor ->
                assertEquals(true, cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        } finally {
            migrated.close()
        }
    }
}
