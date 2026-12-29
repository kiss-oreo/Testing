package io.github.kissoreo.paiseledger.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CategoryDaoTest {
    @Test
    fun `renaming a category preserves its id`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val categoryId = runBlocking {
                database.categoryDao().insert(CategoryEntity(name = "Fake old name"))
            }
            runBlocking {
                database.categoryDao().update(
                    CategoryEntity(id = categoryId, name = "Fake new name")
                )
            }

            val categories = runBlocking { database.categoryDao().observeAll().first() }
            assertEquals(1, categories.size)
            assertEquals(categoryId, categories.single().id)
            assertEquals("Fake new name", categories.single().name)
        } finally {
            database.close()
        }
    }
}
