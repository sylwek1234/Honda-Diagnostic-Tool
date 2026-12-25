plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Update channel baked into the APK (checked by tools/publish_android.py too):
//   draft (default) — test builds check /android/draft/manifest.json first and
//                     then fall back to the official manifest;
//   official        — gradle -PupdateChannel=official ... ; checks only /android/manifest.json.
val updateChannel: String = ((project.findProperty("updateChannel") as String?) ?: "draft").lowercase()
require(updateChannel == "draft" || updateChannel == "official") {
    "updateChannel must be 'draft' or 'official', got '$updateChannel'"
}

android {
    namespace = "pl.hvfr.hondadtool"
    compileSdk = 34

    defaultConfig {
        applicationId = "pl.hvfr.hondadtool"
        minSdk = 24
        targetSdk = 34
        versionCode = 1060
        versionName = "0.9.160-VFR1200X_test"
        buildConfigField("String", "UPDATE_CHANNEL", "\"$updateChannel\"")
        // unique marker so publish_android.py can verify the APK's update channel
        buildConfigField("String", "UPDATE_CHANNEL_MARKER", "\"HVFR-UPDATE-CHANNEL:$updateChannel\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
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
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    // FTDI FT232RL (KKL cable) over USB-OTG
    implementation("com.github.mik3y:usb-serial-for-android:3.7.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test:2.0.20")
    // real org.json on the JVM for manifest parsing tests (the android.jar one is a stub)
    testImplementation("org.json:json:20240303")
}
