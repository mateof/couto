package io.github.mateof.couto.trebello

import io.github.mateof.couto.update.CheckResult
import io.github.mateof.couto.update.UpdateOutcome
import io.github.mateof.couto.update.UpdateProblem
import io.github.mateof.couto.update.WaitReason

fun problemOf(outcome: UpdateOutcome): String? = when (outcome) {
    UpdateOutcome.UpToDate -> null
    UpdateOutcome.Installing -> "rechazada"
    is UpdateOutcome.CheckFailed -> if (outcome.result == CheckResult.NO_CONNECTION) "sin_conexion" else "no_valida"
    is UpdateOutcome.Waiting -> problemOf(outcome.reason)
    is UpdateOutcome.Failed -> problemOf(outcome.problem)
}

private fun problemOf(reason: WaitReason): String = when (reason) {
    WaitReason.LOST_MODE -> "modo_perdido"
    WaitReason.CALL -> "en_llamada"
    WaitReason.UNMETERED_NETWORK -> "sin_conexion"
    WaitReason.SCREEN_ON -> "en_uso"
}

private fun problemOf(problem: UpdateProblem): String = when (problem) {
    UpdateProblem.NO_CONNECTION -> "sin_conexion"
    UpdateProblem.NO_SPACE -> "sin_espacio"
    UpdateProblem.UNEXPECTED_ANSWER,
    UpdateProblem.TOO_LARGE,
    UpdateProblem.DAMAGED,
    UpdateProblem.OTHER_APP,
    UpdateProblem.OTHER_SIGNER,
    UpdateProblem.WRONG_VERSION,
    -> "no_valida"
    UpdateProblem.NOT_DEVICE_OWNER,
    UpdateProblem.NEEDS_CONFIRMATION,
    UpdateProblem.BLOCKED,
    UpdateProblem.INCOMPATIBLE,
    UpdateProblem.REJECTED,
    UpdateProblem.NO_ANSWER,
    -> "rechazada"
}
