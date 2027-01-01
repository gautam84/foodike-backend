package com.example.foodike.plugins

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.metrics.micrometer.MicrometerMetrics
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.request.path
import io.ktor.util.AttributeKey
import io.micrometer.core.instrument.binder.jvm.JvmGcMetrics
import io.micrometer.core.instrument.binder.jvm.JvmMemoryMetrics
import io.micrometer.core.instrument.binder.jvm.JvmThreadMetrics
import io.micrometer.core.instrument.binder.system.ProcessorMetrics
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import org.slf4j.event.Level

val PrometheusRegistryKey = AttributeKey<PrometheusMeterRegistry>("PrometheusRegistry")

fun Application.configureMonitoring() {
    install(CallLogging) {
        level = Level.INFO
        // Probes and scrapes would otherwise dominate the log.
        filter { call -> call.request.path().let { it != "/health" && it != "/ready" && it != "/metrics" } }
    }

    val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
    attributes.put(PrometheusRegistryKey, registry)
    install(MicrometerMetrics) {
        this.registry = registry
        meterBinders = listOf(JvmMemoryMetrics(), JvmGcMetrics(), JvmThreadMetrics(), ProcessorMetrics())
    }
}
