package io.github.mateof.couto.apps

data class InstalledApp(
    val app: String,
    val name: String,
    val isSystem: Boolean,
    val isEssential: Boolean,
    val isUnreviewed: Boolean,
    val installedAtMillis: Long,
)
