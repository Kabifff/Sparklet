// SPDX-License-Identifier: GPL-3.0-or-later
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.sparklet.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sparklet.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.7.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // F-Droid / FOSS best practice: omit proprietary Play Store dependency metadata block
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    flavorDimensions += "edition"
    productFlavors {
        create("fdroid") {
            dimension = "edition"
            buildConfigField("String", "EDITION_NAME", "\"fdroid\"")
            buildConfigField("String", "EDITION_BADGE", "\"F-Droid FOSS\"")
            buildConfigField("boolean", "IS_FULL_EDITION", "false")
            buildConfigField("boolean", "ENABLE_WEBHOOKS", "false")
            buildConfigField("boolean", "ENABLE_EXTENDED_CATALOG", "false")
        }
        create("full") {
            dimension = "edition"
            applicationIdSuffix = ".full"
            versionNameSuffix = "-full"
            buildConfigField("String", "EDITION_NAME", "\"full\"")
            buildConfigField("String", "EDITION_BADGE", "\"Full Edition\"")
            buildConfigField("boolean", "IS_FULL_EDITION", "true")
            buildConfigField("boolean", "ENABLE_WEBHOOKS", "true")
            buildConfigField("boolean", "ENABLE_EXTENDED_CATALOG", "true")
        }
    }

    val keystorePath = System.getenv("SPARKLET_KEYSTORE_PATH")
    val keystorePassword = System.getenv("SPARKLET_KEYSTORE_PASSWORD")
    val keyAliasName = System.getenv("SPARKLET_KEY_ALIAS")
    val keyPasswordValue = System.getenv("SPARKLET_KEY_PASSWORD")
    val hasReleaseSigning = !keystorePath.isNullOrBlank() &&
        !keystorePassword.isNullOrBlank() &&
        !keyAliasName.isNullOrBlank() &&
        !keyPasswordValue.isNullOrBlank() &&
        file(keystorePath).exists()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = keyAliasName
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.usb.serial.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.android.json)
    debugImplementation(libs.androidx.ui.tooling)
}
