package io.github.mateof.couto.security

import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.Stored
import io.github.mateof.couto.data.getOrNull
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

data class Attempt(val answer: PinResult, val isFailure: Boolean)

enum class CodeResult { CORRECT, WRONG, UNREADABLE }

class PinVault(storage: Storage, private val bootTime: () -> BootTime, private val onLockout: () -> Unit) {
    private val pinFile = storage.file("pin.json", Format(StoredPin::toJson, JSONObject::toStoredPin), hasBackup = true)
    private val codeFile = storage.file("recovery.json", Format(SecretHash::toJson, JSONObject::toSecretHash), hasBackup = true)
    private val attemptsFile = storage.overwrittenFile(
        name = "attempts.json",
        format = Format(PinAttempts::toJson, JSONObject::toPinAttempts),
        slotBytes = 4 * 1024,
    )
    private var isPrepared = false

    @Synchronized
    fun save(pin: String, recoveryCode: String): Boolean {
        require(pin.length in pinLength && pin.all(Char::isDigit))
        prepare()
        val oldCode = codeFile.read().valueOrNull()
        val oldPin = pinFile.read().valueOrNull()
        val isSaved = attemptsFile.save(PinAttempts()) &&
            codeFile.save(SecretHash.of(RecoveryCode.normalize(recoveryCode))) &&
            pinFile.save(StoredPin(SecretHash.of(pin)))
        if (!isSaved) {
            if (oldCode == null) codeFile.delete() else codeFile.save(oldCode)
            if (oldPin == null) pinFile.delete() else pinFile.save(oldPin)
        }
        return isSaved
    }

    @Synchronized
    fun verify(pin: String): PinResult {
        prepare()
        val stored = pinFile.read().valueOrNull()?.pin ?: return PinResult.Unreadable
        return attempt { stored.matches(pin) }.answer
    }

    @Synchronized
    fun attempt(isRight: () -> Boolean): Attempt {
        prepare()
        val attempts = attempts()
        val remaining = attempts.lockRemaining(bootTime())
        if (remaining > Duration.ZERO) return Attempt(PinResult.Locked(remaining), isFailure = false)

        val failed = saveFailure(attempts.afterFailure(bootTime()))
        if (isRight()) {
            attemptsFile.save(PinAttempts())
            return Attempt(PinResult.Correct, isFailure = false)
        }
        if (!failed.isLockout) return Attempt(PinResult.Wrong(failed.attemptsLeft), isFailure = true)
        onLockout()
        return Attempt(PinResult.Locked(failed.lockRemaining(bootTime())), isFailure = true)
    }

    @Synchronized
    fun lockRemaining(): Duration {
        prepare()
        return attempts().lockRemaining(bootTime())
    }

    @Synchronized
    fun checkRecoveryCode(code: String): CodeResult {
        prepare()
        val stored = codeFile.read().valueOrNull() ?: return CodeResult.UNREADABLE
        return if (stored.matches(RecoveryCode.normalize(code))) CodeResult.CORRECT else CodeResult.WRONG
    }

    @Synchronized
    fun clear() {
        listOf(pinFile, codeFile, attemptsFile).forEach { it.delete() }
        isPrepared = false
    }

    private fun prepare() {
        if (isPrepared) return
        isPrepared = true
        splitSingleFile()
        val attempts = attempts()
        if (pinFile.read() != Stored.Missing && !attemptsFile.save(attempts)) {
            attemptsFile.save(attempts.asLockout().copy(lastFailure = bootTime()))
        }
    }

    private fun splitSingleFile() {
        val single = pinFile.read().valueOrNull()?.takeIf { it.recovery != null } ?: return
        val isSplit = codeFile.save(checkNotNull(single.recovery)) && attemptsFile.save(single.attempts ?: PinAttempts())
        if (isSplit) pinFile.save(StoredPin(single.pin))
    }

    private fun attempts(): PinAttempts = when (val stored = attemptsFile.read()) {
        is Stored.Valid -> stored.value
        Stored.Missing -> PinAttempts()
        is Stored.Newer -> stored.readable ?: PinAttempts.withOneLeft()
        Stored.Damaged -> PinAttempts.withOneLeft().also(attemptsFile::save)
    }

    private fun saveFailure(failed: PinAttempts): PinAttempts =
        if (attemptsFile.save(failed)) failed else failed.asLockout().also(attemptsFile::save)
}

private class StoredPin(val pin: SecretHash, val recovery: SecretHash? = null, val attempts: PinAttempts? = null)

private fun StoredPin.toJson(): JSONObject = if (recovery == null) {
    pin.toJson()
} else {
    JSONObject().put("pin", pin.toJson()).put("recovery", recovery.toJson()).put("attempts", attempts?.toJson())
}

private fun JSONObject.toStoredPin(): StoredPin = if (isNull("pin")) {
    StoredPin(toSecretHash())
} else {
    StoredPin(
        pin = getJSONObject("pin").toSecretHash(),
        recovery = getJSONObject("recovery").toSecretHash(),
        attempts = getOrNull("attempts", JSONObject::getJSONObject)?.toPinAttempts(),
    )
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
