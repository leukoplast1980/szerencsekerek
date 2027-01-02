plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.extrowerk.szerencsekerek"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.extrowerk.szerencsekerek"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = property("verzio") as String
        ndk { abiFilters += "arm64-v8a" }
    }
    // A kiadás kulcsa a CI titkaiból jön; nélküle a gép saját tesztkulcsa ír alá.
    val keystore = System.getenv("KEYSTORE_FILE")
    if (!keystore.isNullOrEmpty()) signingConfigs.create("release") {
        storeFile = file(keystore)
        storePassword = System.getenv("KEYSTORE_PASSWORD")
        keyAlias = System.getenv("KEY_ALIAS")
        keyPassword = System.getenv("KEY_PASSWORD")
    }
    buildTypes {
        release { signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug") }
    }
    // Szabályok, feladványok, rajzok és hangok, közösen a windowsos változattal.
    sourceSets["main"].java.srcDir("../kozos/src")
    sourceSets["main"].res.srcDir("../kozos/res")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging {
        // Tömörítve tárolt natív könyvtár: fele akkora APK.
        jniLibs.useLegacyPackaging = true
        // Az iroh asztali könyvtárai Androidon nem kellenek.
        resources.excludes += listOf("win32-*/**", "linux-*/**", "darwin-*/**", "META-INF/*", "DebugProbesKt.bin")
    }
    // Az iroh és a JNA API-szint mögé rejtett hívásait a lint tévesen hibának látja.
    lint { checkReleaseBuilds = false }
    testOptions.unitTests.isIncludeAndroidResources = true
}

dependencies {
    implementation("computer.iroh:iroh-android:2.0.0")
    implementation("computer.iroh:iroh:2.0.0") { exclude("net.java.dev.jna", "jna") }
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    // A QR-olvasónak kell, de magától nem húzza be.
    implementation("androidx.core:core:1.13.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("net.java.dev.jna:jna:5.17.0")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
