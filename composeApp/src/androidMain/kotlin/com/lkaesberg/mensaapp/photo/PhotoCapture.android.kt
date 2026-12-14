package com.lkaesberg.mensaapp.photo

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lkaesberg.mensaapp.i18n.LocalStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.min

actual val photoCaptureSupported: Boolean = true

@Composable
actual fun PhotoCapture(
    onCaptured: (ByteArray) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(context.hasCameraPermission()) }
    var denials by remember { mutableStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        if (!it) denials++
    }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    CameraChrome(onCancel = onCancel, modifier = modifier) {
        if (granted) {
            CameraWithGuide(onCaptured)
        } else if (denials > 0) {
            CameraMessage(
                text = LocalStrings.current.photoCameraNeeded,
                action = LocalStrings.current.photoAllowCamera,
                onAction = {
                    // After a second "no" Android stops asking; only the app's settings page can grant it.
                    if (denials < 2) launcher.launch(Manifest.permission.CAMERA)
                    else context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
            )
        }
    }
    // Back from the settings page with the permission granted.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !granted) granted = context.hasCameraPermission()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

private fun Context.hasCameraPermission() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

@Composable
private fun CameraWithGuide(onCaptured: (ByteArray) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val s = LocalStrings.current
    val scope = rememberCoroutineScope()
    var cameraFailed by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    val tilt = rememberScreenTilt()

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        }
    }
    DisposableEffect(lifecycleOwner) {
        try {
            controller.bindToLifecycle(lifecycleOwner)
        } catch (e: Throwable) {
            println("Camera bind failed: ${e.message}")
            cameraFailed = true
        }
        onDispose { controller.unbind() }
    }

    if (cameraFailed) {
        CameraMessage(s.photoCameraUnavailable, action = null, onAction = {})
        return
    }

    CaptureLayout(
        tilt = tilt,
        capturing = capturing,
        onShutter = {
            capturing = true
            controller.takePicture(
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        scope.launch {
                            val jpeg = try {
                                withContext(Dispatchers.Default) { image.toUploadJpeg() }
                            } catch (e: Throwable) {
                                println("Photo processing failed: ${e.message}")
                                null
                            } finally {
                                image.close()
                            }
                            capturing = false
                            if (jpeg != null) onCaptured(jpeg)
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        println("Capture failed: ${exception.message}")
                        capturing = false
                    }
                },
            )
        },
    ) {
        // FILL_CENTER in the square: what's inside it is exactly the centre
        // square that toUploadJpeg() keeps.
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    // TextureView: a SurfaceView ignores clipping and spills
                    // past the square, so the shot wouldn't match the preview.
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    this.controller = controller
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * Upright, centre square, long edge ≤ [CAPTURE_MAX_EDGE], JPEG. Cropping the
 * centre square before rotating keeps the same region, and works whether or
 * not CameraX already cropped the buffer to the square preview.
 * Bitmap.compress writes no EXIF, so nothing but pixels leaves the phone.
 */
private fun ImageProxy.toUploadJpeg(): ByteArray {
    val src = toBitmap()
    val side = min(src.width, src.height)
    val scale = min(1f, CAPTURE_MAX_EDGE.toFloat() / side)
    val matrix = Matrix().apply {
        postRotate(imageInfo.rotationDegrees.toFloat())
        postScale(scale, scale)
    }
    val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side, matrix, true)
    return ByteArrayOutputStream().use { out ->
        square.compress(Bitmap.CompressFormat.JPEG, CAPTURE_JPEG_QUALITY, out)
        out.toByteArray()
    }
}

/**
 * Downhill direction across the screen in g (see [ShotGuide]), smoothed.
 * Null on devices without a gravity or acceleration sensor.
 */
@Composable
private fun rememberScreenTilt(): Offset? {
    val context = LocalContext.current
    var tilt by remember { mutableStateOf<Offset?>(null) }
    DisposableEffect(Unit) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                // The sensor reports the reaction to gravity in device axes
                // (x right, y up). Downhill on screen (y down) is (-x, +y).
                val g = SensorManager.GRAVITY_EARTH
                val raw = Offset(-event.values[0] / g, event.values[1] / g)
                val prev = tilt
                tilt = if (prev == null) raw else prev + (raw - prev) * 0.2f
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (manager != null && sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager?.unregisterListener(listener) }
    }
    return tilt
}
