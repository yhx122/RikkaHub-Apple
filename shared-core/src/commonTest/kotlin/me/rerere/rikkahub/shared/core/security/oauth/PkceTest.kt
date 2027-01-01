package me.rerere.rikkahub.shared.core.security.oauth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.assertFails

class PkceTest {
    @Test
    fun platformSha256MatchesStandardVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Sha256.digest(byteArrayOf()).toHex(),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.digest("abc".encodeToByteArray()).toHex(),
        )
    }

    @Test
    fun rfc7636AppendixBVerifierProducesExpectedS256Challenge() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val crypto = DeterministicCrypto()
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", pkceS256Challenge(verifier, crypto))
        assertEquals(verifier, crypto.lastHashedInput)
    }

    @Test
    fun generatesValidVerifierAndDistinctStateValues() {
        val crypto = DeterministicCrypto()
        val first = generatePkce(crypto)
        val second = generatePkce(crypto)
        val state = generateOAuthState(crypto)

        assertEquals(43, first.verifier.length)
        assertEquals(43, first.challenge.length)
        assertEquals(22, state.length)
        assertTrue(first.verifier.all { it.isLetterOrDigit() || it in "-_" })
        assertTrue(first.challenge.all { it.isLetterOrDigit() || it in "-_" })
        assertNotEquals(first.verifier, second.verifier)
        assertEquals(first.challenge, second.challenge)
    }

    @Test
    fun rejectsVerifierOutsideRfc7636LengthOrCharacterSet() {
        val crypto = DeterministicCrypto()
        assertFails { pkceS256Challenge("short", crypto) }
        assertFails { pkceS256Challenge("a".repeat(43) + "=", crypto) }
        assertFails { pkceS256Challenge("é" + "a".repeat(42), crypto) }
        assertFails { crypto.secureRandomBytes(0) }
    }

    @Test
    fun callbackStateMustMatchExpectedNonce() {
        assertTrue(matchesOAuthState("state-value", "state-value"))
        assertTrue(!matchesOAuthState("state-value", "other-value"))
        assertTrue(!matchesOAuthState("state-value", null))
    }

    @Test
    fun callbackParserAcceptsOnlyMatchingRedirectStateAndSingleCode() {
        assertEquals(
            OAuthCallbackResult.Authorized("auth-code"),
            parseOAuthCallback("app://callback/path", "app://callback/path?code=auth-code&state=state-value", "state-value"),
        )
        assertEquals(
            OAuthCallbackResult.StateMismatch,
            parseOAuthCallback("app://callback/path", "app://callback/path?code=secret&state=wrong", "state-value"),
        )
        assertEquals(
            OAuthCallbackResult.ProviderRejected,
            parseOAuthCallback("app://callback/path", "app://callback/path?error=access_denied&state=state-value", "state-value"),
        )
        assertEquals(
            OAuthCallbackResult.InvalidCallback,
            parseOAuthCallback("app://callback/path", "app://other/path?code=secret&state=state-value", "state-value"),
        )
        assertEquals(
            OAuthCallbackResult.InvalidCallback,
            parseOAuthCallback("app://callback/path", "not a uri", "state-value"),
        )
    }

    @Test
    fun callbackMustPreserveConfiguredRedirectQueryParameters() {
        assertEquals(
            OAuthCallbackResult.Authorized("auth-code"),
            parseOAuthCallback(
                "app://callback/path?tenant=primary&channel=mobile",
                "app://callback/path?tenant=primary&channel=mobile&code=auth-code&state=state-value",
                "state-value",
            ),
        )
        assertEquals(
            OAuthCallbackResult.InvalidCallback,
            parseOAuthCallback(
                "app://callback/path?tenant=primary",
                "app://callback/path?tenant=other&code=auth-code&state=state-value",
                "state-value",
            ),
        )
        assertEquals(
            OAuthCallbackResult.InvalidCallback,
            parseOAuthCallback(
                "app://callback/path?tenant=primary",
                "app://callback/path?tenant=primary&tenant=other&code=auth-code&state=state-value",
                "state-value",
            ),
        )
    }

    private class DeterministicCrypto : OAuthPkceCrypto {
        var lastHashedInput: String? = null
        private var randomCalls = 0

        override fun secureRandomBytes(size: Int): ByteArray {
            require(size > 0)
            val seed = randomCalls++
            return ByteArray(size) { (it + seed).toByte() }
        }

        override fun sha256(data: ByteArray): ByteArray {
            lastHashedInput = data.decodeToString()
            return decodeBase64Url("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
        }

        private fun decodeBase64Url(value: String): ByteArray {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
            val bytes = mutableListOf<Byte>()
            var accumulator = 0
            var bits = 0
            value.forEach { char ->
                accumulator = (accumulator shl 6) or alphabet.indexOf(char)
                bits += 6
                if (bits >= 8) {
                    bits -= 8
                    bytes += ((accumulator shr bits) and 0xff).toByte()
                }
            }
            return bytes.toByteArray()
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { byte ->
        (byte.toInt() and 0xff).toString(16).padStart(2, '0')
    }
}
