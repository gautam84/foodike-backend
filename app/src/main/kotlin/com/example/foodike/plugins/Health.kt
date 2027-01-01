package com.example.foodike.plugins

import com.example.foodike.persistence.dbQuery
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.application
import io.ktor.server.routing.get
import io.lettuce.core.api.StatefulRedisConnection
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.sql.transactions.TransactionManager
import org.koin.core.context.GlobalContext

@Serializable
data class HealthResponse(val status: String)

@Serializable
data class ReadinessResponse(val status: String, val database: String, val redis: String)

/** Liveness, readiness and Prometheus scrape endpoints. Caddy blocks /metrics from the internet. */
fun Route.healthRoutes() {
    get("/health") {
        call.respond(HealthResponse(status = "UP"))
    }

    get("/ready") {
        val database = try {
            dbQuery { TransactionManager.current().exec("SELECT 1") { } }
            "UP"
        } catch (_: Exception) {
            "DOWN"
        }
        val redisConnection = GlobalContext.get().getOrNull<StatefulRedisConnection<String, String>>()
        val redis = when {
            redisConnection == null -> "FALLBACK"
            runCatching { redisConnection.sync().ping() == "PONG" }.getOrDefault(false) -> "UP"
            else -> "DOWN"
        }
        val ready = database == "UP" && redis != "DOWN"
        call.respond(
            if (ready) HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable,
            ReadinessResponse(status = if (ready) "UP" else "DOWN", database = database, redis = redis),
        )
    }

    get("/metrics") {
        val registry = application.attributes[PrometheusRegistryKey]
        call.respondText(registry.scrape(), ContentType.parse("text/plain; version=0.0.4; charset=utf-8"))
    }
}
