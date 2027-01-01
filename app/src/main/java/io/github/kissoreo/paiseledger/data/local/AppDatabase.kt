package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TransactionEntity::class,
        CategoryEntity::class,
        BudgetEntity::class,
        ShopCategoryCorrectionEntity::class
    ],
    version = 4,
    exportSchema = false
)
@TypeConverters(LedgerConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao
    abstract fun categoryDao(): CategoryDao
    abstract fun budgetDao(): BudgetDao
    abstract fun shopCorrectionDao(): ShopCorrectionDao

    companion object {
        /**
         * Version 1 contained transactions only. Version 2 adds categories and budgets.
         * This migration only creates new tables/indexes; it never drops or rewrites rows.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS categories (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL)"
                )
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS budgets (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "categoryId INTEGER NOT NULL, " +
                        "month TEXT NOT NULL, " +
                        "amountPaise INTEGER NOT NULL, " +
                        "currency TEXT NOT NULL)"
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_budgets_categoryId_month " +
                        "ON budgets (categoryId, month)"
                )
            }
        }

        /** Version 3 adds persistent shop corrections without touching ledger rows. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS shop_category_corrections (" +
                        "shopKey TEXT NOT NULL, " +
                        "categoryId INTEGER NOT NULL, " +
                        "categoryName TEXT NOT NULL, " +
                        "shopName TEXT NOT NULL, " +
                        "PRIMARY KEY(shopKey))"
                )
            }
        }

        /** Version 4 records whether a saved category choice may become history. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE transactions ADD COLUMN categoryConfirmed " +
                        "INTEGER NOT NULL DEFAULT 1"
                )
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "paise_ledger.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
