package io.github.genzju.tronalarm.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.amap.api.maps.AMap
import com.amap.api.maps.AMapOptions
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.MapsInitializer
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.BitmapDescriptor
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.CameraPosition
import com.amap.api.maps.model.Circle
import com.amap.api.maps.model.CircleOptions
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import io.github.genzju.tronalarm.BuildConfig
import io.github.genzju.tronalarm.data.model.AppAnimationMode
import io.github.genzju.tronalarm.data.model.CampusLocationPreset
import io.github.genzju.tronalarm.data.protocol.CoreProtocols
import io.github.genzju.tronalarm.ui.InAppWebViewerActivity
import io.github.genzju.tronalarm.ui.theme.AlarmCrimson
import io.github.genzju.tronalarm.ui.theme.AnimatedInlineState
import io.github.genzju.tronalarm.ui.theme.AppMotion
import io.github.genzju.tronalarm.ui.theme.AppShapes
import io.github.genzju.tronalarm.ui.theme.LocalAppAnimationMode
import io.github.genzju.tronalarm.ui.theme.LocalAppDarkTheme
import io.github.genzju.tronalarm.ui.theme.appSubCardColor
import io.github.genzju.tronalarm.ui.theme.appSubtleBorderColor
import io.github.genzju.tronalarm.ui.theme.modalEntranceEffect
import io.github.genzju.tronalarm.ui.theme.pressBounceClickable
import io.github.genzju.tronalarm.util.AppCacheCleaner
import io.github.genzju.tronalarm.util.GeoCoordinateMath
import io.github.genzju.tronalarm.util.MapTileSource
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private const val AMAP_PRIVACY_POLICY_URL = "https://lbs.amap.com/pages/privacy/"

/**
 * 基于高德官方 3D 地图 SDK（TextureMapView）的合规地图选点弹窗：
 * - 严格遵守高德隐私合规流程：首次进入先向用户展示简明告知，同意后才调用 MapsInitializer.updatePrivacyShow/Agree 并初始化地图；
 * - 原生支持高德矢量标准图与高德卫星影像切换、自带审图号与高德标识、原生 500m 雷达覆盖圈与教学楼标点；
 * - 定位当前位置沿用纯 Android 原生 GPS（LocationCaptureHelper），不引入高德定位与搜索 SDK，保持权限极简洁净。
 */
