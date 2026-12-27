package me.rerere.rikkahub.shared.core.security.oauth

/** PKCE S256 data. Keep the verifier private to the authorization transaction. */
data class Pkce(val verifier: String, val challenge: String)

/** Platform crypto boundary. Implementations must use a cryptographically secure RNG and SHA-256. */
interface OAuthPkceCrypto {
    fun secureRandomBytes(size: Int): ByteArray
    fun sha256(data: ByteArray): ByteArray
}

/** Generate an RFC 7636 verifier and its S256 challenge. */
fun generatePkce(crypto: OAuthPkceCrypto): Pkce {
    val verifierBytes = crypto.secureRandomBytes(32)
    require(verifierBytes.size == 32) { "Secure random source returned the wrong number of bytes" }
    val verifier = base64Url(verifierBytes)
    val digest = crypto.sha256(verifier.encodeToByteArray())
    require(digest.size == 32) { "SHA-256 implementation returned the wrong number of bytes" }
    return Pkce(verifier = verifier, challenge = base64Url(digest))
}

/** Generate the 128-bit OAuth state nonce used to bind the browser callback. */
fun generateOAuthState(crypto: OAuthPkceCrypto): String {
    val stateBytes = crypto.secureRandomBytes(16)
    require(stateBytes.size == 16) { "Secure random source returned the wrong number of bytes" }
    return base64Url(stateBytes)
}

/** Constant-time state binding check for a platform-delivered OAuth callback. */
fun matchesOAuthState(expected: String, returned: String?): Boolean {
    if (expected.isEmpty() || returned == null) return false
    var difference = expected.length xor returned.length
    val count = maxOf(expected.length, returned.length)
    for (index in 0 until count) {
        val left = expected.getOrNull(index)?.code ?: 0
        val right = returned.getOrNull(index)?.code ?: 0
        difference = difference or (left xor right)
    }
    return difference == 0
}

/** RFC 7636 verifier/challenge helper, exposed for deterministic known-vector testing. */
fun pkceS256Challenge(verifier: String, crypto: OAuthPkceCrypto): String {
    require(verifier.length in 43..128 && verifier.all {
        it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it in "-._~"
    }) {
        "PKCE verifier is invalid"
    }
    val digest = crypto.sha256(verifier.encodeToByteArray())
    require(digest.size == 32) { "SHA-256 implementation returned the wrong number of bytes" }
    return base64Url(digest)
}

private fun base64Url(bytes: ByteArray): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    val result = StringBuilder((bytes.size * 4 + 2) / 3)
    var index = 0
    while (index < bytes.size) {
        val first = bytes[index++].toInt() and 0xff
        val hasSecond = index < bytes.size
        val second = if (hasSecond) bytes[index++].toInt() and 0xff else 0
        val hasThird = index < bytes.size
        val third = if (hasThird) bytes[index++].toInt() and 0xff else 0
        result.append(alphabet[first ushr 2])
        result.append(alphabet[((first and 0x03) shl 4) or (second ushr 4)])
        if (hasSecond) result.append(alphabet[((second and 0x0f) shl 2) or (third ushr 6)])
        if (hasThird) result.append(alphabet[third and 0x3f])
    }
    return result.toString()
}

