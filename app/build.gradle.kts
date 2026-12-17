plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.jeanvitor.carlauncher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.jeanvitor.carlauncher"
        minSdk = 26
        targetSdk = 34
        versionCode = 14
        versionName = "1.4"
    }

    signingConfigs {
        // No GitHub Actions, DEBUG_KEYSTORE_PATH aponta para a chave
        // restaurada do secret, para o APK sair assinado com a mesma
        // chave de sempre e instalar por cima das versoes anteriores.
        // Localmente, sem a variavel, vale a debug key padrao do Android.
        val keystorePath = System.getenv("DEBUG_KEYSTORE_PATH")
        if (!keystorePath.isNullOrBlank()) {
            getByName("debug") {
                storeFile = file(keystorePath)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
