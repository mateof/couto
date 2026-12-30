package io.github.mateof.couto.engine

fun mergeRules(child: RuleSet, device: RuleSet): RuleSet =
    RuleSet(
        apps = child.apps + device.apps,
        appLimits = child.appLimits + device.appLimits,
        totalLimit = device.totalLimit ?: child.totalLimit,
        schedules = child.schedules + device.schedules,
        newApps = device.newApps ?: child.newApps,
    )
