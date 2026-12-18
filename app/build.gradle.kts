import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Datos públicos de Supabase (URL y clave anon/publishable), en supabase.properties
val supa = Properties().apply {
    val f = rootProject.file("supabase.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val keyProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.edo.scanner"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.edo.scanner"
        minSdk = 24
        targetSdk = 35
        versionCode = 3
        versionName = "1.2.0"
        // Repositorio de GitHub donde se publican las versiones (releases) para la autoactualización
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        androidResources { localeFilters += listOf("es", "en") }
        buildConfigField("String", "SUPABASE_URL", "\"${supa.getProperty("url", "")}\"")
        buildConfigField("String", "SUPABASE_KEY", "\"${supa.getProperty("key", "")}\"")
        buildConfigField("String", "UPDATE_REPO", "\"edoloco/edo-scanner\"")
    }

    signingConfigs {
        create("release") {
            if (keyProps.isNotEmpty()) {
                storeFile = rootProject.file(keyProps.getProperty("storeFile"))
                storePassword = keyProps.getProperty("storePassword")
                keyAlias = keyProps.getProperty("keyAlias")
                keyPassword = keyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keyProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }
    buildFeatures { buildConfig = true; viewBinding = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    val camerax = "1.4.1"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")

    // Modelos incluidos en la APK: funcionan sin internet y sin Google Play Services
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")

    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
}
