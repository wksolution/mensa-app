@file:OptIn(ExperimentalForeignApi::class)

package com.lkaesberg.mensaapp.photo

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.viewinterop.UIKitView
import com.lkaesberg.mensaapp.i18n.LocalStrings
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInWideAngleCamera
import platform.AVFoundation.AVCapturePhoto
import platform.AVFoundation.AVCapturePhotoCaptureDelegateProtocol
import platform.AVFoundation.AVCapturePhotoOutput
import platform.AVFoundation.AVCapturePhotoSettings
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPresetPhoto
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.defaultDeviceWithDeviceType
import platform.AVFoundation.fileDataRepresentation
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreMotion.CMMotionManager
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.QuartzCore.CATransaction
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIColor
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIView
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import platform.posix.memcpy
import kotlin.math.min

actual val photoCaptureSupported: Boolean = true

private enum class Access { Unknown, Granted, Denied }

private fun cameraAccess(): Access = when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
    AVAuthorizationStatusAuthorized -> Access.Granted
    AVAuthorizationStatusNotDetermined -> Access.Unknown
    else -> Access.Denied // denied, or restricted by parental controls
}

@Composable
actual fun PhotoCapture(
    onCaptured: (ByteArray) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier,
) {
    val s = LocalStrings.current
    var access by remember { mutableStateOf(cameraAccess()) }
    LaunchedEffect(Unit) {
        if (access == Access.Unknown) {
            AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                dispatch_async(dispatch_get_main_queue()) { access = if (granted) Access.Granted else Access.Denied }
            }
        }
    }
    CameraChrome(onCancel = onCancel, modifier = modifier) {
        when (access) {
            Access.Granted -> CameraWithGuide(onCaptured)
            // iOS asks only once; after a "no" only the app's settings page can
            // grant it (and iOS restarts the app when it changes there).
            Access.Denied -> CameraMessage(s.photoCameraNeeded, s.photoAllowCamera) {
                NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let {
                    UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any>(), completionHandler = null)
                }
            }
            Access.Unknown -> Unit // the system prompt is up
        }
    }
}

@Composable
private fun CameraWithGuide(onCaptured: (ByteArray) -> Unit) {
    val s = LocalStrings.current
    val camera = remember { IosCamera() }
    var capturing by remember { mutableStateOf(false) }
    val tilt = rememberScreenTilt()
    DisposableEffect(camera) {
        camera.start()
        onDispose { camera.stop() }
    }
    if (!camera.ready) {
        // No camera (the simulator) or it couldn't be opened.
        CameraMessage(s.photoCameraUnavailable, action = null, onAction = {})
        return
    }
    CaptureLayout(
        tilt = tilt,
        capturing = capturing,
        onShutter = {
            capturing = true
            camera.capture { jpeg ->
                capturing = false
                if (jpeg != null) onCaptured(jpeg)
            }
        },
    ) {
        UIKitView(factory = { PreviewView(camera.session) }, modifier = Modifier.fillMaxSize())
    }
}

/** The back camera with a photo output. [ready] is false without one. */
private class IosCamera {
    val session = AVCaptureSession()
    private val output = AVCapturePhotoOutput()
    // startRunning blocks, so it runs off the main thread; one serial queue keeps start before stop.
    private val queue = dispatch_queue_create("mensa.camera", null)
    // The photo output only holds its delegate weakly: keep it until the photo is in.
    private var pending: PhotoDelegate? = null
    val ready: Boolean

    init {
        val device = AVCaptureDevice.defaultDeviceWithDeviceType(
            AVCaptureDeviceTypeBuiltInWideAngleCamera, AVMediaTypeVideo, AVCaptureDevicePositionBack,
        )
        val input = device?.let { AVCaptureDeviceInput.deviceInputWithDevice(it, null) }
        session.sessionPreset = AVCaptureSessionPresetPhoto
        ready = input != null && session.canAddInput(input) && session.canAddOutput(output)
        if (ready) {
            session.addInput(input!!)
            session.addOutput(output)
        }
    }

    fun start() {
        if (ready) dispatch_async(queue) { session.startRunning() }
    }

    fun stop() {
        dispatch_async(queue) { if (session.running) session.stopRunning() }
    }

    /** [done] gets the upload JPEG on the main thread, or null when the shot failed. */
    fun capture(done: (ByteArray?) -> Unit) {
        val delegate = PhotoDelegate { jpeg ->
            dispatch_async(dispatch_get_main_queue()) {
                pending = null
                done(jpeg)
            }
        }
        pending = delegate
        output.capturePhotoWithSettings(AVCapturePhotoSettings.photoSettings(), delegate)
    }
}

private class PhotoDelegate(private val done: (ByteArray?) -> Unit) : NSObject(), AVCapturePhotoCaptureDelegateProtocol {
    override fun captureOutput(output: AVCapturePhotoOutput, didFinishProcessingPhoto: AVCapturePhoto, error: NSError?) {
        if (error != null) println("Capture failed: ${error.localizedDescription}")
        val image = if (error == null) didFinishProcessingPhoto.fileDataRepresentation()?.let { UIImage(data = it) } else null
        done(image?.toUploadJpeg())
    }
}

/**
 * Upright centre square, long edge ≤ [CAPTURE_MAX_EDGE], JPEG — the same
 * region the square preview shows. Drawing applies the photo's orientation,
 * and the renderer writes no EXIF, so nothing but pixels leaves the phone.
 */
private fun UIImage.toUploadJpeg(): ByteArray? {
    val (w, h) = size.useContents { width to height }
    val side = min(w, h)
    if (side <= 0.0) return null
    val target = min(side, CAPTURE_MAX_EDGE.toDouble())
    val k = target / side
    val format = UIGraphicsImageRendererFormat().apply { scale = 1.0 }
    val renderer = UIGraphicsImageRenderer(size = CGSizeMake(target, target), format = format)
    val data = renderer.JPEGDataWithCompressionQuality(CAPTURE_JPEG_QUALITY / 100.0) { _ ->
        drawInRect(CGRectMake(-(w - side) / 2 * k, -(h - side) / 2 * k, w * k, h * k))
    }
    return data.toByteArray()
}

private fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

/** The camera feed filling the view, centre-cropped like the upload. */
private class PreviewView(session: AVCaptureSession) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private val preview = AVCaptureVideoPreviewLayer(session = session).apply {
        videoGravity = AVLayerVideoGravityResizeAspectFill
    }

    init {
        backgroundColor = UIColor.blackColor
        layer.addSublayer(preview)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true) // no animated jump while Compose sizes the square
        preview.frame = bounds
        CATransaction.commit()
    }
}

/**
 * Downhill direction across the screen in g (see [ShotGuide]), smoothed.
 * CoreMotion's gravity is in device axes with y towards the top edge, so
 * on screen (y down) it is (x, -y). Null without motion data (the simulator).
 */
@Composable
private fun rememberScreenTilt(): Offset? {
    var tilt by remember { mutableStateOf<Offset?>(null) }
    DisposableEffect(Unit) {
        val motion = CMMotionManager()
        if (motion.deviceMotionAvailable) {
            motion.deviceMotionUpdateInterval = 1.0 / 30
            motion.startDeviceMotionUpdatesToQueue(NSOperationQueue.mainQueue) { data, _ ->
                val raw = data?.gravity?.useContents { Offset(x.toFloat(), (-y).toFloat()) }
                if (raw != null) {
                    val prev = tilt
                    tilt = if (prev == null) raw else prev + (raw - prev) * 0.2f
                }
            }
        }
        onDispose { motion.stopDeviceMotionUpdates() }
    }
    return tilt
}
