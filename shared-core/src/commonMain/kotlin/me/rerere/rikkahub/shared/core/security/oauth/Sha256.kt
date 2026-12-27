package me.rerere.rikkahub.shared.core.security.oauth

/** Small platform-neutral SHA-256 implementation for PKCE S256 challenges. */
@OptIn(ExperimentalUnsignedTypes::class)
internal object Sha256 {
    private val initial = uintArrayOf(
        0x6a09e667u, 0xbb67ae85u, 0x3c6ef372u, 0xa54ff53au,
        0x510e527fu, 0x9b05688cu, 0x1f83d9abu, 0x5be0cd19u,
    )
    private val constants = uintArrayOf(
        0x428a2f98u, 0x71374491u, 0xb5c0fbcfu, 0xe9b5dba5u, 0x3956c25bu, 0x59f111f1u, 0x923f82a4u, 0xab1c5ed5u,
        0xd807aa98u, 0x12835b01u, 0x243185beu, 0x550c7dc3u, 0x72be5d74u, 0x80deb1feu, 0x9bdc06a7u, 0xc19bf174u,
        0xe49b69c1u, 0xefbe4786u, 0x0fc19dc6u, 0x240ca1ccu, 0x2de92c6fu, 0x4a7484aau, 0x5cb0a9dcu, 0x76f988dau,
        0x983e5152u, 0xa831c66du, 0xb00327c8u, 0xbf597fc7u, 0xc6e00bf3u, 0xd5a79147u, 0x06ca6351u, 0x14292967u,
        0x27b70a85u, 0x2e1b2138u, 0x4d2c6dfcu, 0x53380d13u, 0x650a7354u, 0x766a0abbu, 0x81c2c92eu, 0x92722c85u,
        0xa2bfe8a1u, 0xa81a664bu, 0xc24b8b70u, 0xc76c51a3u, 0xd192e819u, 0xd6990624u, 0xf40e3585u, 0x106aa070u,
        0x19a4c116u, 0x1e376c08u, 0x2748774cu, 0x34b0bcb5u, 0x391c0cb3u, 0x4ed8aa4au, 0x5b9cca4fu, 0x682e6ff3u,
        0x748f82eeu, 0x78a5636fu, 0x84c87814u, 0x8cc70208u, 0x90befffau, 0xa4506cebu, 0xbef9a3f7u, 0xc67178f2u,
    )

    fun digest(input: ByteArray): ByteArray {
        val paddedSize = ((input.size + 9 + 63) / 64) * 64
        val padded = ByteArray(paddedSize)
        input.copyInto(padded)
        padded[input.size] = 0x80.toByte()
        val bitLength = input.size.toLong() * 8L
        repeat(8) { index ->
            padded[padded.lastIndex - index] = (bitLength ushr (index * 8)).toByte()
        }

        val state = initial.copyOf()
        val words = UIntArray(64)
        var offset = 0
        while (offset < padded.size) {
            for (index in 0 until 16) {
                val start = offset + index * 4
                words[index] = ((padded[start].toUInt() and 0xffu) shl 24) or
                    ((padded[start + 1].toUInt() and 0xffu) shl 16) or
                    ((padded[start + 2].toUInt() and 0xffu) shl 8) or
                    (padded[start + 3].toUInt() and 0xffu)
            }
            for (index in 16 until 64) {
                val x = words[index - 15]
                val y = words[index - 2]
                val small0 = rotateRight(x, 7) xor rotateRight(x, 18) xor (x shr 3)
                val small1 = rotateRight(y, 17) xor rotateRight(y, 19) xor (y shr 10)
                words[index] = words[index - 16] + small0 + words[index - 7] + small1
            }

            var a = state[0]
            var b = state[1]
            var c = state[2]
            var d = state[3]
            var e = state[4]
            var f = state[5]
            var g = state[6]
            var h = state[7]
            for (index in 0 until 64) {
                val big1 = rotateRight(e, 6) xor rotateRight(e, 11) xor rotateRight(e, 25)
                val choose = (e and f) xor (e.inv() and g)
                val temp1 = h + big1 + choose + constants[index] + words[index]
                val big0 = rotateRight(a, 2) xor rotateRight(a, 13) xor rotateRight(a, 22)
                val majority = (a and b) xor (a and c) xor (b and c)
                val temp2 = big0 + majority
                h = g
                g = f
                f = e
                e = d + temp1
                d = c
                c = b
                b = a
                a = temp1 + temp2
            }
            state[0] += a
            state[1] += b
            state[2] += c
            state[3] += d
            state[4] += e
            state[5] += f
            state[6] += g
            state[7] += h
            offset += 64
        }

        return ByteArray(32) { index ->
            val word = state[index / 4]
            (word shr (24 - (index % 4) * 8)).toByte()
        }
    }

    private fun rotateRight(value: UInt, count: Int): UInt = (value shr count) or (value shl (32 - count))
}
