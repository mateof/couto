package io.github.mateof.couto.trebello

import io.github.mateof.couto.update.CheckResult
import io.github.mateof.couto.update.UpdateOutcome
import io.github.mateof.couto.update.UpdateProblem
import io.github.mateof.couto.update.WaitReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateAnswerTest {
    @Test
    fun `having nothing newer is not a problem`() = assertNull(problemOf(UpdateOutcome.UpToDate))

    @Test
    fun `each reason not to update has the word that the panel knows`() {
        val expected = mapOf(
            UpdateOutcome.Waiting(WaitReason.LOST_MODE) to "modo_perdido",
            UpdateOutcome.Waiting(WaitReason.CALL) to "en_llamada",
            UpdateOutcome.CheckFailed(CheckResult.NO_CONNECTION) to "sin_conexion",
            UpdateOutcome.CheckFailed(CheckResult.UNEXPECTED_ANSWER) to "no_valida",
            UpdateOutcome.Failed(UpdateProblem.NO_CONNECTION) to "sin_conexion",
            UpdateOutcome.Failed(UpdateProblem.NO_SPACE) to "sin_espacio",
            UpdateOutcome.Failed(UpdateProblem.OTHER_SIGNER) to "no_valida",
            UpdateOutcome.Failed(UpdateProblem.BLOCKED) to "rechazada",
            UpdateOutcome.Failed(UpdateProblem.NO_ANSWER) to "rechazada",
        )

        assertEquals(expected.values.toList(), expected.keys.map(::problemOf))
    }
}
