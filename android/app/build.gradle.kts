plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "nl.sandergrootendorst.lightpod"
    // Compose 2026.12 vraagt compileSdk 37.1 of hoger. Dat bepaalt alleen tegen welke API's we compileren;
    // targetSdk (gedrag op het toestel) blijft 36 en minSdk (oudste Android) 26.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        // Gelijk aan de iOS-app. Na de eerste publicatie in Google Play niet meer te wijzigen.
        applicationId = "nl.sandergrootendorst.lightpod"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }

    // Alleen in de workflow "Android release": de uploadsleutel komt uit GitHub-secrets (fase 6),
    // nooit uit de code. Zonder die sleutel blijft de release-build onondertekend.
    signingConfigs {
        val keystore = System.getenv("LIGHTPOD_UPLOAD_KEYSTORE")
        if (!keystore.isNullOrEmpty()) {
            create("upload") {
                storeFile = file(keystore)
                storePassword = System.getenv("LIGHTPOD_UPLOAD_STORE_PASSWORD")
                keyAlias = System.getenv("LIGHTPOD_UPLOAD_KEY_ALIAS")
                keyPassword = System.getenv("LIGHTPOD_UPLOAD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("upload")?.let { signingConfig = it }
            // R8: haalt ongebruikte code en plaatjes weg, zodat de app kleiner is (fase 5).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)

    // Unittests draaien op de bouw-pc, niet op de telefoon. Daar ontbreken Androids eigen
    // JSON en SQLite, dus gebruiken de tests een gewone versie daarvan.
    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.sqlite.jdbc)
}
