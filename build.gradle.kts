plugins {
    base
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ktor) apply false
    alias(libs.plugins.kotlin.plugin.serialization) apply false
    alias(libs.plugins.detekt) apply false
}

group = "com.example.foodike"
version = "0.1.0-SNAPSHOT"

subprojects {
    group = rootProject.group
    version = rootProject.version

    // Static analysis + formatting (ktlint rules via detekt-formatting) on every Kotlin module.
    // Run: ./gradlew detekt   Auto-fix formatting: ./gradlew detekt --auto-correct
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        apply(plugin = "io.gitlab.arturbosch.detekt")
        extensions.configure<io.gitlab.arturbosch.detekt.extensions.DetektExtension> {
            buildUponDefaultConfig = true
            config.setFrom(rootProject.file("config/detekt/detekt.yml"))
            baseline = file("detekt-baseline.xml")
            parallel = true
        }
        dependencies.add("detektPlugins", rootProject.libs.detekt.formatting)
        // Detekt 1.23 embeds the Kotlin 2.0.21 compiler; keep the project's Kotlin version off its classpath.
        configurations.matching { it.name == "detekt" }.configureEach {
            resolutionStrategy.eachDependency {
                if (requested.group == "org.jetbrains.kotlin") useVersion("2.0.21")
            }
        }
        tasks.withType<io.gitlab.arturbosch.detekt.Detekt>().configureEach {
            jvmTarget = "17"
            reports {
                html.required.set(true)
                xml.required.set(false)
                sarif.required.set(false)
                txt.required.set(false)
                md.required.set(false)
            }
        }
    }
}
