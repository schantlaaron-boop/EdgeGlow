plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "at.aaron.edgeglow"
    compileSdk = 35

    defaultConfig {
        applicationId = "at.aaron.edgeglow"
        minSdk = 31
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    // Fester Signatur-Schlüssel, damit Updates über die alte Version installiert werden können.
    signingConfigs {
        create("release") {
            storeFile = rootProject.file("signing/edgeglow.jks")
            storePassword = "edgeglow"
            keyAlias = "edgeglow"
            keyPassword = "edgeglow"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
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

dependencies {
    // QR-Codes lesen & erzeugen
    implementation("com.google.zxing:core:3.5.3")
}
