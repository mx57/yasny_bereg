package com.example

import com.example.data.local.EmotionalState
import com.example.data.local.PhysiologicalReadingEntity
import com.example.data.local.WellnessDiaryEntity
import com.example.export.DoctorReportExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Тесты экспортёра отчёта для врача (аудит, этап 3): CSV-экранирование,
 * честное отображение «не записано», заглушки расшифровки.
 */
@RunWith(RobolectricTestRunner::class)
class DoctorReportExporterTest {

    private fun diary(symptomsEncrypted: String, ts: Long = 1_000L) = WellnessDiaryEntity(
        timestampMillis = ts,
        emotionalStateName = EmotionalState.CALM.name,
        cravingLevel = 4,
        sleepHours = 7f,
        encryptedSymptoms = symptomsEncrypted,
        encryptedComment = "текст без спецсимволов"
    )

    @Test
    fun `csv escapes quotes and keeps semicolons inside quoted fields`() {
        val tricky = "Головная боль; тяга «сильная» и \"цитата\""
        val csv = DoctorReportExporter.buildDoctorCsvReport(
            diaryEntries = listOf(diary(tricky)),
            vitalsReadings = emptyList()
        )
        val field = "\"Головная боль; тяга «сильная» и \"\"цитата\"\"\""
        assertTrue("Поле должно быть в кавычках с удвоенными кавычками", csv.contains(field))
        // Разбор с учётом кавычек: разделитель внутри поля не создаёт колонку
        val dataRow = csv.lineSequence().first { it.startsWith("ДНЕВНИК;") }
        val columns = splitCsvRow(dataRow)
        assertEquals("Должно быть ровно 8 колонок", 8, columns.size)
        // Распарсенное значение равно исходному тексту с кавычками и ; внутри
        assertEquals(tricky, columns[6])
    }

    /** Мини-парсер CSV-строки с кавычками (RFC 4188): разделитель ; вне кавычек. */
    private fun splitCsvRow(row: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < row.length) {
            val ch = row[i]
            when {
                ch == '"' && inQuotes && i + 1 < row.length && row[i + 1] == '"' -> {
                    sb.append('"'); i++
                }
                ch == '"' -> inQuotes = !inQuotes
                ch == ';' && !inQuotes -> {
                    out.add(sb.toString()); sb.clear()
                }
                else -> sb.append(ch)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }

    @Test
    fun `csv shows honest not-measured instead of zero`() {
        val reading = PhysiologicalReadingEntity(
            timestampMillis = 2_000L,
            heartRateBpm = 0,      // замер только давления
            systolicBp = 135,
            diastolicBp = 85,
            stressIndex = 0,
            hrvRmssdMs = 0,
            sourceDevice = "Тонометр"
        )
        val csv = DoctorReportExporter.buildDoctorCsvReport(
            diaryEntries = emptyList(),
            vitalsReadings = listOf(reading)
        )
        val row = csv.lineSequence().first { it.startsWith("ЗАМЕР;") }
        assertTrue(row.contains("ЧСС не записано"))
        assertTrue(row.contains("АД 135/85"))
        assertFalse("Нулевой пульс не должен показываться как 0", row.contains("ЧСС 0"))
    }

    @Test
    fun `csv and html use decryption placeholder not ciphertext`() {
        // Похожий на v2 мусор: валидные base64-части, но битый шифротекст
        val garbage = "v2:QUFBQUFBQUFB:QkJCQkJCQkJC"
        val csv = DoctorReportExporter.buildDoctorCsvReport(
            diaryEntries = listOf(diary(garbage)),
            vitalsReadings = emptyList()
        )
        assertTrue(csv.contains("[не удалось расшифровать]"))

        val html = DoctorReportExporter.buildDoctorClinicalHtmlReport(
            patientNameOrAlias = "Тест",
            soberDays = 3,
            soberHours = 72,
            diaryEntries = listOf(diary(garbage)),
            vitalsReadings = emptyList(),
            selectedSupplements = emptySet()
        )
        assertTrue(html.contains("[не удалось расшифровать]"))
        assertFalse("Шифротекст не должен попадать в отчёт", html.contains(garbage))
    }

    @Test
    fun `safety plan html contains all six blocks`() {
        val html = DoctorReportExporter.buildSafetyPlanHtml(
            patientNameOrAlias = "Тест",
            blocksInOrder = listOf(
                "Мои признаки надвигающегося срыва" to "тревога, звонок бывшему",
                "Что я делаю сам, чтобы справиться с тягой" to "дыхание",
                "Люди и места, которые отвлекают меня" to "бассейн",
                "Кому я могу позвонить за поддержкой" to "сестра",
                "Контакты специалистов и служб помощи" to "112",
                "Где мне безопасно находиться" to "дом"
            )
        )
        assertEquals(6, html.split("<h2>").size - 1)
        assertTrue(html.contains("План безопасности"))
    }
}
