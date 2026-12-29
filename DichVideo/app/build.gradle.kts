plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
// Tự tải mô hình tiếng Nhật khi build
val jaDir = file("src/main/assets/model-ja")
if (!file("$jaDir/am").exists()) {
    val z = file("ja.zip")
    uri("https://alphacephei.com/vosk/models/vosk-model-small-ja-0.22.zip").toURL()
        .openStream().use { i -> z.outputStream().use { o -> i.copyTo(o) } }
    copy {
        from(zipTree(z)) {
            eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
            includeEmptyDirs = false
        }
        into(jaDir)
    }
    z.delete()
}
android {
    namespace = "vn.dichvideo"
    compileSdk = 34
    defaultConfig { applicationId = "vn.dichvideo"; minSdk = 29; targetSdk = 34; versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt(); versionName = "0.1" }
    signingConfigs { getByName("debug") {
        storeFile = file("app.p12"); storeType = "pkcs12"
        storePassword = "android"; keyAlias = "app"; keyPassword = "android"
    } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.alphacephei:vosk-android:0.3.47")
    implementation("com.google.mlkit:translate:17.0.3")
}
