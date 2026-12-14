// App de pesca: módulos core (Kotlin/JVM puro, probado con JUnit) y app (Android, Compose).
// Para compilar y probar solo core sin Android SDK:  ./gradlew :core:test -PskipApp=true
pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        val kotlinVersion = "2.1.21"
        kotlin("jvm") version kotlinVersion
        kotlin("android") version kotlinVersion
        kotlin("plugin.serialization") version kotlinVersion
        kotlin("plugin.compose") version kotlinVersion
        id("com.android.application") version "8.9.3"
        id("com.google.devtools.ksp") version "2.1.21-2.0.1"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "app-pesca"
include(":core")
if (providers.gradleProperty("skipApp").orNull != "true") {
    include(":app")
}
