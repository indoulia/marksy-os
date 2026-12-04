import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp") version "2.3.10"
}

android {
    namespace = "com.marksy.os"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.marksy.os"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Non-secret endpoint configuration only. Integration credentials are provisioned
        // at runtime and encrypted with Android Keystore.
        val apiBaseUrl = providers.environmentVariable("MARKSY_API_BASE_URL").orNull
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "https://marksy.indoulia.com/api/v1"
        buildConfigField("String", "MARKSY_API_BASE_URL", "\"${apiBaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        // Settings › About names the build; "unknown" outside a git checkout.
        val gitSha = runCatching {
            providers.exec { commandLine("git", "rev-parse", "--short", "HEAD") }.standardOutput.asText.get().trim()
        }.getOrNull()?.takeIf { Regex("[0-9a-f]{4,40}").matches(it) } ?: "unknown"
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")
    }

    // Release signing only from a local, gitignored keystore.properties; without it the release APK is left unsigned.
    val keystoreProps = rootProject.file("keystore.properties")
    if (keystoreProps.exists()) {
        val props = Properties().apply { keystoreProps.inputStream().use { load(it) } }
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.08.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    testImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.navigation:navigation-compose:2.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")

    // QR scanning for gateway provisioning (self-contained capture activity).
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")

    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    // EPIC-019: Gemini Nano through Android AICore; runs on-device, no model file ships in the APK.
    implementation("com.google.mlkit:genai-prompt:1.0.0-beta4")
    // Gemma on devices without AICore; the user imports the model file, nothing ships in the APK.
    implementation("com.google.mediapipe:tasks-genai:0.10.35")
    // EPIC-037: on-device OCR for captured screenshots; the Latin model is bundled, no image leaves the phone.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Upstox market-data WebSocket (the platform has no WebSocket client).
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
    // Real org.json implementation for local unit tests (the android.jar stub throws "not mocked").
    testImplementation("org.json:json:20240303")
    // Robolectric provides real android.os.Bundle / ComponentName for local unit tests.
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
