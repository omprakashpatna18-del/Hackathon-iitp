plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val backendBaseUrl = providers.gradleProperty("voiceOsBackendUrl")
    .orElse(providers.environmentVariable("VOICEOS_BACKEND_URL"))
    .orElse("http://127.0.0.1:8000")
    .get()
val releaseBackendUrl = providers.gradleProperty("voiceOsReleaseBackendUrl")
    .orElse(providers.environmentVariable("VOICEOS_RELEASE_BACKEND_URL"))
    .orElse("https://backend-not-configured.invalid")
    .get()
val releaseSigningValues = listOf(
    providers.environmentVariable("VOICEOS_RELEASE_STORE_FILE").orNull,
    providers.environmentVariable("VOICEOS_RELEASE_STORE_PASSWORD").orNull,
    providers.environmentVariable("VOICEOS_RELEASE_KEY_ALIAS").orNull,
    providers.environmentVariable("VOICEOS_RELEASE_KEY_PASSWORD").orNull,
).map { it?.takeIf(String::isNotBlank) }
val releaseSigningConfigured = releaseSigningValues.all { it != null }
require(releaseSigningConfigured || releaseSigningValues.all { it == null }) {
    "Set all four VOICEOS_RELEASE_* signing variables or leave all unset."
}
require(releaseBackendUrl.startsWith("https://", ignoreCase = true)) {
    "Release backend URL must use HTTPS."
}
if (releaseSigningConfigured) {
    require(file(releaseSigningValues[0]!!).isFile) {
        "VOICEOS_RELEASE_STORE_FILE must point to an existing keystore file."
    }
}

fun String.asBuildConfigString(): String =
    "\"${replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "com.voiceos.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.voiceos.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = file(releaseSigningValues[0]!!)
                storePassword = releaseSigningValues[1]
                keyAlias = releaseSigningValues[2]
                keyPassword = releaseSigningValues[3]
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "BACKEND_BASE_URL", backendBaseUrl.asBuildConfigString())
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "BACKEND_BASE_URL", releaseBackendUrl.asBuildConfigString())
            if (releaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.navigation:navigation-compose:2.9.5")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
