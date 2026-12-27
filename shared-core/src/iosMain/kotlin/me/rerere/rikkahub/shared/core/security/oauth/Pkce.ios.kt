package me.rerere.rikkahub.shared.core.security.oauth

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.refTo
import kotlinx.cinterop.usePinned
import platform.CommonCrypto.CC_SHA256
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

object AppleOAuthPkceCrypto : OAuthPkceCrypto {
    override fun secureRandomBytes(size: Int): ByteArray {
        require(size > 0) { "Random byte count must be positive" }
        val bytes = ByteArray(size)
        val status = bytes.usePinned { pinned ->
            SecRandomCopyBytes(kSecRandomDefault, size.convert(), pinned.addressOf(0))
        }
        check(status == errSecSuccess) { "Secure random source failed" }
        return bytes
    }

    override fun sha256(data: ByteArray): ByteArray {
        val digest = ByteArray(32)
        data.usePinned { input ->
            digest.usePinned { output ->
                CC_SHA256(input.addressOf(0), data.size.convert(), output.addressOf(0))
            }
        }
        return digest
    }
}
