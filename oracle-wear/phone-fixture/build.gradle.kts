plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.oracle.wear.fixture"
    compileSdk = 35

    defaultConfig {
        // Matching-ID debug fixture required by Wear OS Data Layer. Not the real phone app ID.
        applicationId = "com.oracle.wear"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0-m2b-fixture"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // Fixture is debug-only. Release stays unsigned and is never published.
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
}

dependencies {
    implementation(project(":bridge-core"))
    implementation(project(":phone-bridge"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
}
