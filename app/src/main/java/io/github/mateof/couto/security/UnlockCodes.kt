package io.github.mateof.couto.security

import io.github.mateof.couto.engine.UnlockChoice
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Duration
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

const val UNLOCK_CODE_LENGTH = 8

private const val CHALLENGE_LENGTH = 6
private const val KEY_BYTES = 32

private val choices = mapOf(
    "15" to UnlockChoice.For(Duration.ofMinutes(15)),
    "30" to UnlockChoice.For(Duration.ofMinutes(30)),
    "60" to UnlockChoice.For(Duration.ofMinutes(60)),
    "again" to UnlockChoice.UntilLockedAgain,
)

sealed interface UnlockAttempt {
    data class Opened(val choice: UnlockChoice) : UnlockAttempt
    data class Failed(val result: PinResult) : UnlockAttempt
    data object Expired : UnlockAttempt
}

class UnlockKey(private val bytes: ByteArray) {
    fun toHex(): String = bytes.joinToString("") { "%02x".format(it) }

    fun code(challenge: String, option: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(bytes, "HmacSHA256")) }
        val digest = mac.doFinal("couto-unlock-v1|$challenge|$option".encodeToByteArray())
        val number = ByteBuffer.wrap(digest).getInt() and Int.MAX_VALUE
        return (number % 100_000_000).toString().padStart(UNLOCK_CODE_LENGTH, '0')
    }

    companion object {
        fun generate() = UnlockKey(ByteArray(KEY_BYTES).also(SecureRandom()::nextBytes))

        fun fromHex(hex: String) = UnlockKey(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
    }
}

class UnlockCodes(
    private val vault: PinVault,
    private val elapsedMillis: () -> Long,
    private val nextNumber: (Int) -> Int = SecureRandom()::nextInt,
) {
    private var current = newChallenge(previous = null)

    @Synchronized
    fun challenge(): String {
        if (elapsedMillis() - current.createdAtMillis >= LIFETIME_MILLIS) renew()
        return current.digits
    }

    @Synchronized
    fun open(challenge: String, code: String, key: UnlockKey): UnlockAttempt {
        if (challenge != challenge()) return UnlockAttempt.Expired
        var opened: UnlockChoice? = null
        val result = vault.attempt {
            opened = matching(key, code)
            opened != null
        }
        opened?.let {
            renew()
            return UnlockAttempt.Opened(it)
        }
        if (result.isFailure) current.failures++
        if (current.failures >= MOST_FAILURES) renew()
        return UnlockAttempt.Failed(result.answer)
    }

    private fun matching(key: UnlockKey, code: String): UnlockChoice? {
        val typed = code.encodeToByteArray()
        return choices.filterKeys { MessageDigest.isEqual(key.code(current.digits, it).encodeToByteArray(), typed) }.values.firstOrNull()
    }

    private fun renew() {
        current = newChallenge(current.digits)
    }

    private fun newChallenge(previous: String?): Challenge {
        val digits = generateSequence { nextNumber(CHALLENGES).toString().padStart(CHALLENGE_LENGTH, '0') }.first { it != previous }
        return Challenge(digits, elapsedMillis())
    }

    private class Challenge(val digits: String, val createdAtMillis: Long, var failures: Int = 0)

    private companion object {
        const val CHALLENGES = 1_000_000
        const val MOST_FAILURES = 5
        val LIFETIME_MILLIS = Duration.ofMinutes(10).toMillis()
    }
}
