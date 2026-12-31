package io.github.genzju.tronalarm.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.core.app.ActivityCompat
import io.github.genzju.tronalarm.ui.AppSelectChip
import io.github.genzju.tronalarm.util.HyperOsPermissionHelper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import io.github.genzju.tronalarm.ui.theme.AppMotion
import io.github.genzju.tronalarm.ui.theme.AppShapes
import io.github.genzju.tronalarm.ui.theme.AppSpacing
import io.github.genzju.tronalarm.ui.theme.LocalAppAnimationMode
import io.github.genzju.tronalarm.ui.theme.appSubtleBorderColor
import io.github.genzju.tronalarm.ui.theme.modalEntranceEffect
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import java.util.EnumMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 纯原生 Camera2 + TextureView + YUV 零拷贝实时扫码组件：
 * 彻底移除原 CameraX PreviewView (RotationProvider / OrientationEventListener)，
 * 全程 0 陀螺仪 / 0 加速度传感器调用，绝不触发国产系统「获取设备动作与方向」权限请求！
 */
@Composable
fun CameraQrScannerDialog(
    onQrDetected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            val act = context as? Activity
            if (act != null && !ActivityCompat.shouldShowRequestPermissionRationale(act, Manifest.permission.CAMERA)) {
                HyperOsPermissionHelper.openXiaomiPermissionSettings(context)
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = AppShapes.Modal,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, appSubtleBorderColor()),
            tonalElevation = 0.dp,
            shadowElevation = 12.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .modalEntranceEffect()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "对准课堂投影 / 屏幕二维码",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    AppIconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))

                val animMode = LocalAppAnimationMode.current
                AnimatedContent(
                    targetState = hasCameraPermission,
                    transitionSpec = { AppMotion.blockContentTransform(animMode) },
                    label = "cameraPermTransition"
                ) { granted ->
                    if (!granted) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "需要相机权限以实时扫描课堂二维码",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            AppButton(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("授予相机权限")
                            }
                        }
                    } else {
                        val currentOnDetected by rememberUpdatedState(onQrDetected)
                        var hasFlash by remember { mutableStateOf(false) }
                        var maxZoom by remember { mutableFloatStateOf(1f) }
                        var selectedZoom by remember { mutableFloatStateOf(1f) }
                        var torchEnabled by remember { mutableStateOf(false) }
                        val controller = remember {
                            ZeroSensorCamera2Scanner(
                                context = context,
                                onDetected = { currentOnDetected(it) },
                                onCapabilitiesReady = { flashAvail, zoomUpper ->
                                    hasFlash = flashAvail
                                    maxZoom = zoomUpper.coerceAtLeast(1f)
                                }
                            )
                        }

                        DisposableEffect(Unit) {
                            onDispose {
                                controller.stop()
                            }
                        }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(AppSpacing.CollapsibleContentTop)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(340.dp)
                                    .clip(AppShapes.SubCard)
                            ) {
                                AndroidView(
                                    modifier = Modifier.fillMaxSize(),
                                    factory = { ctx ->
                                        TextureView(ctx).apply {
                                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                                override fun onSurfaceTextureAvailable(
                                                    surface: SurfaceTexture,
                                                    width: Int,
                                                    height: Int
                                                ) {
                                                    controller.start(surface)
                                                }

                                                override fun onSurfaceTextureSizeChanged(
                                                    surface: SurfaceTexture,
                                                    width: Int,
                                                    height: Int
                                                ) = Unit

                                                override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                                    controller.stop()
                                                    return true
                                                }

                                                override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                                            }
                                        }
                                    }
                                )
                                QrScannerViewfinderOverlay(
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            // 快捷变焦档位（1x / 2x / 3x）+ 手电筒开关（纯 Camera2 原生控制，零传感器权限）
                            val zoomSteps = remember(maxZoom) {
                                listOf(1f, 2f, 3f).filter { it <= maxZoom + 0.05f }.ifEmpty { listOf(1f) }
                            }
                            if (zoomSteps.size > 1 || hasFlash) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (zoomSteps.size > 1) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.CompactGap)
                                        ) {
                                            zoomSteps.forEach { z ->
                                                val picked = kotlin.math.abs(selectedZoom - z) < 0.05f
                                                AppSelectChip(
                                                    label = "${z.toInt()}x",
                                                    selected = picked,
                                                    fontSize = 12.sp,
                                                    verticalPadding = 7.dp,
                                                    onClick = {
                                                        selectedZoom = z
                                                        controller.setZoomRatio(z)
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }

                                    if (hasFlash) {
                                        if (torchEnabled) {
                                            AppButton(
                                                onClick = {
                                                    torchEnabled = false
                                                    controller.setTorchEnabled(false)
                                                },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                modifier = Modifier.height(34.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.FlashOn,
                                                    contentDescription = "关闭手电筒",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("关灯", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        } else {
                                            AppOutlinedButton(
                                                onClick = {
                                                    torchEnabled = true
                                                    controller.setTorchEnabled(true)
                                                },
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                modifier = Modifier.height(34.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.FlashOff,
                                                    contentDescription = "开启手电筒",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("补光", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QrScannerViewfinderOverlay(
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val boxSide = minOf(size.width, size.height) * 0.68f
        val left = (size.width - boxSide) * 0.5f
        val top = (size.height - boxSide) * 0.5f
        val right = left + boxSide
        val bottom = top + boxSide
        val cornerLen = 24.dp.toPx()
        val strokePx = 3.dp.toPx()
        val bracketColor = Color.White.copy(alpha = 0.92f)

        // 四角简洁取景准星
        drawLine(bracketColor, Offset(left, top + cornerLen), Offset(left, top), strokePx, StrokeCap.Round)
        drawLine(bracketColor, Offset(left, top), Offset(left + cornerLen, top), strokePx, StrokeCap.Round)
        drawLine(bracketColor, Offset(right - cornerLen, top), Offset(right, top), strokePx, StrokeCap.Round)
        drawLine(bracketColor, Offset(right, top), Offset(right, top + cornerLen), strokePx, StrokeCap.Round)
        drawLine(bracketColor, Offset(left, bottom - cornerLen), Offset(left, bottom), strokePx, StrokeCap.Round)
        drawLine(bracketColor, Offset(left, bottom), Offset(left + cornerLen, bottom), strokePx, StrokeCap.Round)
        drawLine(bracketColor, Offset(right - cornerLen, bottom), Offset(right, bottom), strokePx, StrokeCap.Round)
        drawLine(bracketColor, Offset(right, bottom), Offset(right, bottom - cornerLen), strokePx, StrokeCap.Round)
    }
}

private class ZeroSensorCamera2Scanner(
    private val context: Context,
    private val onDetected: (String) -> Unit,
    private val onCapabilitiesReady: (hasFlash: Boolean, maxZoom: Float) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cameraLock = Any()
    private val detectedOnce = AtomicBoolean(false)
    private val decodingFrame = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)

    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var sensorActiveRect: Rect? = null
    private var hasFlashUnit: Boolean = false
    private var minZoomRatio: Float = 1f
    private var maxZoomRatio: Float = 1f
    private var currentZoomRatio: Float = 1f
    private var torchEnabled: Boolean = false
    private var reusableYBytes = ByteArray(0)
    private var frameCounter = 0

    private val zxingReader = MultiFormatReader().apply {
        val hints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
            put(DecodeHintType.POSSIBLE_FORMATS, listOf(BarcodeFormat.QR_CODE))
            put(DecodeHintType.TRY_HARDER, true)
            put(DecodeHintType.CHARACTER_SET, "UTF-8")
        }
        setHints(hints)
    }

    private fun tryDecodeLuminance(source: LuminanceSource, tryHistogram: Boolean): String? {
        try {
            val txt = zxingReader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
            if (!txt.isNullOrBlank()) return txt
        } catch (_: Exception) {
            zxingReader.reset()
        }
        if (tryHistogram) {
            try {
                val txt = zxingReader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))).text
                if (!txt.isNullOrBlank()) return txt
            } catch (_: Exception) {
                zxingReader.reset()
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    fun start(surfaceTexture: SurfaceTexture) {
        val handler: Handler
        synchronized(cameraLock) {
            if (bgThread != null) return
            stopped.set(false)
            val thread = HandlerThread("ZjuZeroSensorQrCamera").also { it.start() }
            handler = Handler(thread.looper)
            bgThread = thread
            bgHandler = handler
        }

        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val backCamId = cm.cameraIdList.firstOrNull { id ->
                val facing = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
                facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.firstOrNull() ?: return

            val chars = cm.getCameraCharacteristics(backCamId)
            val flashAvailable = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            val (minZ, maxZ) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val range = chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                (range?.lower ?: 1f).coerceAtLeast(1f) to (range?.upper ?: 1f).coerceAtLeast(1f)
            } else {
                1f to (chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f).coerceAtLeast(1f)
            }
            synchronized(cameraLock) {
                hasFlashUnit = flashAvailable
                sensorActiveRect = activeArray
                minZoomRatio = minZ
                maxZoomRatio = maxZ
            }
            mainHandler.post { onCapabilitiesReady(flashAvailable, maxZ) }

            val chosenSize = runCatching {
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
                sizes
                    .filter { it.width in 640..1920 && it.height in 480..1080 }
                    .minByOrNull { kotlin.math.abs(it.width - 1280) + kotlin.math.abs(it.height - 720) }
            }.getOrNull()
            val previewW = chosenSize?.width ?: 1280
            val previewH = chosenSize?.height ?: 720

            surfaceTexture.setDefaultBufferSize(previewW, previewH)
            val pSurface = Surface(surfaceTexture)
            val reader = ImageReader.newInstance(previewW, previewH, ImageFormat.YUV_420_888, 2)
            synchronized(cameraLock) {
                if (stopped.get()) {
                    runCatching { reader.close() }
                    runCatching { pSurface.release() }
                    return
                }
                previewSurface = pSurface
                imageReader = reader
            }

            reader.setOnImageAvailableListener({ ir ->
                val image = runCatching { ir.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                if (stopped.get() || detectedOnce.get() || !decodingFrame.compareAndSet(false, true)) {
                    runCatching { image.close() }
                    return@setOnImageAvailableListener
                }
                try {
                    val yPlane = image.planes[0]
                    val buffer = yPlane.buffer
                    val rowStride = yPlane.rowStride
                    val w = image.width
                    val h = image.height
                    val requiredSize = rowStride * h
                    if (reusableYBytes.size < requiredSize) {
                        reusableYBytes = ByteArray(requiredSize)
                    }
                    val copyLen = minOf(buffer.remaining(), requiredSize)
                    buffer.get(reusableYBytes, 0, copyLen)
                    val curFrame = ++frameCounter
                    val clampedW = w.coerceAtMost(rowStride)

                    // 优先扫描中心 68% ROI（像素量减少一半、对焦更快，兼容投影强光直方图二值化及深色反色码）
                    val roiW = (clampedW * 0.68f).toInt().coerceAtLeast(160).coerceAtMost(clampedW)
                    val roiH = (h * 0.68f).toInt().coerceAtLeast(160).coerceAtMost(h)
                    val centerSource = PlanarYUVLuminanceSource(
                        reusableYBytes,
                        rowStride,
                        h,
                        (clampedW - roiW) / 2,
                        (h - roiH) / 2,
                        roiW,
                        roiH,
                        false
                    )
                    var decoded = tryDecodeLuminance(centerSource, tryHistogram = true)
                    if (decoded == null) {
                        val fullSource = PlanarYUVLuminanceSource(
                            reusableYBytes,
                            rowStride,
                            h,
                            0,
                            0,
                            clampedW,
                            h,
                            false
                        )
                        decoded = tryDecodeLuminance(fullSource, tryHistogram = curFrame % 2 == 0)
                        if (decoded == null && curFrame % 2 == 0) {
                            decoded = tryDecodeLuminance(centerSource.invert(), tryHistogram = false)
                        }
                    }

                    if (!decoded.isNullOrBlank() && detectedOnce.compareAndSet(false, true)) {
                        mainHandler.post { onDetected(decoded) }
                    }
                } catch (_: Exception) {
                } finally {
                    runCatching { image.close() }
                    decodingFrame.set(false)
                }
            }, handler)

            cm.openCamera(backCamId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    val shouldStart = synchronized(cameraLock) {
                        if (stopped.get()) {
                            false
                        } else {
                            cameraDevice = camera
                            true
                        }
                    }
                    if (!shouldStart) {
                        runCatching { camera.close() }
                        return
                    }
                    createPreviewSession(camera, pSurface, reader.surface, handler)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    synchronized(cameraLock) {
                        if (cameraDevice === camera) cameraDevice = null
                    }
                    runCatching { camera.close() }
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    synchronized(cameraLock) {
                        if (cameraDevice === camera) cameraDevice = null
                    }
                    runCatching { camera.close() }
                }
            }, handler)
        } catch (_: Exception) {
            stop()
        }
    }

    fun setZoomRatio(zoom: Float) {
        val handler: Handler
        synchronized(cameraLock) {
            currentZoomRatio = zoom.coerceIn(minZoomRatio, maxZoomRatio)
            handler = bgHandler ?: return
        }
        handler.post { applyRepeatingRequestSafely() }
    }

    fun setTorchEnabled(enabled: Boolean) {
        val handler: Handler
        synchronized(cameraLock) {
            torchEnabled = enabled && hasFlashUnit
            handler = bgHandler ?: return
        }
        handler.post { applyRepeatingRequestSafely() }
    }

    private fun buildConfiguredCaptureRequest(
        camera: CameraDevice,
        pSurface: Surface,
        readerSurface: Surface,
        zoom: Float,
        torch: Boolean,
        flashAvailable: Boolean,
        activeRect: Rect?
    ): CaptureRequest {
        val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(pSurface)
            addTarget(readerSurface)
            set(
                CaptureRequest.CONTROL_AF_MODE,
                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            )
            if (flashAvailable) {
                set(
                    CaptureRequest.FLASH_MODE,
                    if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom.coerceIn(minZoomRatio, maxZoomRatio))
            } else if (activeRect != null) {
                val cropRect = if (zoom > 1.01f) {
                    val cropW = (activeRect.width() / zoom).toInt().coerceAtLeast(1)
                    val cropH = (activeRect.height() / zoom).toInt().coerceAtLeast(1)
                    val left = ((activeRect.width() - cropW) / 2).coerceAtLeast(0)
                    val top = ((activeRect.height() - cropH) / 2).coerceAtLeast(0)
                    Rect(left, top, left + cropW, top + cropH)
                } else {
                    activeRect
                }
                set(CaptureRequest.SCALER_CROP_REGION, cropRect)
            }
        }
        return builder.build()
    }

    private fun applyRepeatingRequestSafely() {
        val camera: CameraDevice
        val session: CameraCaptureSession
        val pSurface: Surface
        val rSurface: Surface
        val handler: Handler
        val zoom: Float
        val torch: Boolean
        val flashAvail: Boolean
        val activeRect: Rect?
        synchronized(cameraLock) {
            if (stopped.get()) return
            camera = cameraDevice ?: return
            session = captureSession ?: return
            pSurface = previewSurface ?: return
            rSurface = imageReader?.surface ?: return
            handler = bgHandler ?: return
            zoom = currentZoomRatio
            torch = torchEnabled
            flashAvail = hasFlashUnit
            activeRect = sensorActiveRect
        }
        runCatching {
            val req = buildConfiguredCaptureRequest(
                camera = camera,
                pSurface = pSurface,
                readerSurface = rSurface,
                zoom = zoom,
                torch = torch,
                flashAvailable = flashAvail,
                activeRect = activeRect
            )
            session.setRepeatingRequest(req, null, handler)
        }
    }

    private fun createPreviewSession(
        camera: CameraDevice,
        pSurface: Surface,
        readerSurface: Surface,
        handler: Handler
    ) {
        try {
            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(pSurface, readerSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        val active = synchronized(cameraLock) {
                            if (stopped.get() || cameraDevice == null) {
                                false
                            } else {
                                captureSession = session
                                true
                            }
                        }
                        if (!active) {
                            runCatching { session.close() }
                            return
                        }
                        applyRepeatingRequestSafely()
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) = Unit
                },
                handler
            )
        } catch (_: Exception) {
        }
    }

    fun stop() {
        val sessionToClose: CameraCaptureSession?
        val camToClose: CameraDevice?
        val readerToClose: ImageReader?
        val surfaceToRelease: Surface?
        val threadToQuit: HandlerThread?
        synchronized(cameraLock) {
            stopped.set(true)
            torchEnabled = false
            sessionToClose = captureSession
            captureSession = null
            camToClose = cameraDevice
            cameraDevice = null
            readerToClose = imageReader
            imageReader = null
            surfaceToRelease = previewSurface
            previewSurface = null
            threadToQuit = bgThread
            bgThread = null
            bgHandler = null
        }
        runCatching { sessionToClose?.close() }
        runCatching { camToClose?.close() }
        runCatching { readerToClose?.close() }
        runCatching { surfaceToRelease?.release() }
        runCatching { threadToQuit?.quitSafely() }
    }
}
