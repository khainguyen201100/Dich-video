plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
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
