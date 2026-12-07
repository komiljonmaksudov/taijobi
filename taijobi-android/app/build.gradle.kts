plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.taijobi.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.taijobi.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // libtaijobi.so + libtaijobi-jni.so come from scripts/build-android.sh (Zig).
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    // full: with the phone model (LiteRT-LM, prebuilt native code from Google Maven).
    // fdroid: without it, for F-Droid's build-from-source rule; Ask uses the Mac only.
    flavorDimensions += "ask"
    productFlavors {
        create("full") { dimension = "ask" }
        create("fdroid") { dimension = "ask" }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    // org.json is part of Android; JVM unit tests need a real implementation.
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.activity.compose)
    implementation(libs.work.runtime.ktx)
    "fullImplementation"(libs.litertlm)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20250517")
}
