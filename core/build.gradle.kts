// Módulo core: Kotlin/JVM puro, sin Android. Lógica de marea, luna y sol, normativa, spots,
// capturas, viajes, alertas, clima (adaptadores) y respaldo. Se prueba con JUnit sin emulador.
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    api(libs.kotlinx.serialization.json)
    api(libs.kotlinx.coroutines.core)
    api(libs.ktor.client.core)
    testImplementation(kotlin("test"))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// La configuración y los datos del repo se empaquetan como recursos (una sola fuente de verdad).
tasks.processResources {
    from(rootProject.file("config/app-config.json"))
}
// Los tests leen los datos versionados del repo (estación sintética, catálogos de ejemplo).
tasks.test {
    systemProperty("repoRoot", rootProject.projectDir.absolutePath)
}
