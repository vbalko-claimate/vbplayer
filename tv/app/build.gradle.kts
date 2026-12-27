plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val versionNameOverride = System.getenv("VBPLAYER_VERSION_NAME")?.takeIf { it.isNotBlank() }
val versionCodeOverride = System.getenv("VBPLAYER_VERSION_CODE")?.toIntOrNull()
val keystorePath = System.getenv("VBPLAYER_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }

android {
    namespace = "app.vbplayer"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    defaultConfig {
        applicationId = "app.vbplayer"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // Výchozí odpovídá poslednímu vydání; release skript/workflow předává verzi z Gitu (v0.2.5 → 1000002005).
        versionCode = versionCodeOverride ?: 1_000_003_001
        versionName = versionNameOverride ?: "0.3.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("VBPLAYER_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("VBPLAYER_KEY_ALIAS")
                keyPassword = System.getenv("VBPLAYER_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            // Bez nepoužitého kódu je aplikace menší a slabé zařízení ji dřív načte.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // CI použije stejný klíč z secretu, aby OTA seděla na nainstalovanou appku.
            signingConfig = if (keystorePath != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    lint {
        abortOnError = true
    }
}

dependencies {
    implementation(project(":tv-ui"))
    implementation(project(":backend-direct"))
    implementation(project(":backend-sosac"))
    debugImplementation(project(":backend-fake"))
    implementation(libs.activity.compose)
    testImplementation(libs.junit)
}
