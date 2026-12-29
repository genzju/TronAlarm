package io.github.genzju.tronalarm.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * 通用 Android 后台保活、自启动与锁屏亮屏权限自检与跳转助手
 */
object HyperOsPermissionHelper {

    const val OP_READ_CLIPBOARD_AOSP = 29
    const val OPSTR_READ_CLIPBOARD = "android:read_clipboard"
    const val OP_AUTO_START = 10008
    const val OP_SHOW_WHEN_LOCKED = 10020
    const val OP_BACKGROUND_START_ACTIVITY = 10021
    const val MODE_FOREGROUND_COMPAT = 4

    private val miuiCustomClipboardOps: List<Int> by lazy {
        runCatching {
            AppOpsManager::class.java.fields.mapNotNull { field ->
                if (field.type != Int::class.javaPrimitiveType) return@mapNotNull null
                val name = field.name.uppercase()
                if (!name.contains("CLIPBOARD")) return@mapNotNull null
                if (name.contains("WRITE") && !name.contains("READ")) return@mapNotNull null
                val code = runCatching { field.getInt(null) }.getOrNull() ?: return@mapNotNull null
                code.takeIf { it in 10000..10999 }
            }.distinct()
        }.getOrDefault(emptyList())
    }

    fun isClipboardOpModeAllowed(mode: Int): Boolean =
        mode == AppOpsManager.MODE_ALLOWED || mode == MODE_FOREGROUND_COMPAT

    data class KeepAliveSelfCheckState(
        val isXiaomiDevice: Boolean,
        val ignoringBatteryOpt: Boolean,
        val notificationsAllowed: Boolean,
        val showOnLockScreenAllowed: Boolean?,
        val backgroundPopupAllowed: Boolean?,
        val fullScreenIntentAllowed: Boolean,
        val fineLocationAllowed: Boolean,
        val cameraAllowed: Boolean,
        val autoStartAllowed: Boolean? = null,
        val clipboardAllowed: Boolean = true
    ) {
        val coreAllGood: Boolean
            get() {
                if (!ignoringBatteryOpt || !notificationsAllowed || !fullScreenIntentAllowed) return false
                if (autoStartAllowed == false) return false
                if (isXiaomiDevice) {
                    if (showOnLockScreenAllowed == false) return false
                    if (backgroundPopupAllowed == false) return false
                }
                return true
            }

        val recommendedAllGood: Boolean
            get() = fineLocationAllowed && cameraAllowed && clipboardAllowed

        val allGood: Boolean
            get() = coreAllGood && recommendedAllGood
    }

    fun isXiaomiDevice(): Boolean {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        if (manufacturer.contains("xiaomi") ||
            manufacturer.contains("redmi") ||
            manufacturer.contains("poco") ||
            brand.contains("xiaomi") ||
            brand.contains("redmi") ||
            brand.contains("poco")
        ) {
            return true
        }
        return runCatching {
            val sp = Class.forName("android.os.SystemProperties")
            val get = sp.getMethod("get", String::class.java)
            val miui = (get.invoke(null, "ro.miui.ui.version.name") as? String).orEmpty()
            val hyper = (get.invoke(null, "ro.mi.os.version.name") as? String).orEmpty()
            miui.isNotBlank() || hyper.isNotBlank()
        }.getOrDefault(false)
    }

