package io.github.mateof.couto.alarm

import android.app.AlarmManager
import android.content.Context
import android.os.SystemClock
import java.time.Duration

class PhoneWaker(context: Context, onAwake: () -> Unit) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val listener = AlarmManager.OnAlarmListener(onAwake)

    fun wakeIn(time: Duration?) {
        if (time == null) {
            alarms.cancel(listener)
        } else {
            alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + time.toMillis(), "couto:alarm", listener, null)
        }
    }
}
