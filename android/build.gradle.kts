import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val signingKey = providers.environmentVariable("SIGNING_KEY_FILE").orNull

android {
    namespace = "rattleoff.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.jordiejam.rattleoff"
        minSdk = 26
        targetSdk = 35
        // Android only installs an update if this number has gone up.
        versionCode = providers.environmentVariable("VERSION_CODE").orNull?.toInt() ?: 1
        versionName = providers.environmentVariable("VERSION_NAME").orNull ?: "dev"
    }

    signingConfigs {
        if (signingKey != null) create("release") {
            storeFile = file(signingKey)
            storePassword = System.getenv("SIGNING_PASSWORD")
            keyAlias = "rattle-off"
            keyPassword = System.getenv("SIGNING_PASSWORD")
        }
    }

    buildTypes {
        release {
            // Without the real key it still installs, but can't update a properly signed copy.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs["debug"]
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("META-INF/INDEX.LIST", "META-INF/{AL2.0,LGPL2.1}")
    }
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}

dependencies {
    implementation(project(":core"))
}
