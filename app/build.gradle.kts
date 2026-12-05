plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.kamus.notif"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.kamus.notif"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "2.0"

        // Buang terjemahan bahasa lain dari library
        resourceConfigurations += listOf("en", "id")
        // Hanya ARM 64-bit (Tecno Spark 30C & Megapad 11)
        ndk { abiFilters += "arm64-v8a" }
    }

    // Kunci tetap: build baru bisa menimpa app lama tanpa uninstall (data dan model aman)
    signingConfigs {
        getByName("debug") {
            storeFile = file("kamus.keystore")
            storePassword = "kamus123"
            keyAlias = "kamus"
            keyPassword = "kamus123"
        }
    }

    buildTypes {
        // assembleDebug di workflow tetap dipakai, tapi sudah diperkecil (R8 + shrink resource)
        getByName("debug") {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    packaging {
        jniLibs { useLegacyPackaging = true } // .so dikompres di dalam APK
        resources {
            excludes += setOf(
                "/META-INF/*.version",
                "/META-INF/*.kotlin_module",
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/proguard/**",
                "/META-INF/com/android/build/gradle/**",
                "/kotlin/**",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json"
            )
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-Xno-param-assertions", "-Xno-call-assertions", "-Xno-receiver-assertions"
        )
    }
}

dependencies {
    implementation("com.google.mlkit:translate:17.0.3")
}
