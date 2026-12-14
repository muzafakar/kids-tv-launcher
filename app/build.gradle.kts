import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Version: versionCode = number of commits (always increases), versionName = latest git tag.
fun git(vararg args: String): String? = try {
    providers.exec {
        commandLine("git", *args)
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().ifEmpty { null }
} catch (e: Exception) { null }

val appVersionCode = git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1
val appVersionName = (git("describe", "--tags", "--always", "--dirty") ?: "dev").removePrefix("v")

// Release signing: CI passes the keystore through KIDSHOME_* env vars; locally it is read from
// ~/.android/kidshome-release/keystore.properties. Without either, the debug key is used.
val signingProps = Properties().apply {
    val f = File(System.getProperty("user.home"), ".android/kidshome-release/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
    System.getenv("KIDSHOME_KEYSTORE")?.let { setProperty("storeFile", it) }
    System.getenv("KIDSHOME_KEYSTORE_PASSWORD")?.let { setProperty("storePassword", it) }
    System.getenv("KIDSHOME_KEY_ALIAS")?.let { setProperty("keyAlias", it) }
    System.getenv("KIDSHOME_KEY_PASSWORD")?.let { setProperty("keyPassword", it) }
}
val hasReleaseKey = signingProps.getProperty("storeFile")?.let { File(it).exists() } == true

android {
    namespace = "com.zulfakar.kidshome"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.zulfakar.kidshome"
        minSdk = 29
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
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
    implementation(libs.androidx.tv.material)
    testImplementation(libs.junit)
}
