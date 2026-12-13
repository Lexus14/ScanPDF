plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.zhang.scanpdf"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.zhang.scanpdf"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.3"
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // ML Kit Document Scanner: deteksi tepi, crop, luruskan perspektif,
    // filter bawaan. Model + UI diunduh Play Services (offline setelahnya).
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    // ML Kit Text Recognition: model Latin BUNDLED di APK -> OCR 100%
    // offline, gratis tanpa batas, tanpa API key/internet. Bukan API
    // online (OCR.space/Google Vision/dll) yang butuh key + kuota +
    // mengirim dokumen ke server pihak ketiga.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
