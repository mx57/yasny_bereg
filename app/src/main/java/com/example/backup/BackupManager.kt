package com.example.backup

import com.example.data.local.CommunityPostEntity
import com.example.data.local.EmotionalState
import com.example.data.local.MotivationalBookmarkEntity
import com.example.data.local.PhysiologicalReadingEntity
import com.example.data.local.TherapyToneMode
import com.example.data.local.WellnessDiaryEntity
import com.example.ui.UserProfileState
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import com.example.security.VaultBase64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Результат создания или восстановления резервной копии.
 *
 * [Success.content] заполнен только после [BackupManager.createBackupContent]:
 * это и есть строка для записи в файл (префикс «yb1:», IV и шифротекст).
 * При восстановлении содержимое файла уже есть у вызывающего кода, там важен
 * только [Success.payload] с распакованными данными.
 */
sealed interface BackupResult {
    data class Success(
        val payload: BackupPayload,
        val content: String? = null
    ) : BackupResult

    /** Понятное пользователю сообщение на русском языке. */
    data class Error(val message: String) : BackupResult
}

/** Полный снимок пользовательских данных для переноса между устройствами. */
data class BackupPayload(
    val formatVersion: Int,
    val createdAtMillis: Long,
    val profile: UserProfileState,
    val diaryEntries: List<WellnessDiaryEntity>,
    val vitalsReadings: List<PhysiologicalReadingEntity>,
    val bookmarks: List<MotivationalBookmarkEntity>,
    val communityPosts: List<CommunityPostEntity>
)

/**
 * Создание и восстановление переносимой резервной копии «Ясного Берега».
 *
 * Криптография:
 *  - ключ AES-256 выводится из парольной фразы пользователя через
 *    PBKDF2WithHmacSHA1 (120 000 итераций, алгоритм доступен начиная с API 24);
 *  - соль фиксированная: SHA-256 от строки "yasny_bereg_backup_salt_v1" плюс
 *    байт версии формата. Фиксированная соль допустима, потому что стойкость
 *    копии определяется качеством парольной фразы, за которое отвечает сам
 *    пользователь; зато такая соль воспроизводима на любом устройстве;
 *  - шифрование AES/GCM/NoPadding со случайным 12-байтовым IV и тегом 128 бит;
 *  - итоговая строка: "yb1:" + base64(IV) + ":" + base64(шифротекст);
 *    base64 — собственный VaultBase64 (а не android/java.util.Base64), чтобы логика
 *    работала и в обычных JVM-тестах без Android.
 *
 * Ключ выводится из пароля, а НЕ из AndroidKeyStore (как в CryptoVault):
 * ключ AndroidKeyStore привязан к устройству и не переносится, а резервная
 * копия обязана открываться на любом другом телефоне по паролю.
 */
object BackupManager {

    const val FORMAT_VERSION = 1

    private const val FORMAT_PREFIX = "yb1:"
    private const val PART_SEPARATOR = ":"

    private const val SALT_SEED = "yasny_bereg_backup_salt_v1"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val IV_LENGTH_BYTES = 12
    private const val MIN_PASSPHRASE_LENGTH = 8

    private const val MESSAGE_WEAK_PASSPHRASE =
        "Пароль должен быть не короче 8 символов — от него зависит защита копии."
    private const val MESSAGE_DECRYPT_FAILED =
        "Не удалось расшифровать резервную копию. Проверьте пароль и выберите файл, созданный этим приложением."
    private const val MESSAGE_CORRUPTED =
        "Файл повреждён или не является резервной копией Ясного Берега."
    private const val MESSAGE_NEWER_VERSION =
        "Резервная копия создана более новой версией приложения. Обновите приложение и попробуйте снова."
    private const val MESSAGE_CREATE_FAILED =
        "Не удалось создать резервную копию. Попробуйте ещё раз."

