package io.github.mateof.couto.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import io.github.mateof.couto.MainActivity
import io.github.mateof.couto.R
import java.time.Instant

class LocationNotifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun sharing(sharing: Sharing): Notification {
        val isTracking = sharing.tracking != null
        return builder(
            title = if (isTracking) R.string.tracking_title else R.string.locating_title,
            text = if (isTracking) R.string.tracking_text else R.string.locating_text,
        ).setOngoing(true).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).build()
    }

    fun showSharing(sharing: Sharing) = manager.notify(SHARING_ID, sharing(sharing))

    fun showAsked(at: Instant) {
        val notification = builder(R.string.asked_location_title, R.string.asked_location_text)
            .setWhen(at.toEpochMilli())
            .setShowWhen(true)
            .setAutoCancel(true)
            .build()
        manager.notify(ASKED_ID, notification)
    }

    private fun builder(@StringRes title: Int, @StringRes text: Int): NotificationCompat.Builder {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.location_channel), NotificationManager.IMPORTANCE_LOW),
        )
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(text)))
            .setContentIntent(openApp())
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val SHARING_ID = 2
        private const val ASKED_ID = 3
        private const val CHANNEL_ID = "location"
    }
}
