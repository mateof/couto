package io.github.mateof.couto

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity

abstract class ProtectedActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(protectionFlags(resources.getBoolean(R.bool.allow_screenshots)))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setHideOverlayWindows(true)
        window.decorView.filterTouchesWhenObscured = true
    }
}

fun protectionFlags(allowsScreenshots: Boolean): Int = if (allowsScreenshots) 0 else WindowManager.LayoutParams.FLAG_SECURE
