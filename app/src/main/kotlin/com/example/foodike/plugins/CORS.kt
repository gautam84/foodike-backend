package com.example.foodike.plugins

import io.ktor.http.HttpHeaders
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.cors.routing.CORS

fun Application.configureCors() {
    val hosts = environment.config.property("app.corsHosts").getString()
        .split(',').map(String::trim).filter(String::isNotEmpty)
    install(CORS) {
        if (hosts.isEmpty() || "*" in hosts) {
            anyHost()
        } else {
            hosts.forEach { origin ->
                val scheme = origin.substringBefore("://", "https")
                allowHost(origin.substringAfter("://"), schemes = listOf(scheme))
            }
        }
        allowMethod(io.ktor.http.HttpMethod.Patch)
        allowMethod(io.ktor.http.HttpMethod.Put)
        allowMethod(io.ktor.http.HttpMethod.Delete)
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
    }
}
