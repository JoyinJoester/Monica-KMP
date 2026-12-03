import java.util.Properties

plugins { alias(libs.plugins.androidApplication) }

val versionInfo = Properties().apply {
    rootProject.file("version.properties").inputStream().use(::load)
}
android {
    namespace = "com.monicapass.kmp.android"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.monicapass.kmp"
        minSdk = 26
        targetSdk = 37
        versionCode = versionInfo.getProperty("versionCode").toInt()
        versionName = versionInfo.getProperty("versionName")
        ndk.abiFilters += listOf("arm64-v8a", "x86_64")
    }
    if (providers.gradleProperty("monicaStoreRecoveryDeviceTests").orNull == "true") {
        buildTypes.getByName("debug").applicationIdSuffix = ".storecheck"
    } else if (providers.gradleProperty("monicaParityDeviceTests").orNull == "true") {
        buildTypes.getByName("debug").applicationIdSuffix = ".parityux"
    } else if (providers.gradleProperty("monicaIsolatedDeviceTests").orNull == "true") {
        buildTypes.getByName("debug").applicationIdSuffix = ".recoverytest"
    }
    packaging {
        jniLibs.useLegacyPackaging = true
        jniLibs.keepDebugSymbols += "**/libmdbx_ffi.so"
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        resources.merges += "META-INF/LICENSE.md"
    }
}
dependencies { implementation(project(":composeApp")) }
