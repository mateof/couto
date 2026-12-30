package io.github.mateof.couto.security

import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.Stored
import io.github.mateof.couto.data.valueOrNull
import java.time.Duration
import java.time.Instant
import java.util.Base64
import org.json.JSONObject

val pinLength = 6..12

sealed interface PinResult {
    data object Correct : PinResult
    data object Unreadable : PinResult
    data class Wrong(val attemptsLeft: Int) : PinResult
    data class Locked(val remaining: Duration) : PinResult
}

enum class CodeResult { CORRECT, WRONG, UNREADABLE }

class PinVault(storage: Storage, private val bootTime: () -> BootTime, private val onLockout: () -> Unit) {
    private val pinFile = storage.file("pin.json", SecretHash::toJson, JSONObject::toSecretHash, hasBackup = true)
    private val codeFile = storage.file("recovery.json", SecretHash::toJson, JSONObject::toSecretHash, hasBackup = true)
    private val attemptsFile = storage.file("attempts.json", PinAttempts::toJson, JSONObject::toPinAttempts)

    @Synchronized
    fun save(pin: String, recoveryCode: String): Boolean {
        require(pin.length in pinLength && pin.all(Char::isDigit))
        val oldCode = codeFile.read().valueOrNull()
        val oldPin = pinFile.read().valueOrNull()
        val isSaved = codeFile.save(SecretHash.of(RecoveryCode.normalize(recoveryCode))) && pinFile.save(SecretHash.of(pin))
        if (isSaved) {
            attemptsFile.save(PinAttempts())
        } else {
            if (oldCode == null) codeFile.delete() else codeFile.save(oldCode)
            if (oldPin == null) pinFile.delete() else pinFile.save(oldPin)
        }
        return isSaved
    }

    @Synchronized
    fun verify(pin: String): PinResult {
        val stored = pinFile.read().valueOrNull() ?: return PinResult.Unreadable
        val attempts = attempts()
        val remaining = attempts.lockRemaining(bootTime())
        if (remaining > Duration.ZERO) return PinResult.Locked(remaining)

        val failed = saveFailure(attempts.afterFailure(bootTime()))
        if (stored.matches(pin)) {
            attemptsFile.save(PinAttempts())
            return PinResult.Correct
        }
        if (!failed.isLockout) return PinResult.Wrong(failed.attemptsLeft)
        onLockout()
        return PinResult.Locked(failed.lockRemaining(bootTime()))
    }

    @Synchronized
    fun lockRemaining(): Duration = attempts().lockRemaining(bootTime())

    @Synchronized
    fun checkRecoveryCode(code: String): CodeResult {
        val stored = codeFile.read().valueOrNull() ?: return CodeResult.UNREADABLE
        return if (stored.matches(RecoveryCode.normalize(code))) CodeResult.CORRECT else CodeResult.WRONG
    }

    @Synchronized
    fun clear() = listOf(pinFile, codeFile, attemptsFile).forEach { it.delete() }

    private fun attempts(): PinAttempts = when (val stored = attemptsFile.read()) {
        is Stored.Valid -> stored.value
        Stored.Missing -> PinAttempts()
        Stored.Damaged -> PinAttempts.withOneLeft().also(attemptsFile::save)
    }

    private fun saveFailure(failed: PinAttempts): PinAttempts =
        if (attemptsFile.save(failed)) failed else failed.asLockout().also(attemptsFile::save)
}

private fun PinAttempts.toJson() = JSONObject()
    .put("failures", failures)
    .put("bootCount", lastFailure.bootCount)
    .put("elapsed", lastFailure.elapsed.toMillis())
    .put("clock", lastFailure.clock.toEpochMilli())

private fun JSONObject.toPinAttempts() = PinAttempts(
    failures = getInt("failures"),
    lastFailure = BootTime(
        bootCount = getInt("bootCount"),
        elapsed = Duration.ofMillis(getLong("elapsed")),
        clock = Instant.ofEpochMilli(getLong("clock")),
    ),
)

private fun SecretHash.toJson() = JSONObject()
    .put("salt", Base64.getEncoder().encodeToString(salt))
    .put("iterations", iterations)
    .put("hash", Base64.getEncoder().encodeToString(hash))

private fun JSONObject.toSecretHash() = SecretHash(
    salt = Base64.getDecoder().decode(getString("salt")),
    iterations = getInt("iterations"),
    hash = Base64.getDecoder().decode(getString("hash")),
)
