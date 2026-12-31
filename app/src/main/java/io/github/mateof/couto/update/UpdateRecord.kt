package io.github.mateof.couto.update

import io.github.mateof.couto.data.Format
import io.github.mateof.couto.data.Storage
import io.github.mateof.couto.data.getOrNull
import io.github.mateof.couto.data.instant
import java.time.Instant
import org.json.JSONObject

enum class CheckResult { AVAILABLE, UP_TO_DATE, NO_RELEASES, NO_CONNECTION, UNEXPECTED_ANSWER }

enum class UpdateProblem {
    NO_CONNECTION,
    UNEXPECTED_ANSWER,
    NO_SPACE,
    TOO_LARGE,
    DAMAGED,
    OTHER_APP,
    OTHER_SIGNER,
    WRONG_VERSION,
    NOT_DEVICE_OWNER,
    NEEDS_CONFIRMATION,
    BLOCKED,
    INCOMPATIBLE,
    REJECTED,
    NO_ANSWER,
}

data class LastCheck(val at: Instant, val result: CheckResult, val failures: Int = 0)

data class FailedUpdate(val at: Instant, val problem: UpdateProblem, val count: Int, val androidCode: Int? = null)

data class Installing(val sessionId: Int, val since: Instant)

data class UpdateRecord(
    val lastCheck: LastCheck? = null,
    val release: Release? = null,
    val failed: FailedUpdate? = null,
    val installing: Installing? = null,
    val unmeteredWaitSince: Instant? = null,
    val rescuedAt: Instant? = null,
)

fun Storage.updateFile() = file("updates.json", Format(UpdateRecord::toJson, JSONObject::toUpdateRecord), usesReserve = false)

private fun UpdateRecord.toJson() = JSONObject()
    .put("lastCheck", lastCheck?.toJson())
    .put("release", release?.toJson())
    .put("failed", failed?.toJson())
    .put("installing", installing?.toJson())
    .put("unmeteredWaitSince", unmeteredWaitSince?.toEpochMilli())
    .put("rescuedAt", rescuedAt?.toEpochMilli())

private fun LastCheck.toJson() = JSONObject().put("at", at.toEpochMilli()).put("result", result.name).put("failures", failures)

private fun Release.toJson() = JSONObject().put("version", version).put("versionCode", versionCode).put("sha256", sha256)

private fun FailedUpdate.toJson() = JSONObject()
    .put("at", at.toEpochMilli())
    .put("problem", problem.name)
    .put("count", count)
    .put("androidCode", androidCode)

private fun Installing.toJson() = JSONObject().put("sessionId", sessionId).put("since", since.toEpochMilli())

private fun JSONObject.toUpdateRecord() = UpdateRecord(
    lastCheck = getOrNull("lastCheck", JSONObject::getJSONObject)?.let {
        LastCheck(it.instant("at"), CheckResult.valueOf(it.getString("result")), it.getInt("failures"))
    },
    release = getOrNull("release", JSONObject::getJSONObject)?.let {
        Release(it.getString("version"), it.getLong("versionCode"), it.getString("sha256"))
    },
    failed = getOrNull("failed", JSONObject::getJSONObject)?.let {
        FailedUpdate(
            at = it.instant("at"),
            problem = UpdateProblem.valueOf(it.getString("problem")),
            count = it.getInt("count"),
            androidCode = it.getOrNull("androidCode", JSONObject::getInt),
        )
    },
    installing = getOrNull("installing", JSONObject::getJSONObject)?.let { Installing(it.getInt("sessionId"), it.instant("since")) },
    unmeteredWaitSince = getOrNull("unmeteredWaitSince", JSONObject::instant),
    rescuedAt = getOrNull("rescuedAt", JSONObject::instant),
)
