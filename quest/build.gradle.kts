plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.ehssan.questcompanion.quest"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.ehssan.questcompanion.quest"
        minSdk = 29
        // Deliberately below 31: Android 13+ blocks a sideloaded app from ever turning on its
        // accessibility service (greyed out as a "restricted setting") once targetSdk reaches 31,
        // unless it came from an app store. Below 31 that block doesn't apply at all, so the
        // "Turn on the accessibility service" button just works, no adb and no extra tap needed.
        targetSdk = 30
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0.0"
    }

    signingConfigs {
        // Checked into the repo on purpose: a debug-only key so every build (local or CI) is
        // signed the same way. Otherwise each CI run gets a fresh auto-generated debug key, so
        // `adb install -r` over a previous build fails on a signature mismatch — Android then
        // forces a full uninstall first, and that wipes the enabled-accessibility-service setting
        // every single update.
        getByName("debug") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
