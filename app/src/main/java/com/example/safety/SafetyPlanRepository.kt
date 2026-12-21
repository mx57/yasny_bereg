package com.example.safety

import android.content.Context
import com.example.security.CryptoVault

/**
 * Личный план безопасности: шесть текстовых блоков, заполняемых пользователем
 * по шагам (признаки срыва, самопомощь, отвлечение, поддержка, специалисты,
 * безопасные места). Ключи блоков фиксированы константами компаньона —
 * ровно эти шесть ключей используются хранилищем, экраном и печатью.
 */
data class SafetyPlanData(val blocks: Map<String, String>) {

    companion object {
        const val KEY_WARNING_SIGNS = "warning_signs"
        const val KEY_INTERNAL_COPING = "internal_coping"
        const val KEY_DISTRACTION = "distraction"
        const val KEY_PEOPLE_TO_CALL = "people_to_call"
        const val KEY_PROFESSIONALS = "professionals"
        const val KEY_SAFE_PLACES = "safe_places"

        /** Фиксированный порядок шагов — один и тот же в хранилище, на экране и в PDF. */
        val ORDERED_KEYS: List<String> = listOf(
            KEY_WARNING_SIGNS,
            KEY_INTERNAL_COPING,
            KEY_DISTRACTION,
            KEY_PEOPLE_TO_CALL,
            KEY_PROFESSIONALS,
            KEY_SAFE_PLACES
        )

        /** Русские заголовки блоков — единый источник текста для UI и печати. */
        val BLOCK_TITLES: Map<String, String> = linkedMapOf(
            KEY_WARNING_SIGNS to "Мои признаки надвигающегося срыва",
            KEY_INTERNAL_COPING to "Что я делаю сам, чтобы справиться с тягой",
            KEY_DISTRACTION to "Люди и места, которые отвлекают меня",
            KEY_PEOPLE_TO_CALL to "Кому я могу позвонить за поддержкой",
            KEY_PROFESSIONALS to "Контакты специалистов и служб помощи",
            KEY_SAFE_PLACES to "Где мне безопасно находиться"
        )
    }
}

/**
 * Offline, privacy-focused storage for the personal safety plan.
 *
 * Design guarantees (mirrors [CryptoVault]):
 *  - Each of the six blocks is stored ENCRYPTED (AES-256-GCM via Android
 *    Keystore) in a private SharedPreferences file; a blank block is stored
 *    as an empty string, never as plaintext.
 *  - Saving is fail-closed: if any block cannot be encrypted, NOTHING is
 *    persisted (no partial saves) and the caller receives `false`, so
 *    sensitive text is never written unencrypted.
 *  - Reading never leaks ciphertext to the UI: an undecryptable value is
 *    surfaced as a readable placeholder instead of raw base64.
 */
class SafetyPlanRepository(private val context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Читает все шесть блоков; отсутствующие блоки возвращаются пустыми строками. */
    fun load(): SafetyPlanData {
        val blocks = LinkedHashMap<String, String>()
        for (key in SafetyPlanData.ORDERED_KEYS) {
            val stored = prefs.getString(prefsKey(key), null).orEmpty()
            // Типизированный результат: шифротекст никогда не попадает на экран.
            blocks[key] = when (val result = CryptoVault.decryptTyped(stored)) {
                is CryptoVault.VaultReadResult.Decrypted -> result.plainText
                is CryptoVault.VaultReadResult.LegacyPlaintext -> result.text
                CryptoVault.VaultReadResult.NotDecryptable -> DECRYPT_FAILURE_TEXT
            }
        }
        return SafetyPlanData(blocks)
    }

    /**
     * Шифрует и сохраняет все шесть блоков. Возвращает true только если
     * план записан целиком; при сбое шифрования любого блока ничего не
     * записывается (fail closed) и возвращается false.
     */
    fun save(data: SafetyPlanData): Boolean {
        // Сначала шифруем все блоки в память: сбой хотя бы одного означает,
        // что в хранилище не должно оказаться ни одной записи (никаких
        // частичных сохранений и никакого открытого текста).
        val encryptedBlocks = LinkedHashMap<String, String>()
        for (key in SafetyPlanData.ORDERED_KEYS) {
            val text = data.blocks[key].orEmpty()
            val encrypted = runCatching { CryptoVault.encrypt(text) }.getOrElse { cause ->
                logWarn("Unable to encrypt safety plan block, nothing saved: $key", cause)
                return false
            }
            // Пустой блок записывается пустой строкой: CryptoVault.encrypt
            // для пустого текста сам возвращает "" без шифрования.
            encryptedBlocks[key] = encrypted
        }
        prefs.edit().apply {
            for ((key, value) in encryptedBlocks) {
                putString(prefsKey(key), value)
            }
        }.apply()
        return true
    }

    /** true, если все шесть блоков пусты (план ещё не заполнен). */
    fun isBlankPlan(data: SafetyPlanData): Boolean =
        SafetyPlanData.ORDERED_KEYS.all { key -> data.blocks[key].isNullOrBlank() }

    private fun prefsKey(key: String): String = PREFS_KEY_PREFIX + key

    /**
     * Diagnostics without android.util.Log (same reason as CryptoVault:
     * JVM unit tests have no Android framework and android.util.Log throws).
     */
    private fun logWarn(message: String, cause: Throwable? = null) {
        println("SafetyPlanRepository: $message" + (cause?.let { " ($it)" } ?: ""))
    }

    companion object {
        private const val PREFS_NAME = "yasny_bereg_safety_plan"
        private const val PREFS_KEY_PREFIX = "block_"
        private const val DECRYPT_FAILURE_TEXT = "[не удалось расшифровать]"
    }
}
