package io.github.mateof.couto

import android.app.Activity
import android.app.Application
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Intent
import androidx.core.app.AppComponentFactory

class ComponentFactory : AppComponentFactory() {
    override fun instantiateApplicationCompat(loader: ClassLoader, name: String): Application =
        super.instantiateApplicationCompat(loader, name).also { app = it as? CoutoApp }

    override fun instantiateActivityCompat(loader: ClassLoader, name: String, intent: Intent?): Activity {
        app?.startAfterUnlock()
        return super.instantiateActivityCompat(loader, name, intent)
    }

    override fun instantiateServiceCompat(loader: ClassLoader, name: String, intent: Intent?): Service {
        app?.startAfterUnlock()
        return super.instantiateServiceCompat(loader, name, intent)
    }

    override fun instantiateReceiverCompat(loader: ClassLoader, name: String, intent: Intent?): BroadcastReceiver {
        app?.startAfterUnlock()
        return super.instantiateReceiverCompat(loader, name, intent)
    }

    private companion object {
        @Volatile
        var app: CoutoApp? = null
    }
}
