package com.example.foodike.integration

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ProductionGuardTest {

    private val productionReady = mapOf(
        "app.env" to "production",
        "jwt.secret" to "x".repeat(48),
        "storage.publicBaseUrl" to "https://foodike.example.com/media",
    )

    @Test
    fun productionRefusesDefaultJwtSecret() {
        val error = assertFailsWith<IllegalStateException> {
            foodikeTest(overrides = productionReady + ("jwt.secret" to "local-dev-secret")) { startApplication() }
        }
        assertTrue(error.message!!.contains("JWT_SECRET"), error.message)
    }

    @Test
    fun productionRefusesInMemoryDatabaseAndLocalhostMediaUrls() {
        val error = assertFailsWith<IllegalStateException> {
            foodikeTest(
                overrides = productionReady + ("storage.publicBaseUrl" to "http://localhost:8080/media")
            ) { startApplication() }
        }
        val message = error.message!!
        assertTrue(message.contains("DB_URL"), message)
        assertTrue(message.contains("STORAGE_PUBLIC_BASE_URL"), message)
    }

    @Test
    fun developmentStartsWithDefaults() = foodikeTest {
        assertEquals(HttpStatusCode.OK, client.get("/health").status)
    }

    @Test
    fun rateLimitsPerClientAndWeighsOtpSends() = foodikeTest(overrides = mapOf("rateLimit.requestsPerMinute" to "40")) {
        // 40 tokens per minute: an OTP send costs 20, so the third one from the same client is refused.
        repeat(2) {
            val ok = client.post("/api/v1/auth/send-otp") {
                header("X-Forwarded-For", "203.0.113.7")
                contentType(ContentType.Application.Json)
                setBody("""{"phone":"${randomPhone()}"}""")
            }
            assertEquals(HttpStatusCode.OK, ok.status)
        }
        val limited = client.post("/api/v1/auth/send-otp") {
            header("X-Forwarded-For", "203.0.113.7")
            contentType(ContentType.Application.Json)
            setBody("""{"phone":"${randomPhone()}"}""")
        }
        assertEquals(HttpStatusCode.TooManyRequests, limited.status)

        // Another client is unaffected, and health probes are never limited.
        val other = client.get("/api/v1/restaurants") { header("X-Forwarded-For", "198.51.100.9") }
        assertEquals(HttpStatusCode.OK, other.status)
        repeat(
            50
        ) { assertEquals(HttpStatusCode.OK, client.get("/health") { header("X-Forwarded-For", "203.0.113.7") }.status) }
    }
}
