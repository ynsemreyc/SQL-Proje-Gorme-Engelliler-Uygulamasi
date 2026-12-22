plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.rojinyol.erisim"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.rojinyol.erisim"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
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

dependencies {
    // Saf Android SDK API'leri (SQLiteDatabase, TextToSpeech, SensorManager, Vibrator, WebView)
    // Ekstra ag veya kutuphane bagimliligi olmadan hizli ve cevrimdisi derlenir.
}
