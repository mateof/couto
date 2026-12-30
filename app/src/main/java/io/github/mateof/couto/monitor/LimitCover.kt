package io.github.mateof.couto.monitor

fun appToCover(blocked: Set<String>, shownApp: String?, isCallVisible: Boolean): String? =
    if (isCallVisible || shownApp in blocked) null else blocked.firstOrNull()

fun isCallVisible(visible: Set<String>, callApps: Set<String>, emergencyApps: Set<String>, isInCall: Boolean): Boolean =
    visible.any { it in emergencyApps - callApps } || (isInCall && visible.any { it in callApps })
