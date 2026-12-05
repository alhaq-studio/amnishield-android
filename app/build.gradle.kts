import java.util.Properties
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.secrets)
}

// Conditionally apply Google Services plugin for Play Store and Universal builds
val isFdroidBuild = gradle.startParameter.taskNames.any { it.contains("fdroid", ignoreCase = true) }
val hasGoogleServices = file("src/playstore/google-services.json").exists() ||
    file("src/universal/google-services.json").exists() ||
    file("google-services.json").exists()
if (!isFdroidBuild && hasGoogleServices) {
    apply(plugin = "com.google.gms.google-services")
}

// Load keystore properties for release signing
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

secrets {
    propertiesFileName = ".env"
    defaultPropertiesFileName = ".env.example"
}

android {
    namespace = "com.alhaq.amnishield"
    compileSdk = 36

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    defaultConfig {
        applicationId = "com.alhaq.deenshield"
        minSdk = 26
        targetSdk = 36
        versionCode = 146
        versionName = "0.4.0 (2026.11.25)"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Fix for 16 KB page size devices (Android 15+)
        ndk {
            abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64"))
        }
    }

    packaging {
        jniLibs {
            keepDebugSymbols.add("**/lib*.so")
            // Align native libraries to 16 KB for Android 15+ devices
            useLegacyPackaging = false
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-DEBUG"
            isDebuggable = true
            isMinifyEnabled = false
            resValue("string", "app_package_id", "com.alhaq.deenshield.debug")
        }

        create("staging") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-STAGING"
            matchingFallbacks.add("debug")
            resValue("string", "app_package_id", "com.alhaq.deenshield.staging")
        }

        release {
            applicationIdSuffix = ""
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            resValue("string", "app_package_id", "com.alhaq.deenshield")
            ndk {
                debugSymbolLevel = "FULL"
            }
        }
    }

    flavorDimensions.add("distribution")
    productFlavors {
        create("playstore") {
            dimension = "distribution"
            buildConfigField("Boolean", "IS_PLAYSTORE", "true")
            buildConfigField("String", "PLAYSTORE_BASE64_PUBLIC_KEY", "\"MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAvXXPe/sroGr8FaVSMilwzOlWc6D7PaszfIjm1s5OAKFhNkqyKIBoMRTe8CRzxAv4uQ8EUsfoO0m41yORhqvGKQ6M7/MaVFrW1xiUvXokWGtyofrTXyDTEASxeuHWcFaeoPyYA6J9NzMTLAFkM/i0ubep1B0fboqndaejWE8t+dN+EjUWoD8aY8OAk95HRzhQyf8aK7GPuyxWunjTDG2KkLCmRazycs4/K1HjSbWmWaGeM4h40WuTlv6Ko75bpguxE0ytPJ0IVow3/a8QEPWAw8oQ3jtSL7xejiib7+cSt3xrtQuigKNtOwqtvqFPF3D1r05yhX47nFqMj/injJQEpwIDAQAB\"")
        }
        create("fdroid") {
            dimension = "distribution"
            buildConfigField("Boolean", "IS_PLAYSTORE", "false")
            buildConfigField("String", "PLAYSTORE_BASE64_PUBLIC_KEY", "\"\"")
        }
        create("universal") {
            dimension = "distribution"
            buildConfigField("Boolean", "IS_PLAYSTORE", "false")
            buildConfigField("String", "PLAYSTORE_BASE64_PUBLIC_KEY", "\"\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        aidl = true
        compose = true
        resValues = true
    }

    lint {
        baseline = file("lint-baseline.xml")
        abortOnError = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.viewpager2)

    implementation(libs.gson)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    add("playstoreImplementation", "com.google.firebase:firebase-messaging-ktx:24.1.0")

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    implementation(libs.mpandroidchart)
    implementation(libs.timerangepicker)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.3")

    add("playstoreImplementation", libs.play.services.auth)
    add("playstoreImplementation", libs.billing.ktx)
    add("universalImplementation", libs.play.services.auth)
    add("universalImplementation", libs.billing.ktx)

    // Jetpack Compose Dependencies
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    // Compose Material 3 Adaptive & Navigation
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

tasks.configureEach {
    if (name.contains("Fdroid", ignoreCase = true) && name.contains("GoogleServices", ignoreCase = true)) {
        enabled = false
    }
}
