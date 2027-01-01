package com.example.foodike.integration

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HealthMetricsTest {

    @Test
    fun healthReadinessAndMetricsAreExposed() = foodikeTest {
        val health = client.get("/health")
        assertEquals(HttpStatusCode.OK, health.status)
        assertTrue(compact(health.bodyAsText()).contains("\"status\":\"UP\""), health.bodyAsText())

        val ready = client.get("/ready")
        val readyBody = compact(ready.bodyAsText())
        assertEquals(HttpStatusCode.OK, ready.status, readyBody)
        assertTrue(readyBody.contains("\"database\":\"UP\""), readyBody)
        assertTrue(readyBody.contains("\"redis\":\"UP\"") || readyBody.contains("\"redis\":\"FALLBACK\""), readyBody)

        val metrics = client.get("/metrics")
        assertEquals(HttpStatusCode.OK, metrics.status)
        assertTrue(metrics.bodyAsText().contains("ktor_http_server_requests"), metrics.bodyAsText().take(500))
    }

    @Test
    fun swaggerServesTheFullApiSpec() = foodikeTest {
        assertEquals(HttpStatusCode.OK, client.get("/docs").status)
        val spec = client.get("/docs/documentation.yaml")
        assertEquals(HttpStatusCode.OK, spec.status)
        val text = spec.bodyAsText()
        listOf(
            "/api/v1/orders",
            "/api/v1/track/{orderId}/live",
            "/api/v1/admin/users",
            "/api/v1/notifications/devices"
        ).forEach {
            assertTrue(text.contains(it), "spec is missing $it")
        }
    }
}
