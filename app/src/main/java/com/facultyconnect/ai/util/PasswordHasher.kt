package com.facultyconnect.ai.util

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Provides PBKDF2-HMAC-SHA256 password hashing (120,000 iterations) with constant-time
 * verification, plus backward verification support for legacy salted SHA-256 hashes.
 */
object PasswordHasher {
    private const val SALT_BYTES = 16
    private const val PBKDF2_PREFIX = "pbkdf2"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val PBKDF2_KEY_BITS = 256
    private const val SEPARATOR = ":"
    private val secureRandom = SecureRandom()

    fun hashPassword(rawPassword: String): String {
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val saltHex = salt.toHexString()
        val digestHex = pbkdf2Bytes(rawPassword, salt, PBKDF2_ITERATIONS).toHexString()
        return "$PBKDF2_PREFIX$SEPARATOR$PBKDF2_ITERATIONS$SEPARATOR$saltHex$SEPARATOR$digestHex"
    }

    fun verifyPassword(rawPassword: String, storedHash: String): Boolean {
        val parts = storedHash.split(SEPARATOR)
        return when {
            parts.size == 4 && parts[0] == PBKDF2_PREFIX -> {
                val iterations = parts[1].toIntOrNull()?.takeIf { it in 10_000..1_000_000 } ?: return false
                val saltBytes = hexToBytes(parts[2]) ?: return false
                val expectedBytes = hexToBytes(parts[3]) ?: return false
                val actualBytes = pbkdf2Bytes(rawPassword, saltBytes, iterations)
                MessageDigest.isEqual(actualBytes, expectedBytes)
            }
            parts.size == 2 -> {
                val (saltHex, expectedHex) = parts
                val actualBytes = sha256Bytes("$saltHex$SEPARATOR$rawPassword")
                val expectedBytes = hexToBytes(expectedHex) ?: return false
                MessageDigest.isEqual(actualBytes, expectedBytes)
            }
            else -> false
        }
    }

    private fun pbkdf2Bytes(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, PBKDF2_KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun sha256Bytes(input: String): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    }

    private fun ByteArray.toHexString(): String =
        joinToString(separator = "") { byte -> "%02x".format(byte) }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        return runCatching {
            ByteArray(hex.length / 2) { index ->
                hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }
}
