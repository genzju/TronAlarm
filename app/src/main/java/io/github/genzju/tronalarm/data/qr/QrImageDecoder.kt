package io.github.genzju.tronalarm.data.qr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.EnumMap

/**
 * 纯离线零外部框架二维码图片识别器（纯 Java ZXing 零分配灰度流水线 + 多尺度/反色/旋转/LUT 锐化引擎）：
 * - 彻底移除 Google ML Kit / Play Services 依赖，避免 GMS 初始化时扫描系统安装包触发小米澎湃OS「获取应用列表」记录；
 * - 使用专用 QRCodeReader + 预构建不可变 Hints，消除 MultiFormatReader 派发与 EnumMap 重复分配；
 * - 实时帧流复用 ThreadLocal 灰度缓冲区（零堆内存抖动），静态照片旋转改用 1 字节灰度矩阵（内存降为 1/4），
 *   直方图拉伸采用 256 项查表 LUT 与 3x3 Unsharp 融合计算（免除约 10MB 中间 IntArray 与百万次整除）。
 */
object QrImageDecoder {

    private val QR_DECODE_HINTS: Map<DecodeHintType, Any> = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
        put(DecodeHintType.POSSIBLE_FORMATS, listOf(BarcodeFormat.QR_CODE))
        put(DecodeHintType.TRY_HARDER, true)
        put(DecodeHintType.CHARACTER_SET, "UTF-8")
    }

    private val FAST_READER_LOCAL = object : ThreadLocal<QRCodeReader>() {
        override fun initialValue(): QRCodeReader = QRCodeReader()
    }

    private val FAST_LUMA_BUFFER_LOCAL = object : ThreadLocal<ByteArray>() {
        override fun initialValue(): ByteArray = ByteArray(0)
    }

    private val SUB_WINDOW_REGIONS: List<FloatArray> = listOf(
        // 中心双尺度聚焦（教室投屏远拍或手机带边框截图）
        floatArrayOf(0.14f, 0.14f, 0.72f, 0.72f),
        floatArrayOf(0.24f, 0.24f, 0.52f, 0.52f),
        // 上/下半屏与四象限滑窗（微信/钉钉聊天长图）
        floatArrayOf(0f, 0f, 1f, 0.65f),
        floatArrayOf(0f, 0.35f, 1f, 0.65f),
        floatArrayOf(0f, 0f, 0.7f, 0.7f),
        floatArrayOf(0.3f, 0f, 0.7f, 0.7f),
        floatArrayOf(0f, 0.3f, 0.7f, 0.7f),
        floatArrayOf(0.3f, 0.3f, 0.7f, 0.7f),
        // 细粒度角落窗口（智云课堂/小窗截图角落小二维码）
        floatArrayOf(0.52f, 0f, 0.48f, 0.48f),
        floatArrayOf(0f, 0.52f, 0.48f, 0.48f),
        floatArrayOf(0.52f, 0.52f, 0.48f, 0.48f)
    )

    suspend fun decodeFromUri(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val bitmap = loadScaledBitmap(context, uri, maxDimension = 1800)
                    ?: return@withContext Result.failure(IllegalArgumentException("无法读取所选图片"))
                try {
                    decodeBitmapInternal(bitmap)
                } finally {
                    bitmap.recycle()
                }
            } catch (_: OutOfMemoryError) {
                Result.failure(IllegalStateException("图片分辨率过高导致内存不足，请裁剪后重试"))
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun obtainFastLumaBuffer(needed: Int): ByteArray {
        val cur = FAST_LUMA_BUFFER_LOCAL.get()
        if (cur != null && cur.size >= needed) return cur
        val allocated = ByteArray(needed)
        FAST_LUMA_BUFFER_LOCAL.set(allocated)
        return allocated
    }

    /**
     * 将 ARGB 像素批量转为 8-bit 灰度亮度矩阵（与 ZXing RGBLuminanceSource 权重一致：(R + 2G + B) >> 2），
     * 直接写入调用方提供的目标 ByteArray，避免重复分配。
     */
    private fun writeArgbToLuminance(pixels: IntArray, area: Int, outLuma: ByteArray) {
        var i = 0
        while (i < area) {
            val px = pixels[i]
            val r = (px ushr 16) and 0xFF
            val g2 = (px ushr 7) and 0x1FE // 2 * ((px ushr 8) and 0xFF)
            val b = px and 0xFF
            outLuma[i] = ((r + g2 + b) ushr 2).toByte()
            i++
        }
    }

    private fun extractBitmapLuminance(bitmap: Bitmap): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val area = width * height
        val pixels = IntArray(area)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val luma = ByteArray(area)
        writeArgbToLuminance(pixels, area, luma)
        return luma
    }

    private fun decodeBitmapInternal(bitmap: Bitmap): Result<String> {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) {
            return Result.failure(IllegalArgumentException("图片尺寸无效"))
        }

        val reader = QRCodeReader()
        val luma = extractBitmapLuminance(bitmap)
        val baseSource = RawGrayLuminanceSource(width, height, luma)

        // Pass 1: 单次灰度提取原图直扫（正常色 + 反色，零额外 Bitmap 分配）
        tryDecodeSourceBothPolarities(reader, baseSource)?.let { return Result.success(it) }

        // Pass 2: 零拷贝 RawGrayLuminanceSource.crop 多尺度滑窗扫描（免除 11 次 Bitmap 分配）
        if (width >= 240 && height >= 240) {
            for (reg in SUB_WINDOW_REGIONS) {
                val sx = (width * reg[0]).toInt().coerceIn(0, width - 1)
                val sy = (height * reg[1]).toInt().coerceIn(0, height - 1)
                val cw = (width * reg[2]).toInt().coerceAtMost(width - sx)
                val ch = (height * reg[3]).toInt().coerceAtMost(height - sy)
                if (cw < 120 || ch < 120) continue
                val croppedSource = baseSource.crop(sx, sy, cw, ch)
                tryDecodeSourceBothPolarities(reader, croppedSource)?.let { return Result.success(it) }
            }
        }

        // Pass 3: 256 项 LUT 直方图对比度拉伸 + 融合 3x3 Unsharp 锐化（拯救教室泛白投影与轻微失焦照片）
        buildContrastSharpenedSource(luma, width, height)?.let { enhanced ->
            tryDecodeSourceBothPolarities(reader, enhanced)?.let { return Result.success(it) }
            if (width >= 280 && height >= 280) {
                val cw = (width * 0.64f).toInt()
                val ch = (height * 0.64f).toInt()
                val centerEnhanced = enhanced.crop((width - cw) / 2, (height - ch) / 2, cw, ch)
                tryDecodeSourceBothPolarities(reader, centerEnhanced)?.let { return Result.success(it) }
            }
        }

        // Pass 4: 降采样抗摩尔纹 + 1 字节灰度矩阵 90°/270° 旋转重试（内存较 ARGB 旋转降低 75%）
        if (width > 960 || height > 960) {
            val scale = 900f / maxOf(width, height).toFloat()
            val sw = (width * scale).toInt().coerceAtLeast(120)
            val sh = (height * scale).toInt().coerceAtLeast(120)
            val downsampled = Bitmap.createScaledBitmap(bitmap, sw, sh, true)
            try {
                decodeBitmapWithZxing(downsampled, tryRotations = true)?.let {
                    if (it.isNotBlank()) return Result.success(it)
                }
            } finally {
                if (downsampled !== bitmap) downsampled.recycle()
            }
        } else {
            decodeGrayRotations(reader, luma, width, height)?.let { return Result.success(it) }
        }

        return Result.failure(IllegalStateException("未在图片中识别到有效二维码，请确保二维码清晰完整"))
    }

    fun decodeBitmapWithZxing(bitmap: Bitmap, tryRotations: Boolean = false): String? {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return null

        val luma = extractBitmapLuminance(bitmap)
        val baseSource = RawGrayLuminanceSource(width, height, luma)
        val reader = QRCodeReader()

        tryDecodeSourceBothPolarities(reader, baseSource)?.let { return it }
        if (tryRotations) {
            decodeGrayRotations(reader, luma, width, height)?.let { return it }
        }
        return null
    }

    /**
     * 零额外像素/灰度数组分配的帧流快速解码（配合外部复用像素数组 + 内部 ThreadLocal 灰度缓冲区消除 2.5 FPS GC 抖动）。
     */
    fun decodeFastPixels(pixels: IntArray, width: Int, height: Int): String? {
        val area = width * height
        if (width < 48 || height < 48 || pixels.size < area) return null

        val luma = obtainFastLumaBuffer(area)
        writeArgbToLuminance(pixels, area, luma)
        val baseSource = RawGrayLuminanceSource(width, height, luma)
        val reader = FAST_READER_LOCAL.get() ?: QRCodeReader()

        tryDecodeSource(reader, baseSource)?.takeIf { it.isNotBlank() }?.let { return it }

        if (width >= 200 && height >= 200) {
            val cw = (width * 0.74f).toInt()
            val ch = (height * 0.74f).toInt()
            val center = baseSource.crop((width - cw) / 2, (height - ch) / 2, cw, ch)
            tryDecodeSource(reader, center)?.takeIf { it.isNotBlank() }?.let { return it }
        }

        tryDecodeSource(reader, baseSource.invert())?.takeIf { it.isNotBlank() }?.let { return it }
        return null
    }

    /**
     * 稀疏网格像素快速指纹（耗时 < 0.05ms）：
     * 当连续帧画面完全静止且上一帧未检出有效二维码时，直接跳过 ZXing 二值化以显著降低 CPU 功耗。
     */
    fun computeFrameSignature(pixels: IntArray, length: Int): Long {
        if (length <= 0 || pixels.isEmpty()) return 0L
        val safeLen = minOf(length, pixels.size)
        // 强制奇数步长，避免在 512/640/720 等偶数宽度帧上发生垂直列对齐采样盲区
        val rawStep = (safeLen / 512).coerceAtLeast(1)
        val step = if (rawStep > 1 && rawStep % 2 == 0) rawStep + 1 else rawStep
        var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
        var idx = 0
        while (idx < safeLen) {
            // 抹去各通道最低 2 bit 抗 GPU 合成抖动噪点 (0xFFFCFCFC)
            val quantized = pixels[idx] and -0x030304
            hash = (hash xor quantized.toLong()) * 1099511628211L
            idx += step
        }
        return hash
    }

    private fun tryDecodeSourceBothPolarities(reader: QRCodeReader, source: LuminanceSource): String? {
        tryDecodeSource(reader, source)?.takeIf { it.isNotBlank() }?.let { return it }
        tryDecodeSource(reader, source.invert())?.takeIf { it.isNotBlank() }?.let { return it }
        return null
    }

    private fun decodeGrayRotations(reader: QRCodeReader, luma: ByteArray, width: Int, height: Int): String? {
        val rotated90 = rotateGray90(luma, width, height)
        val rot90Source = RawGrayLuminanceSource(height, width, rotated90)
        tryDecodeSourceBothPolarities(reader, rot90Source)?.let { return it }

        val rotated270 = rotateGray270(luma, width, height)
        val rot270Source = RawGrayLuminanceSource(height, width, rotated270)
        tryDecodeSourceBothPolarities(reader, rot270Source)?.let { return it }
        return null
    }

    /**
     * 对亮度矩阵执行 2%~98% 分位 256 项 LUT 查表拉伸 + 融合 3x3 Unsharp Mask 锐化：
     * - 仅执行 256 次整数除法（替代逐像素百万次除法）；
     * - 零 IntArray 中间矩阵分配，仅产出最终 ByteArray(w * h)。
     */
    private fun buildContrastSharpenedSource(raw: ByteArray, w: Int, h: Int): RawGrayLuminanceSource? {
        if (w < 80 || h < 80) return null
        val total = w * h
        if (raw.size < total) return null

        val hist = IntArray(256)
        var i = 0
        while (i < total) {
            hist[raw[i].toInt() and 0xFF]++
            i++
        }
        val lowTarget = (total * 0.02f).toInt()
        val highTarget = (total * 0.98f).toInt()
        var acc = 0
        var pLow = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= lowTarget) {
                pLow = v
                break
            }
        }
        acc = 0
        var pHigh = 255
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= highTarget) {
                pHigh = v
                break
            }
        }
        val span = (pHigh - pLow).coerceAtLeast(16)
        val stretchLut = IntArray(256) { v ->
            (((v - pLow) * 255) / span).coerceIn(0, 255)
        }

        val out = ByteArray(total)
        for (y in 0 until h) {
            val rowOff = y * w
            val upOff = if (y > 0) rowOff - w else rowOff
            val dnOff = if (y + 1 < h) rowOff + w else rowOff
            for (x in 0 until w) {
                val xl = if (x > 0) x - 1 else x
                val xr = if (x + 1 < w) x + 1 else x
                val center = stretchLut[raw[rowOff + x].toInt() and 0xFF]
                val neighborMean = (
                    stretchLut[raw[upOff + x].toInt() and 0xFF] +
                        stretchLut[raw[dnOff + x].toInt() and 0xFF] +
                        stretchLut[raw[rowOff + xl].toInt() and 0xFF] +
                        stretchLut[raw[rowOff + xr].toInt() and 0xFF]
                    ) shr 2
                // Unsharp mask: center + 0.9 * (center - neighborMean)
                val sharp = (center + ((center - neighborMean) * 9) / 10).coerceIn(0, 255)
                out[rowOff + x] = sharp.toByte()
            }
        }
        return RawGrayLuminanceSource(w, h, out)
    }

    private class RawGrayLuminanceSource(
        width: Int,
        height: Int,
        private val luminances: ByteArray,
        private val dataWidth: Int = width,
        private val dataHeight: Int = height,
        private val left: Int = 0,
        private val top: Int = 0
    ) : LuminanceSource(width, height) {
        override fun getRow(y: Int, row: ByteArray?): ByteArray {
            val target = if (row == null || row.size < width) ByteArray(width) else row
            System.arraycopy(luminances, (top + y) * dataWidth + left, target, 0, width)
            return target
        }

        override fun getMatrix(): ByteArray {
            val area = width * height
            if (width == dataWidth && height == dataHeight && left == 0 && top == 0 && luminances.size == area) {
                return luminances
            }
            val matrix = ByteArray(area)
            if (width == dataWidth && left == 0 && top == 0) {
                System.arraycopy(luminances, 0, matrix, 0, area)
            } else {
                for (y in 0 until height) {
                    System.arraycopy(luminances, (top + y) * dataWidth + left, matrix, y * width, width)
                }
            }
            return matrix
        }

        override fun isCropSupported(): Boolean = true

        override fun crop(cropLeft: Int, cropTop: Int, cropWidth: Int, cropHeight: Int): LuminanceSource {
            return RawGrayLuminanceSource(
                width = cropWidth,
                height = cropHeight,
                luminances = luminances,
                dataWidth = dataWidth,
                dataHeight = dataHeight,
                left = left + cropLeft,
                top = top + cropTop
            )
        }
    }

    private fun tryDecodeSource(reader: QRCodeReader, source: LuminanceSource): String? {
        try {
            return reader.decode(BinaryBitmap(HybridBinarizer(source)), QR_DECODE_HINTS).text
        } catch (_: Exception) {
            reader.reset()
        }
        return try {
            reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), QR_DECODE_HINTS).text
        } catch (_: Exception) {
            reader.reset()
            null
        }
    }

    private fun rotateGray90(src: ByteArray, w: Int, h: Int): ByteArray {
        val dst = ByteArray(w * h)
        for (y in 0 until h) {
            val rowOff = y * w
            val dstCol = h - 1 - y
            for (x in 0 until w) {
                dst[x * h + dstCol] = src[rowOff + x]
            }
        }
        return dst
    }

    private fun rotateGray270(src: ByteArray, w: Int, h: Int): ByteArray {
        val dst = ByteArray(w * h)
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                dst[(w - 1 - x) * h + y] = src[rowOff + x]
            }
        }
        return dst
    }

    private fun loadScaledBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        while (boundsOpts.outWidth / sampleSize > maxDimension ||
            boundsOpts.outHeight / sampleSize > maxDimension
        ) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        }
    }
}
