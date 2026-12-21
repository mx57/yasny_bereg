package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CommunityPostEntity
import com.example.data.local.EmotionalState
import com.example.data.local.MotivationalBookmarkEntity
import com.example.data.local.PhysiologicalReadingEntity
import com.example.data.local.SobrietyDatabase
import com.example.data.local.SobrietyDao
import com.example.data.local.WellnessDiaryEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Тесты DAO (аудит, этап 3): вставка/чтение/обновление/удаление записей
 * дневника и замеров на in-memory базе под Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
class SobrietyDaoTest {

    private lateinit var db: SobrietyDatabase
    private lateinit var dao: SobrietyDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, SobrietyDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.sobrietyDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun diaryEntry(ts: Long, craving: Int = 3) = WellnessDiaryEntity(
        timestampMillis = ts,
        emotionalStateName = EmotionalState.ANXIOUS.name,
        cravingLevel = craving,
        sleepHours = 6.5f,
        encryptedSymptoms = "v2:enc-symptoms",
        encryptedComment = "v2:enc-comment"
    )

    @Test
    fun insertAndReadDiaryEntry_sortedByTimestampDesc() = runTest {
        dao.insertDiaryEntry(diaryEntry(ts = 1_000L, craving = 5))
        dao.insertDiaryEntry(diaryEntry(ts = 3_000L, craving = 1))
        dao.insertDiaryEntry(diaryEntry(ts = 2_000L, craving = 9))

        val all = dao.observeDiaryEntries().first()

        assertEquals(listOf(3_000L, 2_000L, 1_000L), all.map { it.timestampMillis })
    }

    @Test
    fun updateDiaryEntry_rewritesFields() = runTest {
        val id = dao.insertDiaryEntry(diaryEntry(ts = 10_000L, craving = 8))
        val original = dao.observeDiaryEntries().first().single()
        dao.updateDiaryEntry(
            original.copy(cravingLevel = 2, encryptedComment = "v2:updated")
        )

        val updated = dao.observeDiaryEntries().first().single()
        assertEquals(id, updated.id)
        assertEquals(2, updated.cravingLevel)
        assertEquals("v2:updated", updated.encryptedComment)
    }

    @Test
    fun deleteDiaryEntry_removesRow() = runTest {
        dao.insertDiaryEntry(diaryEntry(ts = 42_000L))
        val id = dao.observeDiaryEntries().first().single().id

        dao.deleteDiaryEntry(id)

        assertTrue(dao.observeDiaryEntries().first().isEmpty())
    }

    @Test
    fun physiologicalReadings_sortedAndStoredHonest() = runTest {
        dao.insertPhysiologicalReading(
            PhysiologicalReadingEntity(
                timestampMillis = 100L,
                heartRateBpm = 72,
                systolicBp = 0,
                diastolicBp = 0,
                stressIndex = 0,
                hrvRmssdMs = 0,
                sourceDevice = "Ручной ввод / тонометр"
            )
        )
        val reading = dao.observePhysiologicalReadings().first().single()
        // 0 = «не измерено»: DAO не подменяет значений
        assertEquals(0, reading.systolicBp)
        assertEquals(72, reading.heartRateBpm)
    }

    @Test
    fun bookmarks_andCommunityPosts_roundtrip() = runTest {
        dao.addBookmark(MotivationalBookmarkEntity(itemId = "quote_1", bookmarkedAtMillis = 77L))
        dao.insertCommunityPost(
            CommunityPostEntity(
                authorName = "Мария",
                authorAge = 61,
                soberDays = 14,
                categoryTag = "Личный опыт",
                messageText = "Держусь рядом с вами"
            )
        )

        assertEquals("quote_1", dao.observeBookmarks().first().single().itemId)
        assertEquals(1, dao.countCommunityPosts())
    }
}
