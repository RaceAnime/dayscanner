import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.dayscanner.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dayscanner.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 6501
        versionName = "6.5.1"

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    val keystorePath = System.getenv("KEYSTORE_FILE")
    val hasReleaseSigning = !keystorePath.isNullOrBlank() && File(keystorePath).exists()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = File(keystorePath!!)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        noCompress += "onnx"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Google ML Kit Document Scanner (live edge detection, auto-crop, shadow removal)
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")

    // Offline On-Device OCR (Latin / English + Devanagari / Hindi)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-devanagari:16.0.1")

    // Offline High-Accuracy Portrait Matting (ORMBG INT8 1024×1024 bundled in assets, Apache-2.0, zero internet)
    // Pinned to 1.20.0 (avoids 1.23.x ARM64 native crash regressions on some Android devices)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")

    // Offline On-Device Selfie Segmentation (lightweight low-RAM fallback, zero internet)
    implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")

    // Offline Vector SVG Renderer (crisp vector import -> PDF/PNG/JPG, zero internet)
    implementation("com.caverock:androidsvg-aar:1.4")

    // Apache PDFBox for Android (merge, split, password protect / AES-128, watermark, signature stamp)
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
}
