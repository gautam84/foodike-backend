package com.example.foodike.integration

import com.example.foodike.auth.JwtConfig
import com.example.foodike.auth.JwtService
import com.example.foodike.auth.UserPrincipal
import com.example.foodike.auth.UserRole
import com.example.foodike.user.infrastructure.auth.ConsoleOtpProvider
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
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

/** Creates a restaurant (optionally geolocated) with one category and one item. Returns (restaurantId, itemId). */
suspend fun io.ktor.server.testing.ApplicationTestBuilder.seedRestaurant(
    ownerToken: String,
    price: Int = 20000,
    deliveryFee: Int = 0,
    minOrder: Int = 0,
    latitude: Double? = null,
    longitude: Double? = null,
    name: String = "Eatery ${Random.nextInt(1_000_000)}",
): Pair<String, String> {
    val geo = if (latitude != null && longitude != null) ""","latitude":$latitude,"longitude":$longitude""" else ""
    val restaurant = client.post("/api/v1/restaurants") {
        contentType(ContentType.Application.Json)
        header(HttpHeaders.Authorization, "Bearer $ownerToken")
        setBody(
            """{"name":"$name","line1":"1 Road","city":"Bengaluru","state":"Karnataka","postalCode":"560001",""" +
                """"country":"IN","deliveryFee":$deliveryFee,"minOrder":$minOrder$geo}""",
        )
    }
    check(restaurant.status == HttpStatusCode.Created) { "create restaurant failed: ${restaurant.bodyAsText()}" }
    val restaurantId = jsonString(restaurant.bodyAsText(), "id")
    val category = client.post("/api/v1/restaurants/$restaurantId/categories") {
        contentType(ContentType.Application.Json)
        header(HttpHeaders.Authorization, "Bearer $ownerToken")
        setBody("""{"name":"Mains","sortOrder":1}""")
    }
    val categoryId = jsonString(category.bodyAsText(), "id")
    val item = client.post("/api/v1/categories/$categoryId/items") {
        contentType(ContentType.Application.Json)
        header(HttpHeaders.Authorization, "Bearer $ownerToken")
        setBody("""{"name":"Dish ${Random.nextInt(1_000_000)}","priceAmount":$price}""")
    }
    check(item.status == HttpStatusCode.Created) { "create item failed: ${item.bodyAsText()}" }
    return restaurantId to jsonString(item.bodyAsText(), "id")
}

/** Puts one [itemId] in the customer's cart and checks out. Returns the order id. */
suspend fun io.ktor.server.testing.ApplicationTestBuilder.placeOrderFor(customerToken: String, itemId: String): String {
    client.post("/api/v1/cart/items") {
        contentType(ContentType.Application.Json)
        header(HttpHeaders.Authorization, "Bearer $customerToken")
        setBody("""{"menuItemId":"$itemId","quantity":1}""")
    }
    val checkout = client.post("/api/v1/orders") {
        contentType(ContentType.Application.Json)
        header(HttpHeaders.Authorization, "Bearer $customerToken")
        setBody("{}")
    }
    check(checkout.status == HttpStatusCode.Created) { "checkout failed: ${checkout.bodyAsText()}" }
    return jsonString(checkout.bodyAsText(), "id")
}

/** Polls [probe] until it returns true or [timeoutMillis] elapses; events are delivered asynchronously. */
suspend fun eventually(timeoutMillis: Long = 3000, probe: suspend () -> Boolean): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (System.currentTimeMillis() < deadline) {
        if (probe()) return true
        kotlinx.coroutines.delay(50)
    }
    return probe()
}
