package io.github.mateof.couto.security

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import io.github.mateof.couto.data.JsonFile
import io.github.mateof.couto.data.getOrNull
import java.time.Duration
import java.time.Instant
import org.json.JSONObject

val pinLength = 6..12

sealed interface PinResult {
    data object Correct : PinResult
    data class Wrong(val attemptsLeft: Int) : PinResult
    data class Locked(val remaining: Duration) : PinResult
}

class PinVault(private val context: Context, private val onLockout: () -> Unit) {
    private val file = JsonFile(context, "pin.json")

    @Synchronized
    fun save(pin: String, recoveryCode: String) {
        require(pin.length in pinLength && pin.all(Char::isDigit))
        file.write(
            JSONObject()
                .put("pin", SecretHash.of(pin).toJson())
                .put("recovery", SecretHash.of(RecoveryCode.normalize(recoveryCode)).toJson()),
        )
    }

    @Synchronized
    fun verify(pin: String): PinResult {
        val stored = checkNotNull(file.read())
        val attempts = stored.attempts()
        val remaining = attempts.lockRemaining(bootTime())
        if (remaining > Duration.ZERO) return PinResult.Locked(remaining)

        val failed = attempts.afterFailure(bootTime())
        file.write(stored.withAttempts(failed))
        if (stored.getJSONObject("pin").toSecretHash().matches(pin)) {
            file.write(stored.withAttempts(PinAttempts()))
            return PinResult.Correct
        }
        if (!failed.isLockout) return PinResult.Wrong(failed.attemptsLeft)
        onLockout()
        return PinResult.Locked(failed.lockRemaining(bootTime()))
    }

    @Synchronized
    fun lockRemaining(): Duration = file.read()?.attempts()?.lockRemaining(bootTime()) ?: Duration.ZERO

    @Synchronized
    fun isRecoveryCode(code: String): Boolean =
        checkNotNull(file.read()).getJSONObject("recovery").toSecretHash().matches(RecoveryCode.normalize(code))

    @Synchronized
    fun clear() = file.delete()

    private fun bootTime() = BootTime(
        bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT),
        elapsed = Duration.ofMillis(SystemClock.elapsedRealtime()),
        clock = Instant.now(),
    )
}

private fun JSONObject.attempts(): PinAttempts =
    getOrNull("attempts", JSONObject::getJSONObject)?.let {
        PinAttempts(
            failures = it.getInt("failures"),
            lastFailure = BootTime(
                bootCount = it.getInt("bootCount"),
                elapsed = Duration.ofMillis(it.getLong("elapsed")),
                clock = Instant.ofEpochMilli(it.getLong("clock")),
            ),
        )
    } ?: PinAttempts()

private fun JSONObject.withAttempts(attempts: PinAttempts): JSONObject = put(
    "attempts",
    JSONObject()
        .put("failures", attempts.failures)
        .put("bootCount", attempts.lastFailure.bootCount)
        .put("elapsed", attempts.lastFailure.elapsed.toMillis())
        .put("clock", attempts.lastFailure.clock.toEpochMilli()),
)

private fun SecretHash.toJson() = JSONObject()
    .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
    .put("iterations", iterations)
    .put("hash", Base64.encodeToString(hash, Base64.NO_WRAP))

private fun JSONObject.toSecretHash() = SecretHash(
    salt = Base64.decode(getString("salt"), Base64.NO_WRAP),
    iterations = getInt("iterations"),
    hash = Base64.decode(getString("hash"), Base64.NO_WRAP),
)
