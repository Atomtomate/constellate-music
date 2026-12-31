plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // `api`: what an importer is, and the engine it asks through, are part of this library's face.
    api(libs.constellate.importer)
    api(libs.ktor.client.core)
    implementation(libs.kotlinx.json)
    implementation(libs.postgresql)
    // Brings Flyway itself.
    implementation(libs.flyway.postgresql)

    // Its clock lets a test run a time limit out without waiting.
    testImplementation(libs.coroutines.test)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.testcontainers.postgresql)
}

tasks.test {
    useJUnitPlatform()
}
