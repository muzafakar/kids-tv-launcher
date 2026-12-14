import java.util.Properties

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Version: versionCode = number of commits (always increases), versionName = latest git tag.
fun git(vararg args: String): String? = try {
    providers.exec {
        commandLine("git", *args)
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().ifEmpty { null }
} catch (e: Exception) { null }

val appVersionCode: Int by extra( git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1)
val appVersionName: String by extra((git("describe", "--tags", "--always", "--dirty") ?: "dev").removePrefix("v"))

// Release signing: CI passes the keystore through KIDSHOME_* env vars; locally it is read from
// ~/.android/kidshome-release/keystore.properties. Without either, the debug key is used.
val signingProps: Properties by extra(Properties().apply {
    val f = File(System.getProperty("user.home"), ".android/kidshome-release/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
    System.getenv("KIDSHOME_KEYSTORE")?.let { setProperty("storeFile", it) }
    System.getenv("KIDSHOME_KEYSTORE_PASSWORD")?.let { setProperty("storePassword", it) }
    System.getenv("KIDSHOME_KEY_ALIAS")?.let { setProperty("keyAlias", it) }
    System.getenv("KIDSHOME_KEY_PASSWORD")?.let { setProperty("keyPassword", it) }
})
val hasReleaseKey: Boolean by extra(signingProps.getProperty("storeFile")?.let { File(it).exists() } == true)
