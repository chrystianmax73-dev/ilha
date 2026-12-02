import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.ilha.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.ilha.app"
        minSdk = 29
        targetSdk = 35
        // Each CI run gets a higher number, which Android needs to accept an update over an older install.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "0.2.0"
    }

    // The signing key is never in the repository. CI and a developer's shell pass it in.
    // Without it the build falls back to the throwaway debug key, which cannot update an installed app.
    val keystorePath = System.getenv("ILHA_KEYSTORE_PATH")
    signingConfigs {
        if (keystorePath != null) {
            create("ilha") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("ILHA_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ILHA_KEY_ALIAS")
                keyPassword = System.getenv("ILHA_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("ilha")
        }
        debug {
            // Same key on debug builds, so a debug APK installed today can be updated by the next one.
            signingConfigs.findByName("ilha")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.dynamicanimation:dynamicanimation:1.0.0")
}
