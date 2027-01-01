package com.example.foodike.integration

import com.example.foodike.auth.UserRole
import com.example.foodike.notification.domain.model.DevicePlatform
import com.example.foodike.notification.domain.model.DeviceToken
import com.example.foodike.notification.domain.model.Notification
import com.example.foodike.notification.domain.model.NotificationChannel
import com.example.foodike.notification.domain.model.NotificationType
import com.example.foodike.notification.domain.port.DeviceTokenRepository
import com.example.foodike.notification.domain.port.PushGateway
import com.example.foodike.notification.domain.port.PushMessage
import com.example.foodike.notification.domain.port.PushResult
import com.example.foodike.notification.infrastructure.dispatch.ChannelNotificationSender
import com.example.foodike.notification.infrastructure.dispatch.FcmHttp
import com.example.foodike.notification.infrastructure.dispatch.FcmPushGateway
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PushNotificationTest {

    @Test
    fun fcmGatewayMapsResponsesAndSendsV1Payload() = runBlocking {
        val calls = mutableListOf<Triple<String, String, String>>()
        val http = FcmHttp { url, bearer, body ->
            calls += Triple(url, bearer, body)
            when {
                body.contains("tok-ok") -> 200 to """{"name":"projects/demo/messages/1"}"""
                body.contains(
                    "tok-gone"
                ) -> 404 to """{"error":{"status":"NOT_FOUND","details":[{"errorCode":"UNREGISTERED"}]}}"""
                body.contains(
                    "tok-bad"
                ) -> 400 to """{"error":{"status":"INVALID_ARGUMENT","message":"The registration token is not a valid FCM registration token"}}"""
                else -> 503 to """{"error":{"status":"UNAVAILABLE"}}"""
            }
        }
        val gateway = FcmPushGateway(projectId = "demo", accessToken = { "access-123" }, http = http)
        val message = PushMessage(title = "Order confirmed", body = "On its way soon", data = mapOf("orderId" to "o-1"))

        assertEquals(PushResult.DELIVERED, gateway.send("tok-ok", message))
        assertEquals(PushResult.UNREGISTERED, gateway.send("tok-gone", message))
        assertEquals(PushResult.UNREGISTERED, gateway.send("tok-bad", message))
        assertEquals(PushResult.FAILED, gateway.send("tok-flaky", message))

        val (url, bearer, body) = calls.first()
        assertEquals("https://fcm.googleapis.com/v1/projects/demo/messages:send", url)
        assertEquals("access-123", bearer)
        val compactBody = compact(body)
        assertTrue(compactBody.contains("\"token\":\"tok-ok\""), body)
        assertTrue(compactBody.contains("\"title\":\"Orderconfirmed\""), body)
        assertTrue(compactBody.contains("\"orderId\":\"o-1\""), body)
    }

    @Test
    fun prunesUnregisteredTokens() = runBlocking {
        val repo = FakeDeviceTokens(mutableListOf(device("tok-a"), device("tok-b")))
        val gateway =
            PushGateway { token, _ -> if (token == "tok-a") PushResult.DELIVERED else PushResult.UNREGISTERED }
        val sender = ChannelNotificationSender(deviceTokens = repo, push = gateway)

        assertTrue(sender.send(notification()))
        assertEquals(listOf("tok-a"), repo.tokens.map { it.token })
    }

    @Test
    fun pushFailsOnlyWhenEveryDeviceFails() = runBlocking {
        val allFailing = ChannelNotificationSender(
            deviceTokens = FakeDeviceTokens(mutableListOf(device("tok-a"))),
            push = PushGateway { _, _ -> PushResult.FAILED },
        )
        assertFalse(allFailing.send(notification()))

        val noDevices =
            ChannelNotificationSender(
                deviceTokens = FakeDeviceTokens(mutableListOf()),
                push = PushGateway { _, _ -> PushResult.FAILED }
            )
        assertTrue(noDevices.send(notification()), "in-app inbox delivery counts when the user has no devices")
    }

    @Test
    fun registersAndRemovesDeviceToken() = foodikeTest {
        val token = testToken(uniqueId("user"), UserRole.CUSTOMER)
        val fcmToken = uniqueId("fcm")

        val register = client.post("/api/v1/notifications/devices") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"token":"$fcmToken","platform":"ANDROID"}""")
        }
        assertEquals(HttpStatusCode.NoContent, register.status, register.bodyAsText())

        val invalid = client.post("/api/v1/notifications/devices") {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            setBody("""{"token":"","platform":"ANDROID"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)

        val remove = client.delete("/api/v1/notifications/devices/$fcmToken") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.NoContent, remove.status)
        val removeAgain = client.delete("/api/v1/notifications/devices/$fcmToken") {
            header(HttpHeaders.Authorization, "Bearer $token")
        }
        assertEquals(HttpStatusCode.NotFound, removeAgain.status)
    }

    @Test
    fun orderStatusChangeNotifiesCustomerAndPaidOrderNotifiesOwner() = foodikeTest {
        val ownerId = uniqueId("owner")
        val owner = testToken(ownerId, UserRole.RESTAURANT_OWNER)
        val customer = testToken(uniqueId("customer"), UserRole.CUSTOMER)
        val (_, itemId) = seedRestaurant(owner)
        val orderId = placeOrderFor(customer, itemId)

        val paymentId = jsonString(
            client.post("/api/v1/payments") {
                header(HttpHeaders.Authorization, "Bearer $customer")
                contentType(ContentType.Application.Json)
                setBody("""{"orderId":"$orderId"}""")
            }.bodyAsText(),
            "id",
        )
        client.post("/api/v1/payments/$paymentId/verify") {
            header(HttpHeaders.Authorization, "Bearer $customer")
            contentType(ContentType.Application.Json)
            setBody("""{"gatewayPaymentId":"pay_test","signature":"valid"}""")
        }

        assertTrue(
            eventually { inbox(owner).contains("New order") },
            "owner should be told about the paid order: ${inbox(owner)}",
        )
        assertTrue(eventually { inbox(customer).contains("Order confirmed") }, inbox(customer))

        client.patch("/api/v1/orders/$orderId/status") {
            header(HttpHeaders.Authorization, "Bearer $owner")
            contentType(ContentType.Application.Json)
            setBody("""{"status":"PREPARING"}""")
        }
        assertTrue(eventually { inbox(customer).contains("being prepared") }, inbox(customer))

        val unread = client.get(
            "/api/v1/notifications/unread-count"
        ) { header(HttpHeaders.Authorization, "Bearer $customer") }
        assertEquals(HttpStatusCode.OK, unread.status)
        assertTrue(jsonNumber(unread.bodyAsText(), "count") >= 2.0, unread.bodyAsText())
    }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.inbox(token: String): String =
        client.get("/api/v1/notifications?size=100") { header(HttpHeaders.Authorization, "Bearer $token") }.bodyAsText()

    private fun device(token: String) = DeviceToken(
        id = token,
        userId = "user-1",
        token = token,
        platform = DevicePlatform.ANDROID,
        createdAt = Instant.EPOCH,
        lastSeenAt = Instant.EPOCH,
    )

    private fun notification() = Notification(
        id = "n-1",
        userId = "user-1",
        type = NotificationType.ORDER_STATUS,
        channel = NotificationChannel.PUSH,
        title = "Order confirmed",
        body = "The restaurant accepted your order",
        createdAt = Instant.EPOCH,
    )

    private class FakeDeviceTokens(val tokens: MutableList<DeviceToken>) : DeviceTokenRepository {
        override suspend fun register(userId: String, token: String, platform: DevicePlatform) = error("unused")
        override suspend fun findByUser(userId: String): List<DeviceToken> = tokens.filter { it.userId == userId }
        override suspend fun remove(userId: String, token: String): Boolean = tokens.removeIf { it.token == token }
        override suspend fun removeToken(token: String) {
            tokens.removeIf { it.token == token }
        }
    }
}
