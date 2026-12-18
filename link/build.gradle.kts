plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// CarPi Link: the phone app (Google Pixel 9 Pro, stock Android, not rooted) that tells
// CarPi about calls and answers them on its command. Later also to be built into
// Adams-Pixel-App; this module stays as the standalone app.
android {
    namespace = "io.github.carrisma1978.carpilink"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.carrisma1978.carpilink"
        minSdk = 31
        targetSdk = 34
        // Same scheme as CarPi: CI builds 100 + run number, local builds 2.
        versionCode = System.getenv("BUILD_NUMBER")?.toInt()?.plus(100) ?: 2
        versionName = "0.1." + (System.getenv("BUILD_NUMBER") ?: "0")
    }

    // The same fixed key as CarPi, so updates install over each other.
    signingConfigs {
        create("carpi") {
            storeFile = rootProject.file("app/carpi-debug.keystore")
            storePassword = "android"
            keyAlias = "carpi"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("carpi") }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("carpi")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-stdlib:1.9.24")
}
