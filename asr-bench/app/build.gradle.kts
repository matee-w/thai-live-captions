import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The recognisers come straight from the captions app, so the test always measures what the app runs.
val appCode = layout.buildDirectory.dir("app-code")
val copyAppCode by tasks.registering(Sync::class) {
    from("../../thai-captions/app/src/main/java") {
        include("th/captions/app/asr/**", "th/captions/app/data/ModelManager.kt")
    }
    into(appCode)
}
tasks.withType<KotlinCompile>().configureEach { dependsOn(copyAppCode) }

android {
    namespace = "th.captions.bench"
    compileSdk = 34
    defaultConfig {
        applicationId = "th.captions.bench"
        minSdk = 29
        targetSdk = 34
        versionCode = 3
        versionName = "0.3"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    sourceSets["main"].java.srcDir(appCode)
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    implementation("androidx.compose.runtime:runtime:1.6.8") // for Accelerator's observable result
}
