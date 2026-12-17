plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val launcherZKeystorePath = System.getenv("LAUNCHERZ_KEYSTORE_PATH")

android {
    signingConfigs {
        // Keep the test APK compatible with Android package verifiers that
        // still inspect the legacy JAR signature, while retaining v2/v3.
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        if (!launcherZKeystorePath.isNullOrBlank()) {
            create("production") {
                storeFile = file(launcherZKeystorePath)
                storePassword = System.getenv("LAUNCHERZ_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("LAUNCHERZ_KEY_ALIAS")
                keyPassword = System.getenv("LAUNCHERZ_KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    namespace = "com.launcherz"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.launcherz"
        minSdk = 31
        targetSdk = 36
        ndk { abiFilters += "arm64-v8a" }
        // GitHub Actions run numbers provide monotonically increasing update versions.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 2
        versionName = "0.2." + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0)
    }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Use one stable private key for production updates; debug is test-only fallback.
            signingConfig = if (!launcherZKeystorePath.isNullOrBlank()) signingConfigs.getByName("production") else signingConfigs.getByName("debug")
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    implementation("build.amphora:amphora-sdk:0.3.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
