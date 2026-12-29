package io.github.genzju.tronalarm.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import io.github.genzju.tronalarm.util.GeoCoordinateMath
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * 原生 Android LocationManager 单次教室 GPS 坐标采集助手（不调用任何陀螺仪或方向传感器）
 * - 并行监听 GPS_PROVIDER 与 NETWORK_PROVIDER，首个有效定位即刻返回，显著缩短室内首次采集耗时；
 * - Android 原生 GPS 返回 WGS-84，中国大陆区域自动转换为与学在浙大雷达/高德地图一致的 GCJ-02 坐标。
 */
object LocationCaptureHelper {

    @SuppressLint("MissingPermission")
    suspend fun captureCurrentLocation(context: Context): Result<Pair<Double, Double>> {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return Result.failure(IllegalStateException("无法访问系统定位服务"))

        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }

        if (providers.isEmpty()) {
            return Result.failure(IllegalStateException("手机系统定位开关未开启，请先打开 GPS"))
        }

        val now = System.currentTimeMillis()
        val recentCached = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { isValidLocation(it) && it.time > 0L && (now - it.time) in 0L..120_000L }
            .minByOrNull { it.accuracy }

        if (recentCached != null) {
            val (gcjLat, gcjLng) = GeoCoordinateMath.wgs84ToGcj02(recentCached.latitude, recentCached.longitude)
            return Result.success(round6(gcjLat) to round6(gcjLng))
        }

        val activeProviders = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        ).filter { it in providers }.ifEmpty { listOf(providers.first()) }

        // 并行注册 GPS 与网络定位监听，首个有效结果即刻胜出返回（大幅加速室内首次定位）
        val freshLocation: Location? = withTimeoutOrNull(4_500L) {
            suspendCancellableCoroutine { cont ->
                val finished = AtomicBoolean(false)
                val listenerLock = Any()
                val listeners = mutableListOf<LocationListener>()

                fun cleanup() {
                    val snapshot = synchronized(listenerLock) {
                        val copy = listeners.toList()
                        listeners.clear()
                        copy
                    }
                    snapshot.forEach { l -> runCatching { lm.removeUpdates(l) } }
                }

                var registeredCount = 0
                activeProviders.forEach { provider ->
                    if (finished.get()) return@forEach
                    val listener = object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            if (!isValidLocation(location)) return
                            if (finished.compareAndSet(false, true)) {
                                cleanup()
                                if (cont.isActive) cont.resume(location)
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                        override fun onProviderEnabled(provider: String) = Unit
                        override fun onProviderDisabled(provider: String) = Unit
                    }
                    try {
                        lm.requestLocationUpdates(
                            provider,
                            0L,
                            0f,
                            listener,
                            Looper.getMainLooper()
                        )
                        val shouldRemoveImmediately = synchronized(listenerLock) {
                            if (finished.get()) {
                                true
                            } else {
                                listeners.add(listener)
                                false
                            }
                        }
                        if (shouldRemoveImmediately) {
                            runCatching { lm.removeUpdates(listener) }
                        } else {
                            registeredCount++
                        }
                    } catch (_: Exception) {
                    }
                }

                if (registeredCount == 0 && !finished.get()) {
                    if (finished.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(null)
                    }
                } else {
                    cont.invokeOnCancellation {
                        finished.set(true)
                        cleanup()
                    }
                }
            }
        }

        val fallback = freshLocation?.takeIf { isValidLocation(it) }
            ?: providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .filter { isValidLocation(it) }
                .maxByOrNull { it.time }

        return if (fallback != null) {
            val (gcjLat, gcjLng) = GeoCoordinateMath.wgs84ToGcj02(fallback.latitude, fallback.longitude)
            Result.success(round6(gcjLat) to round6(gcjLng))
        } else {
            Result.failure(IllegalStateException("定位超时，请靠近窗边或直接使用内置紫金港/玉泉坐标"))
        }
    }

    private fun isValidLocation(loc: Location?): Boolean {
        if (loc == null) return false
        val lat = loc.latitude
        val lng = loc.longitude
        return lat.isFinite() &&
            lng.isFinite() &&
            lat in -90.0..90.0 &&
            lng in -180.0..180.0 &&
            (abs(lat) > 0.001 || abs(lng) > 0.001)
    }

    private fun round6(v: Double): Double =
        Math.round(v * 1_000_000.0) / 1_000_000.0
}
