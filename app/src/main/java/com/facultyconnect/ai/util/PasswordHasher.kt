package com.facultyconnect.ai.util

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Provides salted SHA-256 password hashing and constant-time verification
 * using java.security.MessageDigest.
 */
object PasswordHasher {
    private const val SALT_BYTES = 16
    private const val SEPARATOR = ":"
    private val secureRandom = SecureRandom()

    fun hashPassword(rawPassword: String): String {
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val saltHex = salt.toHexString()
        val digestHex = sha256Hex("$saltHex$SEPARATOR$rawPassword")
        return "$saltHex$SEPARATOR$digestHex"
    }

    fun verifyPassword(rawPassword: String, storedHash: String): Boolean {
        val parts = storedHash.split(SEPARATOR, limit = 2)
        if (parts.size != 2) return false
        val (saltHex, expectedHex) = parts
        val actualBytes = sha256Bytes("$saltHex$SEPARATOR$rawPassword")
        val expectedBytes = hexToBytes(expectedHex) ?: return false
        return MessageDigest.isEqual(actualBytes, expectedBytes)
    }

    private fun sha256Hex(input: String): String = sha256Bytes(input).toHexString()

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
