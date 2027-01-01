plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ktor)
    alias(libs.plugins.kotlin.plugin.serialization)
}

kotlin {
    jvmToolchain(17)
}

application {
    mainClass = "com.example.foodike.ApplicationKt"
}

// Flyway, Micrometer and JDBC drivers register plugins via META-INF/services; merge those files
// instead of letting one jar's copy overwrite the others' in the fat jar.
tasks.withType<com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar>().configureEach {
    // Shadow 9 drops duplicate paths before transformers run unless duplicates are included.
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    mergeServiceFiles()
}

ktor {
    fatJar {
        // ./gradlew :app:buildFatJar -> app/build/libs/foodike.jar (what CI ships to the server).
        archiveFileName.set("foodike.jar")
    }
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
    val envFile = rootProject.file(".env")
    if (envFile.exists()) {
        envFile.readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .forEach { line ->
                val normalized = line.removePrefix("export ").trim()
                val sep = normalized.indexOf('=')
                if (sep > 0) {
                    val key = normalized.substring(0, sep).trim()
                    val value = normalized.substring(sep + 1).trim().trim('"', '\'')
                    environment(key, value)
                }
            }
    }
}

dependencies {
    implementation(project(":shared:common"))
    implementation(project(":shared:events"))
    implementation(project(":shared:auth"))
    implementation(project(":shared:persistence"))
    implementation(project(":shared:storage"))
    implementation(project(":services:user-service"))
    implementation(project(":services:restaurant-service"))
    implementation(project(":services:order-service"))
    implementation(project(":services:payment-service"))
    implementation(project(":services:notification-service"))
    implementation(project(":services:tracking-service"))

    implementation(libs.bundles.ktor.server.base)
    implementation(libs.koin.ktor)
    implementation(libs.koin.logger.slf4j)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.cors)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.swagger)
    implementation(libs.ktor.server.config.yaml)
    implementation(libs.logback.classic)
    implementation(libs.sentry)
    implementation(libs.sentry.logback)
    implementation(libs.lettuce.core)
    implementation(libs.ktor.server.metrics.micrometer)
    implementation(libs.ktor.server.rate.limit)
    implementation(libs.ktor.server.forwarded.header)
    implementation(libs.micrometer.registry.prometheus)
}
