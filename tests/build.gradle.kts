plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(project(":app"))
    testImplementation(libs.archunit.junit4)
    testImplementation(libs.sentry)
    testImplementation(project(":shared:auth"))
    testImplementation(project(":shared:persistence"))
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(project(":shared:storage"))
    testImplementation(libs.minio)
    testRuntimeOnly(libs.postgresql)
    testRuntimeOnly(libs.h2)
    testImplementation(project(":services:user-service"))
    testImplementation(project(":services:notification-service"))
    testImplementation(project(":shared:common"))
    testImplementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.websockets)
    testImplementation(libs.ktor.server.config.yaml)
    testImplementation(libs.koin.core)
    testImplementation(libs.kotlin.test.junit)
}
