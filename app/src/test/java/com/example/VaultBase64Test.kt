package com.example

import com.example.security.VaultBase64
import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.SecureRandom

class VaultBase64Test {

    private val rfc4648Vectors = mapOf(
        "" to "",
        "f" to "Zg==",
        "fo" to "Zm8=",
        "foo" to "Zm9v",
        "foob" to "Zm9vYg==",
        "fooba" to "Zm9vYmE=",
        "foobar" to "Zm9vYmFy"
    )

    @Test
    fun `matches rfc 4648 test vectors`() {
        rfc4648Vectors.forEach { (plain, encoded) ->
            assertEquals(encoded, VaultBase64.encode(plain.toByteArray(Charsets.UTF_8)))
        }
    }

    @Test
    fun `roundtrips random byte arrays of every length class`() {
        val random = SecureRandom()
        repeat(200) {
            val bytes = ByteArray(random.nextInt(64) + 1).also { random.nextBytes(it) }
            val encoded = VaultBase64.encode(bytes)
            assertEquals(bytes.toList(), VaultBase64.decode(encoded).toList())
        }
    }

    @Test
    fun `decodes base64 produced by java util base64 encoder`() {
        // Обратная совместимость: прежние записи кодировались android/java Base64 —
        // стандартное представление обязано читаться.
        val bytes = ByteArray(37) { (it * 7 + 3).toByte() }
        val javaEncoded = java.util.Base64.getEncoder().encodeToString(bytes)
        assertEquals(bytes.toList(), VaultBase64.decode(javaEncoded).toList())
    }
}
