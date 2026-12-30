package io.github.mateof.couto.security

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class SecretHash(val salt: ByteArray, val iterations: Int, val hash: ByteArray) {
    fun matches(secret: String): Boolean =
        MessageDigest.isEqual(hash, derive(secret, salt, iterations))

    companion object {
        private const val ITERATIONS = 600_000
        private const val SALT_BYTES = 16
        private const val HASH_BITS = 256

        fun of(secret: String): SecretHash {
            val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
            return SecretHash(salt, ITERATIONS, derive(secret, salt, ITERATIONS))
        }

        private fun derive(secret: String, salt: ByteArray, iterations: Int): ByteArray {
            val key = PBEKeySpec(secret.toCharArray(), salt, iterations, HASH_BITS)
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).encoded
        }
    }
}
