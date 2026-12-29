package io.github.genzju.tronalarm.util

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 高德官方 3D 地图图层模式（矢量标准图 / 卫星影像图）
 */
enum class MapTileSource(
    val displayName: String,
    val usesGcj02: Boolean = true
) {
    GAODE_VECTOR(displayName = "高德地图", usesGcj02 = true),
    GAODE_SATELLITE(displayName = "高德卫星", usesGcj02 = true);

    fun next(): MapTileSource {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

/**
 * 坐标系转换（WGS-84 <-> GCJ-02 精确双向纠偏）工具
 *
 * - 学在浙大雷达定位签到、高德 3D 地图 SDK 与内置教学楼预设均使用国内高德 GCJ-02 火星坐标系；
 * - Android 原生 GPS（LocationManager）使用国际标准 WGS-84 坐标系，采集后自动换算为 GCJ-02，
 *   确保手机定位点、官方地图底图与教学楼预设 1:1 零偏移重合。
 */
object GeoCoordinateMath {

    private const val EARTH_AXIS_A = 6378245.0
    private const val EARTH_EE = 0.00669342162296594323

    const val MIN_CAMERA_ZOOM = 11.0
    const val MAX_CAMERA_ZOOM = 19.0

    fun isOutOfChina(lat: Double, lng: Double): Boolean {
        return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271
    }

    fun isValidCoordinate(lat: Double, lng: Double): Boolean {
        return lat.isFinite() &&
            lng.isFinite() &&
            lat in -85.0..85.0 &&
            lng in -180.0..180.0 &&
            (abs(lat) > 0.001 || abs(lng) > 0.001)
    }

    fun round6(value: Double): Double = (value * 1_000_000.0).roundToLong() / 1_000_000.0

    /**
     * WGS-84 -> GCJ-02 火星坐标加密偏移（供 Android 原生 GPS 采集转回学在浙大雷达坐标）
     */
    fun wgs84ToGcj02(wgsLat: Double, wgsLng: Double): Pair<Double, Double> {
        if (isOutOfChina(wgsLat, wgsLng)) return wgsLat to wgsLng
        val (dLat, dLng) = gcj02Delta(wgsLat, wgsLng)
        return (wgsLat + dLat) to (wgsLng + dLng)
    }

    private fun gcj02Delta(lat: Double, lng: Double): Pair<Double, Double> {
        var dLat = transformLat(lng - 105.0, lat - 35.0)
        var dLng = transformLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1.0 - EARTH_EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((EARTH_AXIS_A * (1.0 - EARTH_EE)) / (magic * sqrtMagic) * PI)
        dLng = (dLng * 180.0) / (EARTH_AXIS_A / sqrtMagic * cos(radLat) * PI)
        return dLat to dLng
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
