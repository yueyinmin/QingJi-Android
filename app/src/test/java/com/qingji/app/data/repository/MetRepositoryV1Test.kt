package com.qingji.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.qingji.app.data.local.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MetRepositoryV1Test {
    @Test
    fun actionMetIsSavedQueriedAndDeletedWithoutCrossActionLeak() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = HealthRepository(context, dbOverride = db)

        repo.saveActionMet("user-a", 4.3)
        repo.saveActionMet("user-b", 7.0)

        assertEquals(4.3, repo.metFor("user-a", "custom_cardio").second, 0.0001)
        assertEquals(7.0, repo.metFor("user-b", "custom_cardio").second, 0.0001)
        assertEquals(2, repo.actionMetOverrides().size)

        repo.deleteActionMet("user-a")
        assertNull(repo.actionMetOverrides()["user-a"])
        assertEquals(7.0, repo.metFor("user-b", "custom_cardio").second, 0.0001)
        db.close()
    }
}
