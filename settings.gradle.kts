pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google\\.(android|testing).*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google\\.(android|testing).*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "rattle-off"
include(":core", ":desktop")

// The TV app needs the Android SDK. Without one you can still build, test and play on a computer.
val hasAndroidSdk = System.getenv("ANDROID_HOME") != null || file("local.properties").exists()
if (hasAndroidSdk) include(":android")
