package io.github.mateof.couto.engine

data class SuspensionPlan(
    val packages: Set<String>,
    val protectedPackages: Set<String>,
)

fun planSuspension(requested: Set<String>, essential: Set<String>): SuspensionPlan =
    SuspensionPlan(
        packages = requested - essential,
        protectedPackages = requested intersect essential,
    )
