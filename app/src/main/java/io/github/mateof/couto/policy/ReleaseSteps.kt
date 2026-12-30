package io.github.mateof.couto.policy

class ReleaseStep(val name: String, val run: () -> Unit)

fun runEveryStep(steps: List<ReleaseStep>, onFailure: (String, Throwable) -> Unit): List<String> =
    steps.mapNotNull { step ->
        runCatching(step.run).exceptionOrNull()?.let { error ->
            onFailure(step.name, error)
            step.name
        }
    }
