# Keep all Gson-serialized data models, enums, and nested cookie/account records
-keep class io.github.genzju.tronalarm.data.model.** { *; }
-keepclassmembers enum io.github.genzju.tronalarm.data.model.** { *; }
-keep class io.github.genzju.tronalarm.data.network.ZjuTronAlarmClient$** { *; }
-keep class io.github.genzju.tronalarm.data.storage.SecurePrefsStore$** { *; }
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Keep FileProvider referenced from AndroidManifest
-keep class androidx.core.content.FileProvider { *; }

# Keep WebView @JavascriptInterface callbacks (QrRelay share auto-pause bridge)
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep generic signatures, annotations, and Kotlin metadata for reflection/Gson
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses
-keep class kotlin.Metadata { *; }

# Keep AMap 3D Map SDK classes, callbacks & JNI bridges
-keep class com.amap.api.maps.** { *; }
-keep class com.autonavi.** { *; }
-keep class com.amap.api.mapcore.** { *; }
-dontwarn com.amap.api.**
-dontwarn com.autonavi.**

# Strip verbose/debug/info android.util.Log calls in Release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Suppress harmless optional desktop/platform warnings from OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn java.lang.instrument.**
