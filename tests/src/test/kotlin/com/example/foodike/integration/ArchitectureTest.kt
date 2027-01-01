package com.example.foodike.integration

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

/**
 * Enforces the architecture described in CLAUDE.md on the compiled production classes:
 * services never touch each other, shared modules never touch services, and each service's
 * domain layer stays free of frameworks and of its own adapters.
 */
class ArchitectureTest {

    private val services = listOf("user", "restaurant", "order", "payment", "notification", "tracking")
    private val shared = listOf("common", "events", "auth", "persistence", "storage")

    @Test
    fun servicesDoNotDependOnEachOther() {
        services.forEach { service ->
            val others = services.filter { it != service }.map { "$ROOT.$it.." }
            noClasses().that().resideInAPackage("$ROOT.$service..")
                .should().dependOnClassesThat().resideInAnyPackage(*others.toTypedArray())
                .because("services talk through ports and the EventBus; cross-service wiring lives in app/adapters")
                .check(classes)
        }
    }

    @Test
    fun sharedModulesDoNotDependOnServicesOrApp() {
        val forbidden = services.map { "$ROOT.$it.." } + listOf("$ROOT.plugins..", "$ROOT.adapters..", "$ROOT.di..")
        noClasses().that().resideInAnyPackage(*shared.map { "$ROOT.$it.." }.toTypedArray())
            .should().dependOnClassesThat().resideInAnyPackage(*forbidden.toTypedArray())
            .because("shared/* sits below every service")
            .check(classes)
    }

    @Test
    fun domainLayerIsFrameworkFree() {
        noClasses().that().resideInAnyPackage(*services.map { "$ROOT.$it.domain.." }.toTypedArray())
            .should().dependOnClassesThat().resideInAnyPackage(
                "..infrastructure..",
                "$ROOT.*.api..",
                "$ROOT.*.di..",
                "io.ktor..",
                "org.jetbrains.exposed..",
                "org.koin..",
                "io.lettuce..",
                "io.minio..",
            )
            .because("domain holds business rules; frameworks and adapters plug in through ports")
            .check(classes)
    }

    @Test
    fun apiLayerDoesNotReachIntoInfrastructure() {
        noClasses().that().resideInAnyPackage(*services.map { "$ROOT.$it.api.." }.toTypedArray())
            .should().dependOnClassesThat().resideInAnyPackage(
                *services.map { "$ROOT.$it.infrastructure.." }.toTypedArray()
            )
            .because("routes call domain services; repositories and gateways are wired by Koin")
            .check(classes)
    }

    private companion object {
        const val ROOT = "com.example.foodike"

        val classes: JavaClasses = ClassFileImporter()
            .withImportOption(ImportOption.DoNotIncludeTests())
            .importPackages(ROOT)
    }
}
