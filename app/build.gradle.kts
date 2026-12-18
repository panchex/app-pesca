// Módulo Android (UI Compose, MVVM). Requiere Android SDK y el repositorio Google Maven:
// se compila en GitHub Actions (.github/workflows/android.yml) o en Android Studio.
// NO se pudo compilar en el entorno donde se escribió (dl.google.com bloqueado).
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "cl.apppesca.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "cl.apppesca.app"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("VERSION_CODE") ?: "1000").toInt() // = v0.1.0 (MAYOR*1e6 + MENOR*1e3 + PARCHE)
        versionName = System.getenv("VERSION_NAME") ?: "0.1.0"
        // Solo para las pantallas de muestra (tools/pantallas): no afecta al APK.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Servidor de mapas offline del dueño (sin claves). Vacío = no configurado.
        buildConfigField("String", "MAPS_BASE_URL", "\"${System.getenv("MAPS_BASE_URL") ?: ""}\"")
        // Repo "owner/nombre" de donde se bajan las actualizaciones. En GitHub Actions es el mismo repo
        // (GITHUB_REPOSITORY). config/app-config.json -> updates.repo lo reemplaza si no está vacío.
        val updateRepo = (System.getenv("UPDATE_REPO") ?: System.getenv("GITHUB_REPOSITORY") ?: "").filter { it.isLetterOrDigit() || it in "._-/" }
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
        // Servidor propio del dueño ("https://dominio", sin ruta): actualizaciones en /updates/<canal>/ y
        // mapas en /mapas/. Viene de una variable o Secret de GitHub Actions; nunca se escribe en el repo.
        // Vacío = sin servidor (solo GitHub Releases y OpenFreeMap).
        val serverBase = (System.getenv("UPDATE_BASE_URL") ?: "").trim().trimEnd('/').filter { it.isLetterOrDigit() || it in ".-:/" }
        buildConfigField("String", "UPDATE_BASE_URL", "\"$serverBase\"")
        // ID de cliente WEB de Google (público, no es secreto): la app lo usa como serverClientId para pedir
        // el ID token que valida el servidor. Viene de la variable GOOGLE_WEB_CLIENT_ID de Actions. Vacío = sin login.
        val googleWeb = (System.getenv("GOOGLE_WEB_CLIENT_ID") ?: "").trim().filter { it.isLetterOrDigit() || it in ".-_" }
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWeb\"")
    }

    // Firma del release: SOLO desde variables de entorno (GitHub Secrets). Nunca en el repo.
    val ksPath = System.getenv("ANDROID_KEYSTORE_PATH")
    signingConfigs {
        // Llave SOLO para la versión de prueba (.debug), guardada en el repo a propósito: así cada APK de
        // prueba que compila GitHub Actions se instala encima del anterior. No sirve para el release.
        getByName("debug") {
            storeFile = rootProject.file("config/debug-test.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (ksPath != null) {
            create("release") {
                storeFile = file(ksPath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (ksPath != null) signingConfig = signingConfigs.getByName("release")
            buildConfigField("boolean", "UPDATES_ENABLED", "true")
            buildConfigField("String", "UPDATE_CHANNEL", "\"stable\"")
        }
        // La versión de prueba es otra app (.debug) y se actualiza desde la pre-release debug-latest.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-prueba"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "UPDATES_ENABLED", "true")
            buildConfigField("String", "UPDATE_CHANNEL", "\"debug\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/repoData"))
    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/INDEX.LIST", "META-INF/io.netty.versions.properties") }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

// Los datos versionados del repo (data/ y config/) se copian como assets: una sola fuente de verdad.
val copyRepoData by tasks.registering(Copy::class) {
    from(rootProject.file("data")) {
        into("data")
        exclude("**/README.md", "**/.gitkeep")
    }
    from(rootProject.file("config/app-config.json")) { into("config") }
    into(layout.buildDirectory.dir("generated/repoData"))
}
tasks.named("preBuild") { dependsOn(copyRepoData) }

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime.ktx)

    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.exifinterface)
    implementation(libs.play.services.location)
    implementation(libs.maplibre.android)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services)
    implementation(libs.googleid)

    // Pantallas de muestra en un emulador de GitHub Actions (workflow "pantallas").
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.uiautomator)
}
