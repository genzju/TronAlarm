import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.isFile) {
        f.inputStream().use { load(it) }
    }
}

val releaseStoreFilePath = localProps.getProperty("RELEASE_STORE_FILE")?.trim().orEmpty()
val releaseStorePassword = localProps.getProperty("RELEASE_STORE_PASSWORD")?.trim().orEmpty()
val releaseKeyAlias = localProps.getProperty("RELEASE_KEY_ALIAS")?.trim().orEmpty()
val releaseKeyPassword = localProps.getProperty("RELEASE_KEY_PASSWORD")?.trim().orEmpty()
val amapApiKey = localProps.getProperty("AMAP_API_KEY")?.trim().orEmpty()
val hasReleaseSigningConfig = releaseStoreFilePath.isNotEmpty() &&
    file(releaseStoreFilePath).isFile &&
    releaseStorePassword.isNotEmpty() &&
    releaseKeyAlias.isNotEmpty() &&
    releaseKeyPassword.isNotEmpty()

android {
    namespace = "io.github.genzju.tronalarm"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.genzju.tronalarm"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"

        manifestPlaceholders["AMAP_API_KEY"] = amapApiKey
        buildConfigField("boolean", "HAS_AMAP_API_KEY", "${amapApiKey.isNotEmpty()}")

        ndk {
            // 仅打包现代 64 位 Android 设备所需原生库（兼容 Android 15+/16KB 内存页）
            abiFilters += listOf("arm64-v8a")
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseSigningConfig) {
            create("release") {
                storeFile = file(releaseStoreFilePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                // minSdk=26 无需旧版 V1；启用官方推荐 V2 + V3 签名方案
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseSigningConfig) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // 本应用仅使用高德 3D 底图选点，不调用高德定位模块，剥离未使用的定位原生库以减小体积
            excludes += setOf("**/libapssdk.so")
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
                "META-INF/*.version"
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.3")
    implementation("androidx.activity:activity-compose:1.9.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Networking & JSON (ZJU CAS + TronAlarm API)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")

    // Pure-Java zero-telemetry offline QR Code decoding (0 GMS / 0 PackageManager probes)
    implementation("com.google.zxing:core:3.5.3")

    // 高德官方 3D 地图 SDK（11.3.100 支持 Android 15–17 / 16KB 内存页对齐；仅使用纯地图选点模块，定位/搜索服务与 libapssdk.so 均已剥离）
    implementation("com.amap.api:3dmap-location-search:11.3.100_loc11.3.101_sea9.8.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
