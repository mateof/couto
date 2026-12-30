package io.github.mateof.couto.ui.link

import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

@Composable
fun QrScanner(modifier: Modifier, onRead: (String) -> Unit, onUnavailable: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val currentOnRead by rememberUpdatedState(onRead)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)
    val controller = remember { LifecycleCameraController(context) }

    DisposableEffect(owner) {
        val analyzer = Executors.newSingleThreadExecutor()
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.setImageAnalysisAnalyzer(analyzer) { image ->
            image.use { it.readQr() }?.let { text -> context.mainExecutor.execute { currentOnRead(text) } }
        }
        controller.initializationFuture.addListener(
            { if (!hasBackCamera(controller)) currentOnUnavailable() },
            context.mainExecutor,
        )
        controller.bindToLifecycle(owner)
        onDispose {
            controller.unbind()
            analyzer.shutdown()
        }
    }
    AndroidView(
        factory = { PreviewView(it).apply { this.controller = controller } },
        modifier = modifier,
    )
}

private fun hasBackCamera(controller: CameraController): Boolean = try {
    controller.initializationFuture.get()
    controller.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
} catch (error: ExecutionException) {
    Log.e("CoutoCamera", "The camera could not be opened", error)
    false
}

private fun ImageProxy.readQr(): String? {
    val plane = planes.first()
    val luminance = ByteArray(plane.buffer.remaining()).also(plane.buffer::get)
    return readQr(luminance, plane.rowStride, width, height)
}