    fun checkAppOpMode(context: Context, opCode: Int): Int? {
        return runCatching {
            val ops = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
                ?: return@runCatching null
            val method = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            )
            method.invoke(
                ops,
                opCode,
                Process.myUid(),
                context.packageName
            ) as? Int
        }.getOrNull()
    }

    fun checkMiuiAppOp(context: Context, opCode: Int): Boolean? {
        val mode = checkAppOpMode(context, opCode) ?: return null
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun checkClipboardReadAllowed(context: Context, isXiaomi: Boolean = isXiaomiDevice()): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return true
        val uid = Process.myUid()
        val pkg = context.packageName
        val aospMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            runCatching { ops.unsafeCheckOpNoThrow(OPSTR_READ_CLIPBOARD, uid, pkg) }.getOrNull()
        } else {
            null
        } ?: checkAppOpMode(context, OP_READ_CLIPBOARD_AOSP)

        if (aospMode != null && !isClipboardOpModeAllowed(aospMode)) {
            return false
        }
        if (isXiaomi) {
            for (miuiOp in miuiCustomClipboardOps) {
                val miuiMode = checkAppOpMode(context, miuiOp)
                if (miuiMode != null && !isClipboardOpModeAllowed(miuiMode)) {
                    return false
                }
            }
        }
        return true
    }

    fun inspect(context: Context): KeepAliveSelfCheckState {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
        val xiaomi = isXiaomiDevice()
        val autoStart = if (xiaomi) checkMiuiAppOp(context, OP_AUTO_START) else null
        val showOnLock = if (xiaomi) checkMiuiAppOp(context, OP_SHOW_WHEN_LOCKED) else null
        val bgPopup = if (xiaomi) checkMiuiAppOp(context, OP_BACKGROUND_START_ACTIVITY) else null
        val clipboardAllowed = checkClipboardReadAllowed(context, xiaomi)
        val fullScreenAllowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.canUseFullScreenIntent() ?: true
        } else {
            true
        }
        val notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED)
        val fineLocationAllowed = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val cameraAllowed = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        return KeepAliveSelfCheckState(
            isXiaomiDevice = xiaomi,
            ignoringBatteryOpt = ignoringBattery,
            notificationsAllowed = notificationsAllowed,
            showOnLockScreenAllowed = showOnLock,
            backgroundPopupAllowed = bgPopup,
            fullScreenIntentAllowed = fullScreenAllowed,
            fineLocationAllowed = fineLocationAllowed,
            cameraAllowed = cameraAllowed,
            autoStartAllowed = autoStart,
            clipboardAllowed = clipboardAllowed
        )
    }

    fun openAutoStartSettings(context: Context) {
        val candidates = listOf(
            Intent().setComponent(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.optimize.process.ProtectActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.oppo.safe",
                    "com.oppo.safe.permission.startup.StartupAppListActivity"
                )
            ),
            Intent().setComponent(
                ComponentName(
                    "com.iqoo.secure",
                    "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"
                )
            )
        )
        for (intent in candidates) {
            val ok = runCatching {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
            if (ok) return
        }
        openXiaomiPermissionSettings(context)
    }

    fun applyExcludeFromRecents(context: Context, exclude: Boolean) {
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
            am.appTasks?.forEach { task ->
                runCatching { task.setExcludeFromRecents(exclude) }
            }
        }
    }

    fun openXiaomiPermissionSettings(context: Context) {
        val candidates = listOf(
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                component = ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.permissions.PermissionsEditorActivity"
                )
                putExtra("extra_pkgname", context.packageName)
            },
            Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                putExtra("extra_pkgname", context.packageName)
            }
        )
        for (intent in candidates) {
            val ok = runCatching {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
            if (ok) return
        }
        openAppDetailsSettings(context)
    }

    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings(context: Context, alreadyGranted: Boolean = false) {
        if (!alreadyGranted) {
            val okStandard = runCatching {
                val intent = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (okStandard) return
        }

        if (isXiaomiDevice()) {
            val okMiui = runCatching {
                val intent = Intent().apply {
                    component = ComponentName(
                        "com.miui.powerkeeper",
                        "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
                    )
                    putExtra("package_name", context.packageName)
                    putExtra("package_label", context.applicationInfo.loadLabel(context.packageManager).toString())
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (okMiui) return
        }

        val okList = runCatching {
            val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (okList) return

        openAppDetailsSettings(context)
    }

    fun openFullScreenIntentSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val ok = runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return
        }
        openNotificationSettings(context)
    }

    fun openNotificationSettings(context: Context) {
        val ok = runCatching {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!ok) {
            openAppDetailsSettings(context)
        }
    }

    fun hasActiveNetworkConnection(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    fun describeActiveNetworkTransport(context: Context): String {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "未知网络"
            val network = cm.activeNetwork ?: return "未连接网络"
            val caps = cm.getNetworkCapabilities(network) ?: return "未连接网络"
            val parts = mutableListOf<String>()
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> parts.add("Wi-Fi")
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> parts.add("蜂窝移动")
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> parts.add("以太网")
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                parts.add("VPN")
            }
            if (parts.isEmpty()) "已联网" else parts.joinToString(" + ")
        }.getOrDefault("未知网络")
    }

    fun openAppDetailsSettings(context: Context) {
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}
