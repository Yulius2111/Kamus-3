plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.hapal.v1"
    compileSdk = 34
    defaultConfig { applicationId = "com.hapal.v1"; minSdk = 26; targetSdk = 34; versionCode = 44; versionName = "5.5" }
    // kunci tetap, supaya versi baru bisa menimpa versi lama
    signingConfigs { getByName("debug") { storeFile = file("hapal.p12"); storeType = "pkcs12"; storePassword = "hapal123"; keyAlias = "hapal"; keyPassword = "hapal123" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { implementation("com.squareup.okhttp3:okhttp:4.12.0") }
