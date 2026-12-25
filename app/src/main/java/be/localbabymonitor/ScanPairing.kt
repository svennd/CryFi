package be.localbabymonitor

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay

@Composable
internal fun ScanPairing(activity: MainActivity, refused: () -> Unit, pair: (String) -> Unit) {
    var scanning by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (activity.needed(Role.PARENT).isNotEmpty()) refused()
        else if (activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanning = true
        else error = R.string.scan_denied
    }
    Action(R.string.scan_qr) {
        error = 0
        val missing = activity.needed(Role.PARENT) + listOf(Manifest.permission.CAMERA).filter {
            activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) scanning = true else permission.launch(missing.toTypedArray())
    }
    if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
    if (error == R.string.scan_denied) Action(R.string.settings) {
        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${activity.packageName}".toUri()))
    }
    if (!scanning) return

    var image by remember { mutableStateOf<Bitmap?>(null) }
    var rotation by remember { mutableFloatStateOf(0f) }
    var invalid by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit, lifecycleOwner = activity) {
        val camera = PairingCamera(activity, { frame, angle ->
            image = frame
            rotation = angle
        }, { invalid = true }, { code ->
            if (scanning && activity.lifecycle.currentState == Lifecycle.State.RESUMED) {
                scanning = false
                if (code == null) error = R.string.scan_failed else pair(code)
            }
        })
        camera.start()
        onPauseOrDispose {
            scanning = false
            camera.close()
            image = null
        }
    }
    LaunchedEffect(Unit) {
        delay(60000)
        if (scanning) {
            scanning = false
            error = R.string.scan_timeout
        }
    }
    Dialog(onDismissRequest = { scanning = false },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.scan_qr), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(if (invalid) R.string.scan_invalid else R.string.scan_help))
                val current = image
                if (current == null) CircularProgressIndicator()
                else Image(current.asImageBitmap(), null, Modifier.fillMaxWidth().aspectRatio(1f).rotate(rotation))
                Action(R.string.cancel) { scanning = false }
            }
        }
    }
}

private class PairingCamera(
    private val activity: MainActivity,
    private val preview: (Bitmap, Float) -> Unit,
    private val invalid: () -> Unit,
    private val result: (String?) -> Unit
) : CameraDevice.StateCallback() {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("pairing-qr").apply { start() }
    private val worker = Handler(thread.looper)
    private var device: CameraDevice? = null
    private var reader: ImageReader? = null
    private var closed = false
    private var lastFrame = 0L

    @Suppress("DEPRECATION")
    fun start() {
        try {
            val manager = activity.getSystemService(CameraManager::class.java)
            val id = manager.cameraIdList.first {
                manager.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK
            }
            val info = manager.getCameraCharacteristics(id)
            val format = ImageFormat.YUV_420_888
            val sizes = requireNotNull(info[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]).getOutputSizes(format)
            val size = sizes.filter { maxOf(it.width, it.height) <= 1280 }
                .minBy { kotlin.math.abs(minOf(it.width, it.height) - 720) }
            val angle = ((info[CameraCharacteristics.SENSOR_ORIENTATION] ?: 0) -
                activity.windowManager.defaultDisplay.rotation * 90 + 360) % 360
            reader = ImageReader.newInstance(size.width, size.height, format, 2).apply {
                setOnImageAvailableListener({ source -> decode(source, angle.toFloat()) }, worker)
            }
            if (activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                finish(null)
                return
            }
            manager.openCamera(id, this, main)
        } catch (_: Exception) { finish(null) }
    }

    private fun decode(source: ImageReader, angle: Float) {
        try {
            val pixels = source.acquireLatestImage()?.use { frame ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastFrame < 100) return
                lastFrame = now
                val y = frame.planes[0]
                squareLuma(y.buffer, frame.width, frame.height, y.rowStride)
            } ?: return
            val side = minOf(source.width, source.height)
            val code = try { readPairingQr(pixels, side) } catch (_: IllegalArgumentException) {
                main.post { if (!closed) invalid() }
                null
            }
            if (code != null) {
                main.post { finish(code) }
                return
            }
            val dim = side / 2
            val colors = IntArray(dim * dim) { i ->
                val gray = pixels[(i / dim * side + i % dim) * 2].toInt() and 255
                0xff000000.toInt() or (gray * 0x010101)
            }
            val bitmap = Bitmap.createBitmap(colors, dim, dim, Bitmap.Config.ARGB_8888)
            main.post { if (!closed) preview(bitmap, angle) }
        } catch (_: Exception) { main.post { finish(null) } }
    }

    @Suppress("DEPRECATION")
    override fun onOpened(camera: CameraDevice) {
        if (closed) { camera.close(); return }
        device = camera
        try {
            val surface = requireNotNull(reader).surface
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
            }.build()
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (closed) { session.close(); return }
                    try { session.setRepeatingRequest(request, null, main) }
                    catch (_: Exception) { finish(null) }
                }
                override fun onConfigureFailed(session: CameraCaptureSession) = finish(null)
            }, main)
        } catch (_: Exception) { finish(null) }
    }

    override fun onDisconnected(camera: CameraDevice) { camera.close(); finish(null) }
    override fun onError(camera: CameraDevice, error: Int) { camera.close(); finish(null) }

    private fun finish(code: String?) {
        if (closed) return
        close()
        result(code)
    }

    fun close() {
        if (closed) return
        closed = true
        device?.close()
        val source = reader
        source?.setOnImageAvailableListener(null, null)
        worker.post { source?.close(); thread.quitSafely() }
    }
}
