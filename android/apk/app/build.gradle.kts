plugins {
    id("com.android.application") version "8.7.3"
}

// Inputs prepared by android/ci/build-apk.sh (overridable for local builds).
val rorAssets = System.getenv("ROR_ASSETS_DIR") ?: "${layout.buildDirectory.get()}/ror-assets"
val rorJniLibs = System.getenv("ROR_JNILIBS_DIR") ?: "${layout.buildDirectory.get()}/ror-jnilibs"

android {
    // Personal build: an unofficial, clearly local application id (not affiliated with the RoR project).
    namespace = "local.ror.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "local.ror.android"
        minSdk = 29        // Android 10
        targetSdk = 34
        versionCode = (System.getenv("ROR_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("ROR_VERSION_NAME") ?: "dev"
        ndk { abiFilters += (System.getenv("ROR_ABI") ?: "arm64-v8a") }   // x86_64: emulator test only
    }

    sourceSets["main"].assets.srcDirs(rorAssets)
    sourceSets["main"].jniLibs.srcDirs(rorJniLibs)

    // Game zips are already compressed; storing them avoids double compression and speeds extraction.
    androidResources { noCompress += listOf("zip") }
}
