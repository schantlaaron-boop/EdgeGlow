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

// Live-Hintergrund-APKs direkt im Hub mitliefern (assets/wallpapers/*.apk)
val wallpaperAssetsDir = layout.buildDirectory.dir("generated/wallpaperAssets")
val copyWallpaperApks = tasks.register<Copy>("copyWallpaperApks") {
    dependsOn(":wallpaper:assembleRelease", ":horizon:assembleRelease", ":liminal:assembleRelease")
    from(project(":wallpaper").layout.buildDirectory.file("outputs/apk/release/wallpaper-release.apk")) {
        rename { "aura.apk" }
    }
    from(project(":horizon").layout.buildDirectory.file("outputs/apk/release/horizon-release.apk")) {
        rename { "horizon.apk" }
    }
    from(project(":liminal").layout.buildDirectory.file("outputs/apk/release/liminal-release.apk")) {
        rename { "liminal.apk" }
    }
    into(wallpaperAssetsDir.map { it.dir("wallpapers") })
}
android.sourceSets.getByName("main").assets.srcDir(wallpaperAssetsDir)
tasks.named("preBuild") { dependsOn(copyWallpaperApks) }
