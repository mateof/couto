package io.github.mateof.couto

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mateof.couto.admin.DeviceOwner
import io.github.mateof.couto.monitor.MonitorService
import io.github.mateof.couto.ui.HomeScreen
import io.github.mateof.couto.ui.theme.CoutoTheme

class MainActivity : ComponentActivity() {
    private var isDeviceOwner by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CoutoTheme {
                HomeScreen(isDeviceOwner = isDeviceOwner)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isDeviceOwner = DeviceOwner(this).isActive
        MonitorService.startIfDeviceOwner(this)
    }
}
