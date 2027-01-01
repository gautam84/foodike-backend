package com.example.foodike.integration

import com.example.foodike.auth.JwtConfig
import com.example.foodike.auth.JwtService
import com.example.foodike.auth.UserPrincipal
import com.example.foodike.auth.UserRole
import com.example.foodike.user.infrastructure.auth.ConsoleOtpProvider
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.config.mergeWith
import io.ktor.server.config.yaml.YamlConfig
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlin.random.Random

/** Boots the real module from application.yaml, optionally overriding individual config keys. */
fun foodikeTest(
    overrides: Map<String, String> = emptyMap(),
    block: suspend ApplicationTestBuilder.() -> Unit,
) = testApplication {
    environment {
        val base = YamlConfig("application.yaml") ?: error("application.yaml not found on classpath")
        config = if (overrides.isEmpty()) base else base.mergeWith(MapApplicationConfig(*overrides.toList().toTypedArray()))
    }
    block()
}

fun testToken(userId: String, role: UserRole): String =
    JwtService(JwtConfig(secret = "local-dev-secret", issuer = "foodike", audience = "foodike-clients"))
        .generateAccessToken(UserPrincipal(userId = userId, role = role))

fun jsonString(json: String, key: String): String =
    Regex(""""$key"\s*:\s*"([^"]*)"""").find(json)?.groupValues?.get(1)
        ?: error("Missing key '$key' in response: $json")

fun jsonNumber(json: String, key: String): Double =
    Regex(""""$key"\s*:\s*(-?[0-9.]+)""").find(json)?.groupValues?.get(1)?.toDouble()
        ?: error("Missing numeric key '$key' in response: $json")

fun randomPhone(): String = "+91" + (6_000_000_000L + Random.nextLong(0, 3_999_999_999L))

fun uniqueId(prefix: String): String = "$prefix-${Random.nextLong(Long.MAX_VALUE)}"

/** Response body with all whitespace removed, so assertions ignore pretty-printing. */
fun compact(body: String): String = body.replace(Regex("\\s+"), "")

/** Logs a phone in through the real OTP flow and returns the verify-otp response body. */
suspend fun io.ktor.server.testing.ApplicationTestBuilder.loginWithOtp(phone: String): String {
    val send = client.post("/api/v1/auth/send-otp") {
        contentType(ContentType.Application.Json)
        setBody("""{"phone":"$phone"}""")
    }
    check(send.status == HttpStatusCode.OK) { "send-otp failed: ${send.bodyAsText()}" }
    val otp = checkNotNull(ConsoleOtpProvider.peekLatestOtp(phone)) { "No OTP captured for $phone" }
    val verify = client.post("/api/v1/auth/verify-otp") {
        contentType(ContentType.Application.Json)
        setBody("""{"phone":"$phone","otp":"$otp"}""")
    }
    check(verify.status == HttpStatusCode.OK) { "verify-otp failed: ${verify.bodyAsText()}" }
    return verify.bodyAsText()
}
