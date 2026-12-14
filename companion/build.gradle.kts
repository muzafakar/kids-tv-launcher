import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Version and release signing are shared with :app (see the root build.gradle.kts).
val appVersionCode: Int by rootProject.extra
val appVersionName: String by rootProject.extra
val signingProps: Properties by rootProject.extra
val hasReleaseKey: Boolean by rootProject.extra

android {
    namespace = "com.zulfakar.kidshome.companion"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.zulfakar.kidshome.companion"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
    }

    // The download engine (Python + yt-dlp + ffmpeg) is native, so ship one APK per CPU type.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }
    packaging {
        jniLibs.useLegacyPackaging = true // the engine runs its binaries from the extracted lib folder
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = File(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
            proguardFiles("proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)
}

// Distinct versionCodes per CPU type (arm64 above armv7), so each installs as an update.
androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { out ->
            val abi = out.filters.firstOrNull { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }?.identifier
            val offset = when (abi) { "arm64-v8a" -> 2; "armeabi-v7a" -> 1; else -> 0 }
            out.versionCode.set(appVersionCode * 10 + offset)
        }
    }
}