@Composable
fun MapCoordinatePickerDialog(
    initialLat: Double,
    initialLng: Double,
    campusPresets: List<CampusLocationPreset>,
    privacyAgreed: Boolean,
    onAgreePrivacy: () -> Unit,
    onConfirm: (Double, Double) -> Unit,
    onDismiss: () -> Unit
) {
    if (!privacyAgreed) {
        AmapPrivacyConsentDialog(
            onAgree = onAgreePrivacy,
            onDismiss = onDismiss
        )
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val isDark = LocalAppDarkTheme.current
    val mapAnimMode = LocalAppAnimationMode.current
    val scope = rememberCoroutineScope()

    // 在创建 TextureMapView 之前严格按高德 SDK 规范通知隐私合规状态，并将高德瓦片缓存定向至 cacheDir/amap_cache
    remember(context) {
        runCatching {
            val appCtx = context.applicationContext
            MapsInitializer.updatePrivacyShow(appCtx, true, true)
            MapsInitializer.updatePrivacyAgree(appCtx, true)
            val amapCacheDir = File(appCtx.cacheDir, AppCacheCleaner.AMAP_CACHE_DIR_NAME).apply { mkdirs() }
            MapsInitializer.sdcardDir = amapCacheDir.absolutePath
            MapsInitializer.setTerrainEnable(false)
        }
        true
    }

    val fallbackLat = campusPresets.firstOrNull()?.latitude ?: 30.301426
    val fallbackLng = campusPresets.firstOrNull()?.longitude ?: 120.089781
    val safeInitLat = if (GeoCoordinateMath.isValidCoordinate(initialLat, initialLng)) initialLat else fallbackLat
    val safeInitLng = if (GeoCoordinateMath.isValidCoordinate(initialLat, initialLng)) initialLng else fallbackLng

    var centerGcjLat by remember(safeInitLat, safeInitLng) { mutableDoubleStateOf(safeInitLat) }
    var centerGcjLng by remember(safeInitLat, safeInitLng) { mutableDoubleStateOf(safeInitLng) }
    var zoom by remember { mutableDoubleStateOf(16.0) }
    var mapLayer by remember { mutableStateOf(MapTileSource.GAODE_VECTOR) }
    var showRadarRange by remember { mutableStateOf(true) }
    var deviceLocationGcj by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var locatingDevice by remember { mutableStateOf(false) }
    var locationNotice by remember { mutableStateOf<String?>(null) }

    var aMapRef by remember { mutableStateOf<AMap?>(null) }
    var radarCircleRef by remember { mutableStateOf<Circle?>(null) }
    var myLocationMarkerRef by remember { mutableStateOf<Marker?>(null) }
    val presetMarkersRef = remember { mutableListOf<Marker>() }

    fun moveCameraTo(targetLat: Double, targetLng: Double, targetZoom: Double = zoom) {
        val clampedZoom = targetZoom
            .coerceIn(GeoCoordinateMath.MIN_CAMERA_ZOOM, GeoCoordinateMath.MAX_CAMERA_ZOOM)
            .toFloat()
        val update = CameraUpdateFactory.newLatLngZoom(LatLng(targetLat, targetLng), clampedZoom)
        val map = aMapRef
        if (map != null) {
            if (mapAnimMode == AppAnimationMode.NONE) {
                map.moveCamera(update)
            } else {
                map.animateCamera(update, AppMotion.DURATION_CAMERA_FLY.toLong(), null)
            }
        } else {
            centerGcjLat = targetLat
            centerGcjLng = targetLng
            zoom = clampedZoom.toDouble()
        }
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun fetchCurrentDeviceLocation(moveCamera: Boolean) {
        if (locatingDevice) return
        locatingDevice = true
        locationNotice = null
        scope.launch {
            val res = try {
                LocationCaptureHelper.captureCurrentLocation(context)
            } finally {
                locatingDevice = false
            }
            res.fold(
                onSuccess = { (lat, lng) ->
                    deviceLocationGcj = lat to lng
                    if (moveCamera) {
                        moveCameraTo(lat, lng, 16.5)
                    }
                },
                onFailure = { err ->
                    if (moveCamera) {
                        locationNotice = err.message ?: "无法获取当前位置"
                    }
                }
            )
        }
    }

    val locationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        val granted = res[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            res[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            fetchCurrentDeviceLocation(moveCamera = true)
        } else {
            locationNotice = "未授予定位权限，无法标注当前位置"
        }
    }

    LaunchedEffect(Unit) {
        if (hasLocationPermission()) {
            fetchCurrentDeviceLocation(moveCamera = false)
        }
    }

    // 创建并绑定高德 TextureMapView 生命周期（在 Compose Dialog 内无黑洞穿透与圆角裁剪异常）
    val textureMapView = remember(context) {
        TextureMapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            onCreate(null)
        }
    }

    DisposableEffect(lifecycleOwner, textureMapView) {
        AppCacheCleaner.setAmapDialogActive(true)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> textureMapView.onResume()
                Lifecycle.Event.ON_PAUSE -> textureMapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        textureMapView.onResume()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            presetMarkersRef.forEach { runCatching { it.remove() } }
            presetMarkersRef.clear()
            runCatching { myLocationMarkerRef?.remove() }
            myLocationMarkerRef = null
            runCatching { radarCircleRef?.remove() }
            radarCircleRef = null
            aMapRef = null
            runCatching { textureMapView.onPause() }
            runCatching { textureMapView.onDestroy() }
            AppCacheCleaner.setAmapDialogActive(false)
        }
    }

    // 初始化 AMap 配置、相机监听、500m 雷达圈与校区教学楼参考标点
    LaunchedEffect(textureMapView) {
        val map = textureMapView.map ?: return@LaunchedEffect
        aMapRef = map
        map.mapType = if (mapLayer == MapTileSource.GAODE_SATELLITE) {
            AMap.MAP_TYPE_SATELLITE
        } else {
            AMap.MAP_TYPE_NORMAL
        }
        map.uiSettings.apply {
            isZoomControlsEnabled = false
            isCompassEnabled = false
            isScaleControlsEnabled = true
            isTiltGesturesEnabled = false
            isRotateGesturesEnabled = false
            logoPosition = AMapOptions.LOGO_POSITION_BOTTOM_LEFT
        }
        map.minZoomLevel = GeoCoordinateMath.MIN_CAMERA_ZOOM.toFloat()
        map.maxZoomLevel = GeoCoordinateMath.MAX_CAMERA_ZOOM.toFloat()

        val initTarget = LatLng(safeInitLat, safeInitLng)
        map.moveCamera(CameraUpdateFactory.newLatLngZoom(initTarget, 16.0f))

        radarCircleRef = map.addCircle(
            CircleOptions()
                .center(initTarget)
                .radius(500.0)
                .strokeWidth(with(density) { 1.8.dp.toPx() })
                .strokeColor(0xBD003F88.toInt())
                .fillColor(0x22003F88)
                .visible(showRadarRange)
        )

        map.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
            override fun onCameraChange(position: CameraPosition?) {
                val target = position?.target ?: return
                centerGcjLat = target.latitude
                centerGcjLng = target.longitude
                zoom = position.zoom.toDouble()
                radarCircleRef?.center = target
            }

            override fun onCameraChangeFinish(position: CameraPosition?) {
                val target = position?.target ?: return
                centerGcjLat = target.latitude
                centerGcjLng = target.longitude
                zoom = position.zoom.toDouble()
                radarCircleRef?.center = target
            }
        })
    }

    // 同步图层切换（高德矢量 / 高德卫星）
    LaunchedEffect(aMapRef, mapLayer) {
        val map = aMapRef ?: return@LaunchedEffect
        map.mapType = if (mapLayer == MapTileSource.GAODE_SATELLITE) {
            AMap.MAP_TYPE_SATELLITE
        } else {
            AMap.MAP_TYPE_NORMAL
        }
    }

    // 同步 500m 雷达覆盖圈显隐
    LaunchedEffect(radarCircleRef, showRadarRange) {
        radarCircleRef?.isVisible = showRadarRange
    }

    // 绘制校区教学楼预设参考标点（与官方高德底图 1:1 GCJ-02 对齐）
    LaunchedEffect(aMapRef, campusPresets) {
        val map = aMapRef ?: return@LaunchedEffect
        presetMarkersRef.forEach { runCatching { it.remove() } }
        presetMarkersRef.clear()
        val densityF = density.density
        campusPresets.forEach { preset ->
            val icon = createMapLabelMarkerIcon(
                label = preset.buildingName,
                pillArgb = 0xD8003F88.toInt(),
                dotArgb = 0xFF003F88.toInt(),
                density = densityF
            )
            map.addMarker(
                MarkerOptions()
                    .position(LatLng(preset.latitude, preset.longitude))
                    .icon(icon)
                    .anchor(0.5f, 0.88f)
                    .zIndex(2f)
            )?.let { presetMarkersRef.add(it) }
        }
    }

    // 绘制手机当前真实位置蓝点标点
    LaunchedEffect(aMapRef, deviceLocationGcj) {
        val map = aMapRef ?: return@LaunchedEffect
        runCatching { myLocationMarkerRef?.remove() }
        myLocationMarkerRef = null
        val loc = deviceLocationGcj ?: return@LaunchedEffect
        val icon = createMapLabelMarkerIcon(
            label = "当前位置",
            pillArgb = 0xE61976D2.toInt(),
            dotArgb = 0xFF1976D2.toInt(),
            density = density.density
        )
        myLocationMarkerRef = map.addMarker(
            MarkerOptions()
                .position(LatLng(loc.first, loc.second))
                .icon(icon)
                .anchor(0.5f, 0.88f)
                .zIndex(5f)
        )
    }

    val roundedLat = GeoCoordinateMath.round6(centerGcjLat)
    val roundedLng = GeoCoordinateMath.round6(centerGcjLng)
    val nearestPresetInfo = remember(roundedLat, roundedLng, campusPresets) {
        campusPresets.minByOrNull { preset ->
            CoreProtocols.haversineDistanceMeters(roundedLat, roundedLng, preset.latitude, preset.longitude)
        }?.let { preset ->
            val dist = CoreProtocols.haversineDistanceMeters(roundedLat, roundedLng, preset.latitude, preset.longitude)
            val distText = if (dist >= 1000.0) {
                String.format(Locale.US, "%.1fkm", dist / 1000.0)
            } else {
                "${dist.roundToInt()}m"
            }
            "距 ${preset.fullName} $distText"
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.84f)
                .modalEntranceEffect(),
            shape = AppShapes.Modal,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, appSubtleBorderColor()),
            tonalElevation = 0.dp,
            shadowElevation = 12.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 顶部标题栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "地图选点坐标",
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

                // 校区快捷跳转 + 高德矢量/卫星切换行
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QuickMapChip(
                        label = "紫金港",
                        onClick = { moveCameraTo(30.3025, 120.0865, 15.5) }
                    )
                    QuickMapChip(
                        label = "玉泉",
                        onClick = { moveCameraTo(30.2627, 120.1220, 16.0) }
                    )
                    QuickMapChip(
                        label = "重置",
                        onClick = { moveCameraTo(safeInitLat, safeInitLng, 16.0) }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.pressBounceClickable(
                            scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                            onClick = { mapLayer = mapLayer.next() }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Layers,
                                contentDescription = "切换图层",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            AnimatedInlineState(targetState = mapLayer.displayName) { srcLabel ->
                                Text(
                                    text = srcLabel,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // 官方高德 3D 地图主体（TextureMapView）
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(if (isDark) Color(0xFF1A202A) else Color(0xFFE7ECF2))
                        .clipToBounds()
                ) {
                    AndroidView(
                        factory = { textureMapView },
                        modifier = Modifier.fillMaxSize()
                    )

                    // 中心固定选点准星 + 红点（底部针尖精准对准 AMap 相机中心坐标）
                    Box(
                        modifier = Modifier.align(Alignment.Center),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(Color.White, CircleShape)
                                .padding(1.5.dp)
                                .background(AlarmCrimson, CircleShape)
                        )
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = "中心选点位置",
                            tint = AlarmCrimson,
                            modifier = Modifier
                                .offset(y = (-16).dp)
                                .size(34.dp)
                        )
                    }

                    // 顶部提示胶囊（未配置 Key 或定位权限提示）
                    val bannerPair: Pair<String, Color>? = when {
                        !BuildConfig.HAS_AMAP_API_KEY ->
                            "未配置高德 AppKey（请检查 local.properties）" to AlarmCrimson.copy(alpha = 0.92f)
                        locationNotice != null ->
                            locationNotice!! to Color(0xFFB26A00).copy(alpha = 0.92f)
                        else -> null
                    }
                    var cachedBannerPair by remember { mutableStateOf(bannerPair) }
                    if (bannerPair != null) {
                        cachedBannerPair = bannerPair
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = bannerPair != null,
                        enter = AppMotion.topBannerEnter(mapAnimMode),
                        exit = AppMotion.topBannerExit(mapAnimMode),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 10.dp)
                    ) {
                        val (msg, bg) = bannerPair ?: cachedBannerPair ?: ("" to Color.Transparent)
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = bg,
                            modifier = Modifier.pressBounceClickable(
                                scaleDown = AppMotion.PRESS_SCALE_BUTTON,
                                onClick = { locationNotice = null }
                            )
                        ) {
                            Text(
                                text = msg,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }

                    // 右下角定位、500m 雷达圈与缩放控制面板
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 10.dp, bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            shadowElevation = 3.dp
                        ) {
                            AppIconButton(
                                onClick = {
                                    if (hasLocationPermission()) {
                                        fetchCurrentDeviceLocation(moveCamera = true)
                                    } else {
                                        locationPermLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                if (locatingDevice) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.MyLocation,
                                        contentDescription = "定位当前位置",
                                        tint = if (deviceLocationGcj != null) {
                                            Color(0xFF1976D2)
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        val rangeColorSpec = AppMotion.colorSpec(mapAnimMode)
                        val rangeBg by animateColorAsState(
                            targetValue = if (showRadarRange) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                            },
                            animationSpec = rangeColorSpec,
                            label = "radarRangeBg"
                        )
                        val rangeFg by animateColorAsState(
                            targetValue = if (showRadarRange) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            animationSpec = rangeColorSpec,
                            label = "radarRangeFg"
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = rangeBg,
                            shadowElevation = 3.dp,
                            modifier = Modifier.pressBounceClickable(
                                scaleDown = AppMotion.PRESS_SCALE_COMPACT,
                                onClick = { showRadarRange = !showRadarRange }
                            )
                        ) {
                            Text(
                                text = "500m",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = rangeFg,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            shadowElevation = 3.dp
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                AppIconButton(
                                    onClick = {
                                        moveCameraTo(
                                            centerGcjLat,
                                            centerGcjLng,
                                            (zoom + 1.0).coerceAtMost(GeoCoordinateMath.MAX_CAMERA_ZOOM)
                                        )
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "放大", modifier = Modifier.size(18.dp))
                                }
                                HorizontalDivider(modifier = Modifier.width(24.dp))
                                Text(
                                    text = "Z${zoom.roundToInt()}",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 2.dp)
                                )
                                HorizontalDivider(modifier = Modifier.width(24.dp))
                                AppIconButton(
                                    onClick = {
                                        moveCameraTo(
                                            centerGcjLat,
                                            centerGcjLng,
                                            (zoom - 1.0).coerceAtLeast(GeoCoordinateMath.MIN_CAMERA_ZOOM)
                                        )
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Default.Remove, contentDescription = "缩小", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                // 底部坐标读数与确认按钮
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = String.format(Locale.US, "纬度 %.6f  ·  经度 %.6f", roundedLat, roundedLng),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                    nearestPresetInfo?.let { distInfo ->
                        Text(
                            text = distInfo,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    AppButton(
                        onClick = { onConfirm(roundedLat, roundedLng) },
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("采用此坐标")
                    }
                }
            }
        }
    }
}

/**
 * 高德 3D 地图 SDK 隐私合规首次告知弹窗（严格在初始化 SDK 前征得用户明确同意）
 */
@Composable
private fun AmapPrivacyConsentDialog(
    onAgree: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.90f)
                .modalEntranceEffect(),
            shape = AppShapes.Modal,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, appSubtleBorderColor()),
            tonalElevation = 0.dp,
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PrivacyTip,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "高德地图服务隐私说明",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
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

                Text(
                    text = "「采用地图选点坐标」功能接入高德开放平台 3D 地图 SDK（高德软件有限公司提供），仅在您打开选点窗口时用于加载矢量/卫星地图底图。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "本应用未集成高德定位与搜索 SDK，且已剥离存储与设备识别码权限；您可随时手动输入经纬度或使用原生 GPS 采集而不启用地图。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                AppTextButton(
                    onClick = {
                        InAppWebViewerActivity.openPreferred(
                            context = context,
                            url = AMAP_PRIVACY_POLICY_URL,
                            title = "高德隐私权政策"
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("查看高德开放平台隐私权政策", fontSize = 12.sp)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AppOutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("暂不使用", maxLines = 1)
                    }
                    AppButton(
                        onClick = onAgree,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("同意并打开地图", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickMapChip(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = appSubCardColor(),
        border = BorderStroke(1.dp, appSubtleBorderColor()),
        modifier = Modifier.pressBounceClickable(
            scaleDown = AppMotion.PRESS_SCALE_COMPACT,
            onClick = onClick
        )
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
        )
    }
}

/**
 * 绘制高 DPI 胶囊文字标签 + 锚点圆环图标，供高德原生 Marker 1:1 清晰呈现
 */
private fun createMapLabelMarkerIcon(
    label: String,
    pillArgb: Int,
    dotArgb: Int,
    density: Float
): BitmapDescriptor {
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 10.5f * density
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pillArgb
        style = Paint.Style.FILL
    }
    val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.FILL
    }
    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = dotArgb
        style = Paint.Style.FILL
    }

    val padH = 6f * density
    val padV = 3f * density
    val fm = textPaint.fontMetrics
    val textH = fm.descent - fm.ascent
    val textW = textPaint.measureText(label)
    val pillW = textW + padH * 2f
    val pillH = textH + padV * 2f
    val gap = 3.5f * density
    val dotOuterR = 5.5f * density
    val dotInnerR = 3.5f * density
    val margin = 2f * density

    val width = (pillW + margin * 2f).roundToInt().coerceAtLeast(16)
    val height = (pillH + gap + dotOuterR * 2f + margin * 2f).roundToInt().coerceAtLeast(16)

    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val cx = width / 2f

    val pillRect = RectF(margin, margin, width - margin, margin + pillH)
    canvas.drawRoundRect(pillRect, 5f * density, 5f * density, pillPaint)
    val baseline = pillRect.top + padV - fm.ascent
    canvas.drawText(label, cx, baseline, textPaint)

    val dotCy = pillRect.bottom + gap + dotOuterR
    canvas.drawCircle(cx, dotCy, dotOuterR, whitePaint)
    canvas.drawCircle(cx, dotCy, dotInnerR, dotPaint)

    return BitmapDescriptorFactory.fromBitmap(bmp)
}