    // Ключи верхнего уровня JSON-документа.
    private const val KEY_FORMAT_VERSION = "formatVersion"
    private const val KEY_CREATED_AT_MILLIS = "createdAtMillis"
    private const val KEY_PROFILE = "profile"
    private const val KEY_DIARY_ENTRIES = "diaryEntries"
    private const val KEY_VITALS_READINGS = "vitalsReadings"
    private const val KEY_BOOKMARKS = "bookmarks"
    private const val KEY_COMMUNITY_POSTS = "communityPosts"

    /**
     * Создаёт содержимое файла резервной копии для заданной парольной фразы.
     *
     * Слабый пароль (короче 8 символов) отклоняется сразу, до шифрования:
     * стойкость всей копии держится только на пароле пользователя.
     * Пустые списки записей допустимы — копия одного профиля тоже имеет смысл.
     */
    fun createBackupContent(
        passphrase: String,
        payload: BackupPayload
    ): BackupResult {
        if (passphrase.length < MIN_PASSPHRASE_LENGTH) {
            return BackupResult.Error(MESSAGE_WEAK_PASSPHRASE)
        }
        return try {
            val json = toJson(payload)
            val encrypted = encryptToBackupFormat(json.toString(), passphrase.toCharArray())
            BackupResult.Success(payload = payload, content = encrypted)
        } catch (_: Exception) {
            // Провайдер AES/GCM в JVM падает крайне редко, но пользователь
            // должен увидеть понятное сообщение, а не крах приложения.
            BackupResult.Error(MESSAGE_CREATE_FAILED)
        }
    }

    /**
     * Восстанавливает данные из содержимого файла резервной копии.
     *
     * Ошибки расшифровки (неверный пароль, чужой или битый файл) и ошибки
     * разбора JSON возвращаются как [BackupResult.Error] с понятным русским
     * сообщением; исключения наружу не выходят.
     */
    fun restoreBackupContent(
        content: String,
        passphrase: String
    ): BackupResult {
        if (!content.startsWith(FORMAT_PREFIX)) {
            return BackupResult.Error(MESSAGE_CORRUPTED)
        }
        val plainJson = try {
            decryptFromBackupFormat(content, passphrase.toCharArray())
        } catch (_: Exception) {
            // Неверный пароль, испорченный base64 или тег GCM — всё здесь.
            return BackupResult.Error(MESSAGE_DECRYPT_FAILED)
        }
        val json = try {
            JSONObject(plainJson)
        } catch (_: JSONException) {
            return BackupResult.Error(MESSAGE_CORRUPTED)
        } catch (_: Exception) {
            return BackupResult.Error(MESSAGE_CORRUPTED)
        }
        val version = json.optInt(KEY_FORMAT_VERSION, -1)
        if (version < 1) {
            return BackupResult.Error(MESSAGE_CORRUPTED)
        }
        if (version > FORMAT_VERSION) {
            return BackupResult.Error(MESSAGE_NEWER_VERSION)
        }
        return try {
            BackupResult.Success(payload = parsePayload(json))
        } catch (_: Exception) {
            // Защитная сетка: разбор полей сам по себе устойчив (opt*-методы),
            // но если что-то всё же упало — считаем файл повреждённым.
            BackupResult.Error(MESSAGE_CORRUPTED)
        }
    }

    // ------------------------------------------------------------------
    // Шифрование
    // ------------------------------------------------------------------

