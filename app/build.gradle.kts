plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.hapal.v1"
    compileSdk = 34
    defaultConfig { applicationId = "com.hapal.v1"; minSdk = 26; targetSdk = 34; versionCode = 45; versionName = "5.6" }
    // kunci tetap, supaya versi baru bisa menimpa versi lama
    signingConfigs { getByName("debug") { storeFile = file("hapal.p12"); storeType = "pkcs12"; storePassword = "hapal123"; keyAlias = "hapal"; keyPassword = "hapal123" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { implementation("com.squareup.okhttp3:okhttp:4.12.0") }

// Repo yang sama dipakai proyek lain (mis. Kamus): ZIP hanya menimpa file, tidak menghapus sisa lama.
// Sebelum build, buang semua kode selain com/hapal supaya cukup upload ZIP tanpa menghapus apa pun di GitHub.
val cleanForeign by tasks.registering {
    doLast {
        val jroot = file("src/main/java")
        jroot.listFiles()?.filter { it.name != "com" }?.forEach { it.deleteRecursively() }
        file("src/main/java/com").listFiles()?.filter { it.name != "hapal" }?.forEach { it.deleteRecursively() }
        file("src/main/kotlin").deleteRecursively()
        listOf("en-id.tsv", "id-en.tsv").forEach { file("src/main/assets/$it").delete() }
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(cleanForeign) }
