package io.github.mateof.couto.lock

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import io.github.mateof.couto.MainActivity

fun homeIntent(context: Context, blockedApps: Set<String>): Intent {
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val launcher = context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    val target = if (launcher in blockedApps) Intent(context, MainActivity::class.java) else home
    return target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
