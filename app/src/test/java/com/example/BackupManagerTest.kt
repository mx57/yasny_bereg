package com.example

import com.example.backup.BackupManager
import com.example.backup.BackupPayload
import com.example.backup.BackupResult
import com.example.data.local.CommunityPostEntity
import com.example.data.local.EmotionalState
import com.example.data.local.MotivationalBookmarkEntity
import com.example.data.local.PhysiologicalReadingEntity
import com.example.data.local.TherapyToneMode
import com.example.data.local.WellnessDiaryEntity
import com.example.ui.UserProfileState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Юнит-тесты логики резервных копий: работают в обычной JVM без Android.
 * SobrietyViewModel здесь не используется — только data-классы.
 */
class BackupManagerTest {

    private val passphrase = "correct horse battery"

    private fun samplePayload(): BackupPayload {
        val profile = UserProfileState(
            userName = "Мария Петрова",
            sobrietyStartMillis = 1_700_000_000_000L,
            dailySpendRub = 450,
            dailyPureEthanolMl = 180,
            currentEmotion = EmotionalState.PROUD,
            toneMode = TherapyToneMode.GENTLE,
            elderlyLargeFont = false,
            notificationHour = 7,
            notificationMinute = 30,
            notificationTimes = setOf("07:30", "13:00", "21:15"),
            dailyNotificationsEnabled = true,
            checkedSupplementIds = setOf("supplement_magnesium", "supplement_glycine"),
            completedMeditationsCount = 12,
            studiedMaterialIds = setOf("material_stress", "material_sleep"),
            userCommunityActionsCount = 5
        )
        val diaryEntry = WellnessDiaryEntity(
            id = 0L,
            timestampMillis = 1_700_000_100_000L,
            emotionalStateName = EmotionalState.ANXIOUS.name,
            cravingLevel = 6,
            sleepHours = 6.5f,
            encryptedSymptoms = "v1:AAAA:BBBB",
            encryptedComment = "v1:CCCC:DDDD",
            photoUriString = null,
            tookSupplements = true
        )
        val vitals = PhysiologicalReadingEntity(
            id = 0L,
            timestampMillis = 1_700_000_200_000L,
            heartRateBpm = 78,
            systolicBp = 124,
            diastolicBp = 82,
            stressIndex = 34,
            hrvRmssdMs = 41,
            sourceDevice = "BLE Пульсометр Polar H10",
            isCriticalAlert = false,
            encryptedNote = "v1:EEEE:FFFF"
        )
        val bookmark = MotivationalBookmarkEntity(
            itemId = "quote_17",
            bookmarkedAtMillis = 1_700_000_300_000L
        )
        val communityPost = CommunityPostEntity(
            id = 0L,
            authorName = "Андрей",
            authorAge = 42,
            soberDays = 96,
            categoryTag = "история",
            messageText = "Держусь уже три месяца, стало заметно легче.",
            supportCount = 27,
            isSupportedByMe = true,
            timestampMillis = 1_700_000_400_000L
        )
        return BackupPayload(
            formatVersion = BackupManager.FORMAT_VERSION,
            createdAtMillis = 1_700_000_500_000L,
            profile = profile,
            diaryEntries = listOf(diaryEntry),
            vitalsReadings = listOf(vitals),
            bookmarks = listOf(bookmark),
            communityPosts = listOf(communityPost)
        )
    }

    @Test
    fun `create and restore backup roundtrips all user data`() {
        val payload = samplePayload()

        val created = BackupManager.createBackupContent(passphrase, payload)
        assertTrue(
            "Создание копии должно завершаться Success",
            created is BackupResult.Success
        )
        val content = (created as BackupResult.Success).content
        assertTrue("У созданной копии должен быть текст файла", content != null)
        assertTrue(
            "Копия должна начинаться с префикса формата yb1:",
            content!!.startsWith("yb1:")
        )

        val restored = BackupManager.restoreBackupContent(content, passphrase)
        assertTrue(
            "Восстановление с верным паролем должно завершаться Success",
            restored is BackupResult.Success
        )
        val restoredPayload = (restored as BackupResult.Success).payload

        // Ключевые поля по требованию: имя профиля, запись дневника, замер.
        assertEquals(payload.profile.userName, restoredPayload.profile.userName)
        assertEquals(payload.diaryEntries.single(), restoredPayload.diaryEntries.single())
        assertEquals(payload.vitalsReadings.single(), restoredPayload.vitalsReadings.single())
        // Полный круг: все секции копии сохраняются без потерь.
        assertEquals(payload, restoredPayload)
    }

    @Test
    fun `restore with wrong passphrase returns error`() {
        val created = BackupManager.createBackupContent(passphrase, samplePayload())
        val content = (created as BackupResult.Success).content!!

        val restored = BackupManager.restoreBackupContent(content, "wrong horse battery")

        assertTrue(
            "Неверный пароль должен давать Error, а не Success",
            restored is BackupResult.Error
        )
        assertTrue(
            "Сообщение должно объяснить проблему с паролем",
            (restored as BackupResult.Error).message.contains("расшифровать")
        )
    }

    @Test
    fun `create with short passphrase returns error`() {
        val created = BackupManager.createBackupContent("short", samplePayload())

        assertTrue(
            "Пароль короче 8 символов должен отклоняться",
            created is BackupResult.Error
        )
        assertEquals(
            "Пароль должен быть не короче 8 символов — от него зависит защита копии.",
            (created as BackupResult.Error).message
        )
    }

    @Test
    fun `restore from garbage content returns error`() {
        val restored = BackupManager.restoreBackupContent(
            "это точно не резервная копия",
            passphrase
        )

        assertTrue(
            "Мусорное содержимое должно давать Error, а не Success",
            restored is BackupResult.Error
        )
        assertTrue(
            "Сообщение должно сообщать о повреждённом файле",
            (restored as BackupResult.Error).message.contains("поврежд")
        )
    }
}