    /**
     * Соль для PBKDF2: SHA-256 от константной строки и байта версии формата.
     * Соль намеренно фиксированная: она обязана совпадать на любом устройстве.
     */
    private fun backupSalt(): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(SALT_SEED.toByteArray(StandardCharsets.UTF_8))
        digest.update(FORMAT_VERSION.toByte())
        return digest.digest()
    }

    private fun deriveAesKey(passphrase: CharArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, backupSalt(), PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            val keyBytes = factory.generateSecret(spec).encoded
            return SecretKeySpec(keyBytes, "AES")
        } finally {
            // Чистим копию пароля внутри PBEKeySpec сразу после вывода ключа.
            spec.clearPassword()
        }
    }

    private fun encryptToBackupFormat(plainText: String, passphrase: CharArray): String {
        return try {
            val key = deriveAesKey(passphrase)
            // IV генерируется заново для каждой копии: одинаковые данные при
            // повторном шифровании дают разный шифротекст.
            val iv = ByteArray(IV_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            FORMAT_PREFIX +
                VaultBase64.encode(iv) +
                PART_SEPARATOR +
                VaultBase64.encode(cipherBytes)
        } finally {
            // Не оставляем копию пароля в памяти дольше необходимого.
            passphrase.fill(' ')
        }
    }

    /**
     * Расшифровывает строку формата «yb1:iv:данные». Любая проблема (не-base64,
     * неверная длина IV, неверный пароль, битый тег GCM) выбрасывает исключение —
     * вызывающий код превращает его в понятный пользователю Error.
     */
    private fun decryptFromBackupFormat(content: String, passphrase: CharArray): String {
        return try {
            val body = content.substring(FORMAT_PREFIX.length)
            val separatorIndex = body.indexOf(PART_SEPARATOR)
            if (separatorIndex <= 0 || separatorIndex == body.length - 1) {
                throw IllegalArgumentException("Malformed backup container")
            }
            val iv = VaultBase64.decode(body.substring(0, separatorIndex))
            val cipherBytes = VaultBase64.decode(body.substring(separatorIndex + 1))
            if (iv.size != IV_LENGTH_BYTES) {
                throw IllegalArgumentException("Unexpected IV length")
            }
            val key = deriveAesKey(passphrase)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        } finally {
            // Не оставляем копию пароля в памяти дольше необходимого.
            passphrase.fill(' ')
        }
    }

    // ------------------------------------------------------------------
    // Сборка JSON
    // ------------------------------------------------------------------

    internal fun toJson(payload: BackupPayload): JSONObject = JSONObject().apply {
        put(KEY_FORMAT_VERSION, payload.formatVersion)
        put(KEY_CREATED_AT_MILLIS, payload.createdAtMillis)
        put(KEY_PROFILE, toJson(payload.profile))
        put(KEY_DIARY_ENTRIES, JSONArray(payload.diaryEntries.map { toJson(it) }))
        put(KEY_VITALS_READINGS, JSONArray(payload.vitalsReadings.map { toJson(it) }))
        put(KEY_BOOKMARKS, JSONArray(payload.bookmarks.map { toJson(it) }))
        put(KEY_COMMUNITY_POSTS, JSONArray(payload.communityPosts.map { toJson(it) }))
    }

    internal fun toJson(profile: UserProfileState): JSONObject = JSONObject().apply {
        put("userName", profile.userName)
        put("sobrietyStartMillis", profile.sobrietyStartMillis)
        put("dailySpendRub", profile.dailySpendRub)
        put("dailyPureEthanolMl", profile.dailyPureEthanolMl)
        put("currentEmotion", profile.currentEmotion.name)
        put("toneMode", profile.toneMode.name)
        put("elderlyLargeFont", profile.elderlyLargeFont)
        put("notificationHour", profile.notificationHour)
        put("notificationMinute", profile.notificationMinute)
        put("notificationTimes", JSONArray(profile.notificationTimes))
        put("dailyNotificationsEnabled", profile.dailyNotificationsEnabled)
        put("checkedSupplementIds", JSONArray(profile.checkedSupplementIds))
        put("completedMeditationsCount", profile.completedMeditationsCount)
        put("studiedMaterialIds", JSONArray(profile.studiedMaterialIds))
        put("userCommunityActionsCount", profile.userCommunityActionsCount)
    }

    internal fun toJson(entry: WellnessDiaryEntity): JSONObject = JSONObject().apply {
        put("id", entry.id)
        put("timestampMillis", entry.timestampMillis)
        put("emotionalStateName", entry.emotionalStateName)
        put("cravingLevel", entry.cravingLevel)
        put("sleepHours", entry.sleepHours.toDouble())
        put("encryptedSymptoms", entry.encryptedSymptoms)
        put("encryptedComment", entry.encryptedComment)
        // null храним как JSON null, чтобы отличать «фото нет» от пустой строки.
        if (entry.photoUriString == null) put("photoUriString", JSONObject.NULL)
        else put("photoUriString", entry.photoUriString)
        put("tookSupplements", entry.tookSupplements)
    }

    internal fun toJson(reading: PhysiologicalReadingEntity): JSONObject = JSONObject().apply {
        put("id", reading.id)
        put("timestampMillis", reading.timestampMillis)
        put("heartRateBpm", reading.heartRateBpm)
        put("systolicBp", reading.systolicBp)
        put("diastolicBp", reading.diastolicBp)
        put("stressIndex", reading.stressIndex)
        put("hrvRmssdMs", reading.hrvRmssdMs)
        put("sourceDevice", reading.sourceDevice)
        put("isCriticalAlert", reading.isCriticalAlert)
        put("encryptedNote", reading.encryptedNote)
    }

    internal fun toJson(bookmark: MotivationalBookmarkEntity): JSONObject = JSONObject().apply {
        put("itemId", bookmark.itemId)
        put("bookmarkedAtMillis", bookmark.bookmarkedAtMillis)
    }

    internal fun toJson(post: CommunityPostEntity): JSONObject = JSONObject().apply {
        put("id", post.id)
        put("authorName", post.authorName)
        put("authorAge", post.authorAge)
        put("soberDays", post.soberDays)
        put("categoryTag", post.categoryTag)
        put("messageText", post.messageText)
        put("supportCount", post.supportCount)
        put("isSupportedByMe", post.isSupportedByMe)
        put("timestampMillis", post.timestampMillis)
    }

    // ------------------------------------------------------------------
    // Разбор JSON (защитный: отсутствующее поле -> значение по умолчанию)
    // ------------------------------------------------------------------

    private fun parsePayload(json: JSONObject): BackupPayload = BackupPayload(
        formatVersion = json.optInt(KEY_FORMAT_VERSION, FORMAT_VERSION),
        createdAtMillis = json.optLong(KEY_CREATED_AT_MILLIS, 0L),
        profile = json.optJSONObject(KEY_PROFILE)?.let { fromJsonProfile(it) } ?: UserProfileState(),
        diaryEntries = parseArray(json.optJSONArray(KEY_DIARY_ENTRIES)) { fromJsonDiaryEntry(it) },
        vitalsReadings = parseArray(json.optJSONArray(KEY_VITALS_READINGS)) { fromJsonVitalsReading(it) },
        bookmarks = parseArray(json.optJSONArray(KEY_BOOKMARKS)) { fromJsonBookmark(it) },
        communityPosts = parseArray(json.optJSONArray(KEY_COMMUNITY_POSTS)) { fromJsonCommunityPost(it) }
    )

    /** Пропускает элементы, не являющиеся JSON-объектом, вместо падения. */
    private fun <T> parseArray(array: JSONArray?, mapper: (JSONObject) -> T): List<T> {
        if (array == null) return emptyList()
        val result = ArrayList<T>(array.length())
        for (i in 0 until array.length()) {
            val element = array.optJSONObject(i) ?: continue
            result.add(mapper(element))
        }
        return result
    }

    internal fun fromJsonProfile(json: JSONObject): UserProfileState = UserProfileState(
        userName = json.optString("userName", "Вы"),
        sobrietyStartMillis = json.optLong("sobrietyStartMillis", System.currentTimeMillis()),
        dailySpendRub = json.optInt("dailySpendRub", 0),
        dailyPureEthanolMl = json.optInt("dailyPureEthanolMl", 0),
        // Неизвестное имя состояния не должно ломать восстановление.
        currentEmotion = enumFromName(json.optString("currentEmotion"), EmotionalState.CALM),
        toneMode = enumFromName(json.optString("toneMode"), TherapyToneMode.ADAPTIVE),
        elderlyLargeFont = json.optBoolean("elderlyLargeFont", true),
        notificationHour = json.optInt("notificationHour", 9),
        notificationMinute = json.optInt("notificationMinute", 0),
        notificationTimes = stringSet(
            json.optJSONArray("notificationTimes"),
            setOf("08:00", "12:30", "20:00")
        ),
        dailyNotificationsEnabled = json.optBoolean("dailyNotificationsEnabled", false),
        checkedSupplementIds = stringSet(json.optJSONArray("checkedSupplementIds"), emptySet()),
        completedMeditationsCount = json.optInt("completedMeditationsCount", 0),
        studiedMaterialIds = stringSet(json.optJSONArray("studiedMaterialIds"), emptySet()),
        userCommunityActionsCount = json.optInt("userCommunityActionsCount", 0)
    )

    internal fun fromJsonDiaryEntry(json: JSONObject): WellnessDiaryEntity = WellnessDiaryEntity(
        id = json.optLong("id", 0L),
        timestampMillis = json.optLong("timestampMillis", 0L),
        emotionalStateName = json.optString("emotionalStateName", EmotionalState.CALM.name),
        cravingLevel = json.optInt("cravingLevel", 2),
        sleepHours = json.optDouble("sleepHours", 7.5).toFloat(),
        encryptedSymptoms = json.optString("encryptedSymptoms", ""),
        encryptedComment = json.optString("encryptedComment", ""),
        photoUriString = if (json.isNull("photoUriString")) null else json.optString("photoUriString"),
        tookSupplements = json.optBoolean("tookSupplements", false)
    )

    internal fun fromJsonVitalsReading(json: JSONObject): PhysiologicalReadingEntity =
        PhysiologicalReadingEntity(
            id = json.optLong("id", 0L),
            timestampMillis = json.optLong("timestampMillis", 0L),
            heartRateBpm = json.optInt("heartRateBpm", 0),
            systolicBp = json.optInt("systolicBp", 0),
            diastolicBp = json.optInt("diastolicBp", 0),
            stressIndex = json.optInt("stressIndex", 0),
            hrvRmssdMs = json.optInt("hrvRmssdMs", 0),
            sourceDevice = json.optString("sourceDevice", ""),
            isCriticalAlert = json.optBoolean("isCriticalAlert", false),
            encryptedNote = json.optString("encryptedNote", "")
        )

    internal fun fromJsonBookmark(json: JSONObject): MotivationalBookmarkEntity =
        MotivationalBookmarkEntity(
            itemId = json.optString("itemId", ""),
            bookmarkedAtMillis = json.optLong("bookmarkedAtMillis", 0L)
        )

    internal fun fromJsonCommunityPost(json: JSONObject): CommunityPostEntity =
        CommunityPostEntity(
            id = json.optLong("id", 0L),
            authorName = json.optString("authorName", ""),
            authorAge = json.optInt("authorAge", 0),
            soberDays = json.optInt("soberDays", 0),
            categoryTag = json.optString("categoryTag", ""),
            messageText = json.optString("messageText", ""),
            supportCount = json.optInt("supportCount", 0),
            isSupportedByMe = json.optBoolean("isSupportedByMe", false),
            timestampMillis = json.optLong("timestampMillis", 0L)
        )

    private fun stringSet(array: JSONArray?, fallback: Set<String>): Set<String> {
        if (array == null) return fallback
        val result = LinkedHashSet<String>(array.length())
        for (i in 0 until array.length()) {
            val value = array.optString(i, "")
            if (value.isNotEmpty()) result.add(value)
        }
        return result
    }

    /** valueOf по имени enum с мягким откатом на значение по умолчанию. */
    private inline fun <reified T : Enum<T>> enumFromName(name: String, fallback: T): T =
        try {
            enumValueOf<T>(name)
        } catch (_: IllegalArgumentException) {
            fallback
        }
}
