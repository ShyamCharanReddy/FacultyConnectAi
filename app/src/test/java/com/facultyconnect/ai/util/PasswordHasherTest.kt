package com.facultyconnect.ai.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

class PasswordHasherTest {

    @Test
    fun `hashPassword uses PBKDF2-HMAC-SHA256 with 120k iterations and verifies correctly`() {
        val hash = PasswordHasher.hashPassword("Faculty@123")
        assertTrue(hash.startsWith("pbkdf2:120000:"))
        assertTrue(PasswordHasher.verifyPassword("Faculty@123", hash))
        assertFalse(PasswordHasher.verifyPassword("WrongPass", hash))
    }

    @Test
    fun `verifyPassword supports legacy 2-part salted SHA-256 hashes for seamless migration`() {
        val salt = "0123456789abcdef0123456789abcdef"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$salt:Student@123".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val legacyHash = "$salt:$digest"

        assertTrue(PasswordHasher.verifyPassword("Student@123", legacyHash))
        assertFalse(PasswordHasher.verifyPassword("Incorrect", legacyHash))
    }
}
