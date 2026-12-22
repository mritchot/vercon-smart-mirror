import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The package id of the intercom app is not in the repo. It goes into local.properties as
// intercomPackage; without it the app builds with the intercom features left out.
val intercomPackage: String = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}.getProperty("intercomPackage", "").trim()

android {
    namespace = "mirror.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "mirror.launcher"
        minSdk = 30
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "INTERCOM_PACKAGE", "\"$intercomPackage\"")
        // The manifest may not hold an empty name, so without an intercom app it asks for this one.
        manifestPlaceholders["intercomPackage"] = intercomPackage.ifEmpty { "mirror.launcher" }
    }

    buildTypes {
        release {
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

    packaging {
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module")
    }

    testOptions {
        // Plain JVM tests over the calendar and config logic; android.util.Log returns defaults.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("net.sf.biweekly:biweekly:0.6.8")
    testImplementation("junit:junit:4.13.2")
}
