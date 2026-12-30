package io.github.mateof.couto.monitor

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import io.github.mateof.couto.MainActivity
import io.github.mateof.couto.R
import io.github.mateof.couto.apps.AppCatalog
import io.github.mateof.couto.engine.Warning
import io.github.mateof.couto.engine.WarningSubject

class WarningNotifier(private val context: Context, private val catalog: AppCatalog) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun show(warning: Warning) {
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.warnings_channel),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title(warning))
            .setContentText(context.getString(R.string.warning_text))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .setTimeoutAfter(VISIBLE_MILLIS)
            .build()
        manager.notify(warning.subject.hashCode(), notification)
    }

    private fun title(warning: Warning): String {
        val minutes = warning.minutes
        return when (val subject = warning.subject) {
            WarningSubject.Total ->
                context.resources.getQuantityString(R.plurals.warning_total, minutes, minutes)
            is WarningSubject.App ->
                context.resources.getQuantityString(R.plurals.warning_app, minutes, minutes, catalog.label(subject.app))
            is WarningSubject.Upcoming ->
                context.getString(R.string.warning_schedule, context.getString(R.string.duration_minutes, minutes), subject.name)
        }
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private companion object {
        const val CHANNEL_ID = "warnings"
        const val VISIBLE_MILLIS = 60_000L
    }
}
