package org.twonote.twonote

import org.twonote.auth.generateCodeChallenge
import org.twonote.auth.generateCodeVerifier
import org.twonote.auth.generateRandomString
import org.twonote.auth.urlEncode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PkceUtilsTest {

    @Test
    fun `generateRandomString should produce a non-blank result`() {
        val result = generateRandomString(32)
        assertNotNull(result)
        assertTrue(result.isNotBlank())
    }

    @Test
    fun `generateRandomString should only contain url-safe characters`() {
        val result = generateRandomString(16)
        assertTrue(result.matches(Regex("[A-Za-z0-9_-]+")))
    }

    @Test
    fun `generateRandomString should produce different values on each call`() {
        val a = generateRandomString(16)
        val b = generateRandomString(16)
        assertNotEquals(a, b)
    }

    @Test
    fun `generateCodeVerifier should produce a non-blank result`() {
        val verifier = generateCodeVerifier()
        assertNotNull(verifier)
        assertTrue(verifier.isNotBlank())
    }

    @Test
    fun `generateCodeVerifier should only contain url-safe characters`() {
        val verifier = generateCodeVerifier()
        assertTrue(verifier.matches(Regex("[A-Za-z0-9_-]+")))
    }

    @Test
    fun `generateCodeVerifier length should be within the RFC 7636 range of 43 to 128`() {
        val verifier = generateCodeVerifier()
        assertTrue(verifier.length in 43..128)
    }

    @Test
    fun `generateCodeChallenge should only contain url-safe characters`() {
        val verifier = generateCodeVerifier()
        val challenge = generateCodeChallenge(verifier)
        assertTrue(challenge.matches(Regex("[A-Za-z0-9_-]+")))
    }

    @Test
    fun `generateCodeChallenge should return the same value for the same verifier`() {
        val verifier = "test-verifier-value-that-is-at-least-43-chars-long-for-testing-purposes"
        val a = generateCodeChallenge(verifier)
        val b = generateCodeChallenge(verifier)
        assertEquals(a, b)
    }

    @Test
    fun `generateCodeChallenge should return different values for different verifiers`() {
        val a = generateCodeChallenge("verifier-one-123456789012345678901234567890")
        val b = generateCodeChallenge("verifier-two-123456789012345678901234567890")
        assertNotEquals(a, b)
    }

    @Test
    fun `generateCodeChallenge should produce a non-blank result`() {
        val challenge = generateCodeChallenge(generateCodeVerifier())
        assertTrue(challenge.isNotBlank())
    }

    @Test
    fun `urlEncode should percent-encode special characters`() {
        assertEquals("hello+world", urlEncode("hello world"))
        assertEquals("a%26b", urlEncode("a&b"))
        assertEquals("a%3Db", urlEncode("a=b"))
        assertEquals("a%2Fb", urlEncode("a/b"))
    }

    @Test
    fun `urlEncode should leave unreserved characters unchanged`() {
        assertEquals("abc123", urlEncode("abc123"))
        assertEquals("ABC", urlEncode("ABC"))
    }

    @Test
    fun `urlEncode should percent-encode a literal plus sign`() {
        assertEquals("a%2Bb", urlEncode("a+b"))
    }
}
