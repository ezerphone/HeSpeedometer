plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("kotlin-kapt")
}

android {
    namespace = "com.hespeed.speedometer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.hespeed.speedometer"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }

    // Release signing: a FIXED keystore so every release build carries the same signature,
    // letting the app be upgraded in place (install over itself) instead of needing an
    // uninstall each time. Credentials come from environment variables so the keystore
    // itself is never committed to the (public) repo:
    //   KEYSTORE_PATH      - path to the decoded .jks file (CI writes this from a secret)
    //   KEYSTORE_PASSWORD  - store password
    //   KEY_ALIAS          - key alias (e.g. "hespeedometer")
    //   KEY_PASSWORD       - key password
    // Locally, the same variables can instead be set in ~/.gradle/gradle.properties as
    // RELEASE_STORE_FILE / RELEASE_STORE_PASSWORD / RELEASE_KEY_ALIAS / RELEASE_KEY_PASSWORD.
    // If neither is present, release falls back to the debug keystore so the build never
    // breaks before the signing secrets are configured - just don't distribute that APK.
    val releaseStoreFilePath: String? = System.getenv("KEYSTORE_PATH")
        ?: (project.findProperty("RELEASE_STORE_FILE") as String?)
    val releaseStorePassword: String? = System.getenv("KEYSTORE_PASSWORD")
        ?: (project.findProperty("RELEASE_STORE_PASSWORD") as String?)
    val releaseKeyAlias: String? = System.getenv("KEY_ALIAS")
        ?: (project.findProperty("RELEASE_KEY_ALIAS") as String?)
    val releaseKeyPassword: String? = System.getenv("KEY_PASSWORD")
        ?: (project.findProperty("RELEASE_KEY_PASSWORD") as String?)
    val hasReleaseSigning = !releaseStoreFilePath.isNullOrBlank() &&
        !releaseStorePassword.isNullOrBlank() &&
        !releaseKeyAlias.isNullOrBlank() &&
        !releaseKeyPassword.isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.lifecycle:lifecycle-service:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.8.2")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // MediaSession, for controlling a trip (pause/resume) from a headset/earbud button
    implementation("androidx.media:media:1.7.0")

    // Room database (trip history)
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")

    // Maps (route history) - OpenStreetMap, no API key needed
    implementation("org.osmdroid:osmdroid-android:6.1.20")

    implementation("com.google.code.gson:gson:2.11.0")
}
