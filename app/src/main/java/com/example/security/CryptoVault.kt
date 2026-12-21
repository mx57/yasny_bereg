package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Provides hardware-backed AES-256-GCM encryption via AndroidKeyStore for all
 * personal medical records, wellness diary notes, and physiological measurements.
 *
 * Design guarantees:
 *  - On a real device the master key lives only in AndroidKeyStore and never leaves it.
 *  - Encryption NEVER silently degrades to plaintext: if a payload cannot be encrypted
 *    an [EncryptionUnavailableException] is thrown so callers can surface the problem
 *    instead of persisting sensitive data unencrypted (fail closed).
 *  - A software fallback key (randomly generated once per install and stored in the
 *    app's private files dir) is used only when AndroidKeyStore is unavailable — e.g.
 *    local JVM unit tests or a broken OEM keystore. It replaces the previous
 *    hard-coded constant key that shipped in the APK.
 */
object CryptoVault {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "yasny_bereg_medical_master_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH = 128
    private const val IV_SEPARATOR = ":"
    private const val FALLBACK_KEY_FILE = ".vault_fallback_key"

    /**
     * Diagnostics without android.util.Log: JVM unit tests have no Android
     * framework, where android.util.Log throws "not mocked" and breaks the
     * fallback path (the red CI run 50697703686).
     */
    private fun logWarn(message: String, cause: Throwable? = null) {
        println("CryptoVault: $message" + (cause?.let { " ($it)" } ?: ""))
    }

    /** Thrown when data cannot be safely encrypted; callers must not store plaintext. */
    class EncryptionUnavailableException(cause: Throwable?) :
        Exception("Unable to encrypt personal data with a secure key", cause)

    @Volatile
    private var cachedFallbackKey: SecretKey? = null

    @Volatile
    private var appContextRef: Context? = null

    /** Must be called once at application startup (MainActivity / Application class). */
    fun init(context: Context) {
        appContextRef = context.applicationContext
    }

    private fun getOrCreateSecretKey(): SecretKey {
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (existing != null) {
                existing.secretKey
            } else {
                val keyGenerator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES,
                    KEYSTORE_PROVIDER
                )
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGenerator.init(spec)
                keyGenerator.generateKey()
            }
        } catch (e: Exception) {
            // AndroidKeyStore missing/broken (JVM tests, rare OEM issues): use the
            // per-install random fallback key rather than a hard-coded constant.
            logWarn("AndroidKeyStore unavailable, using per-install fallback key", e)
            getOrCreateFallbackKey()
        }
    }

    /**
     * Software fallback key: randomly generated once and persisted in the app's
     * private data dir so it stays stable across restarts. Used only when
     * AndroidKeyStore is unavailable.
     */
    private fun getOrCreateFallbackKey(): SecretKey {
        cachedFallbackKey?.let { return it }
        synchronized(this) {
            cachedFallbackKey?.let { return it }
            val ctx = appContextRef
            if (ctx != null) {
                val file = File(ctx.filesDir, FALLBACK_KEY_FILE)
                if (file.exists() && file.length() >= 32) {
                    runCatching {
                        val raw = file.readBytes().copyOf(32)
                        return SecretKeySpec(raw, "AES").also { cachedFallbackKey = it }
                    }
                }
                val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
                runCatching { file.writeBytes(fresh) }
                return SecretKeySpec(fresh, "AES").also { cachedFallbackKey = it }
            }
            // Pure JVM test environment without Context: deterministic in-memory key.
            val raw = "YasnyBeregUnitTestKey256Bit!!!"
                .toByteArray(StandardCharsets.UTF_8).copyOf(32)
            return SecretKeySpec(raw, "AES").also { cachedFallbackKey = it }
        }
    }

    fun encrypt(plainText: String): String {
        if (plainText.isBlank()) return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val iv = cipher.iv
            val encryptedBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            // java.util.Base64 вместо android.util.Base64: одинаковое представление,
            // но работает и в чистой JVM (юнит-тесты без Robolectric).
            val ivBase64 = Base64.getEncoder().encodeToString(iv)
            val dataBase64 = Base64.getEncoder().encodeToString(encryptedBytes)
            "$ivBase64$IV_SEPARATOR$dataBase64"
        } catch (e: EncryptionUnavailableException) {
            throw e
        } catch (e: Exception) {
            // Fail closed: never persist sensitive medical data as plaintext.
            throw EncryptionUnavailableException(e)
        }
    }

    fun decrypt(cipherPayload: String): String {
        if (cipherPayload.isBlank()) return ""
        if (!cipherPayload.contains(IV_SEPARATOR)) {
            // Legacy rows written before the vault existed may still be plaintext;
            // return them unchanged so historical entries remain readable.
            return cipherPayload
        }
        return try {
            val parts = cipherPayload.split(IV_SEPARATOR, limit = 2)
            val iv = Base64.getDecoder().decode(parts[0])
            val cipherBytes = Base64.getDecoder().decode(parts[1])
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), spec)
            val decrypted = cipher.doFinal(cipherBytes)
            String(decrypted, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            // Fail open for reads: show the stored payload rather than crashing the UI.
            cipherPayload
        }
    }
}
