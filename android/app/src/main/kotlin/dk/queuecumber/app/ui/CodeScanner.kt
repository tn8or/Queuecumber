// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import dk.queuecumber.app.R
import dk.queuecumber.app.sync.QrCode
import java.util.concurrent.Executors

/**
 * The camera over the whole screen, until it sees a QR code. Asks for the
 * camera when it opens. Pictures are read on the phone and never kept.
 */
@Composable
internal fun CodeScanner(onCode: (String) -> Unit, onNoCamera: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) allowed = true else onNoCamera()
    }
    LaunchedEffect(Unit) { if (!allowed) permission.launch(Manifest.permission.CAMERA) }
    if (!allowed) return

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("codeScanner")) {
            CameraPreview(onCode, onNoCamera)
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).safeDrawingPadding().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.sync_scan_text), color = Color.White)
                TextButton(onClick = onClose) { Text(stringResource(R.string.cancel), color = Color.White) }
            }
        }
    }
}

@Composable
private fun CameraPreview(onCode: (String) -> Unit, onNoCamera: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val found by rememberUpdatedState(onCode)
    val failed by rememberUpdatedState(onNoCamera)
    val controller = remember { LifecycleCameraController(context) }
    DisposableEffect(controller, lifecycle) {
        val main = ContextCompat.getMainExecutor(context)
        val reading = Executors.newSingleThreadExecutor()
        var done = false
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
        controller.setImageAnalysisAnalyzer(reading) { image ->
            val text = image.use(::readCode) ?: return@setImageAnalysisAnalyzer
            main.execute {
                // Pictures already on their way may show the code again.
                if (!done) {
                    done = true
                    found(text)
                }
            }
        }
        controller.initializationFuture.addListener({
            if (done) return@addListener
            val started = runCatching {
                controller.cameraSelector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA).first(controller::hasCamera)
                controller.bindToLifecycle(lifecycle)
            }
            if (started.isFailure) failed()
        }, main)
        onDispose {
            done = true
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            reading.shutdown()
        }
    }
    AndroidView(factory = { PreviewView(it).apply { this.controller = controller } }, modifier = Modifier.fillMaxSize())
}

/** The first plane of a camera picture (YUV) is its grey values, all a QR code needs. */
private fun readCode(image: ImageProxy): String? {
    val plane = image.planes[0]
    val bytes = ByteArray(plane.buffer.remaining()).also(plane.buffer::get)
    // The last row may come without its padding.
    val whole = if (bytes.size < plane.rowStride * image.height) bytes.copyOf(plane.rowStride * image.height) else bytes
    return QrCode.read(whole, plane.rowStride, image.width, image.height)
}
