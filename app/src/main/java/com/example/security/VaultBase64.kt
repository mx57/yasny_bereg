package com.example.security

/**
 * Минимальный Base64 (RFC 4648, стандартный алфавит, без переносов строк).
 *
 * Причина существования: android.util.Base64 падает в чистой JVM («not mocked»),
 * а java.util.Base64 появился только в API 26 при minSdk 24. Своя реализация
 * работает одинаково в юнит-тестах и на всех версиях Android и даёт то же
 * представление, что Base64.NO_WRAP / java.util.Base64.getEncoder().
 */
internal object VaultBase64 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size * 4 / 3) + 4)
        var i = 0
        while (i + 2 < bytes.size) {
            val n = ((bytes[i].toInt() and 0xFF) shl 16) or
                ((bytes[i + 1].toInt() and 0xFF) shl 8) or
                (bytes[i + 2].toInt() and 0xFF)
            out.append(ALPHABET[(n shr 18) and 0x3F])
            out.append(ALPHABET[(n shr 12) and 0x3F])
            out.append(ALPHABET[(n shr 6) and 0x3F])
            out.append(ALPHABET[n and 0x3F])
            i += 3
        }
        val remaining = bytes.size - i
        if (remaining == 1) {
            val n = (bytes[i].toInt() and 0xFF) shl 16
            out.append(ALPHABET[(n shr 18) and 0x3F])
            out.append(ALPHABET[(n shr 12) and 0x3F])
            out.append("==")
        } else if (remaining == 2) {
            val n = ((bytes[i].toInt() and 0xFF) shl 16) or ((bytes[i + 1].toInt() and 0xFF) shl 8)
            out.append(ALPHABET[(n shr 18) and 0x3F])
            out.append(ALPHABET[(n shr 12) and 0x3F])
            out.append(ALPHABET[(n shr 6) and 0x3F])
            out.append('=')
        }
        return out.toString()
    }

    fun decode(text: String): ByteArray {
        val clean = text.filterNot { it == '\n' || it == '\r' || it == ' ' }
        require(clean.length % 4 == 0) { "Invalid Base64 length" }
        require(clean.all { it in ALPHABET || it == '=' }) { "Invalid Base64 character" }
        val padding = clean.count { it == '=' }
        val outLength = clean.length / 4 * 3 - padding
        val out = ByteArray(outLength)
        var pos = 0
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            if (ch == '=') break
            buffer = (buffer shl 6) or ALPHABET.indexOf(ch)
            bits += 6
            if (bits >= 8) {
                bits -= 8
                if (pos < outLength) {
                    out[pos++] = ((buffer shr bits) and 0xFF).toByte()
                }
            }
        }
        return out
    }
}
