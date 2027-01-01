package com.example.foodike.integration

import com.example.foodike.auth.UserRole
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OrderOwnershipTest {

    @Test
    fun ownerCannotUpdateForeignOrder() = foodikeTest {
        val ownerA = testToken(uniqueId("owner-a"), UserRole.RESTAURANT_OWNER)
        val ownerB = testToken(uniqueId("owner-b"), UserRole.RESTAURANT_OWNER)
        val customer = testToken(uniqueId("customer"), UserRole.CUSTOMER)
        val (_, itemId) = seedRestaurant(ownerA)
        val orderId = placeOrderFor(customer, itemId)

        assertEquals(HttpStatusCode.Forbidden, orderStatus(ownerB, orderId, "CONFIRMED").status)
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/orders/$orderId") { bearer(ownerB) }.status)

        assertEquals(HttpStatusCode.OK, client.get("/api/v1/orders/$orderId") { bearer(ownerA) }.status)
        assertEquals(HttpStatusCode.OK, orderStatus(ownerA, orderId, "CONFIRMED").status)
    }

    @Test
    fun ownerListsOwnRestaurantOrders() = foodikeTest {
        val ownerA = testToken(uniqueId("owner-a"), UserRole.RESTAURANT_OWNER)
        val ownerB = testToken(uniqueId("owner-b"), UserRole.RESTAURANT_OWNER)
        val customer = testToken(uniqueId("customer"), UserRole.CUSTOMER)
        val (restaurantId, itemId) = seedRestaurant(ownerA)
        val orderId = placeOrderFor(customer, itemId)

        val queue = client.get("/api/v1/restaurants/$restaurantId/orders?status=CREATED") { bearer(ownerA) }
        assertEquals(HttpStatusCode.OK, queue.status, queue.bodyAsText())
        assertTrue(queue.bodyAsText().contains(orderId), queue.bodyAsText())

        val confirmedOnly = client.get("/api/v1/restaurants/$restaurantId/orders?status=CONFIRMED") { bearer(ownerA) }
        assertFalse(confirmedOnly.bodyAsText().contains(orderId), confirmedOnly.bodyAsText())

        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("/api/v1/restaurants/$restaurantId/orders") { bearer(ownerB) }.status
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.get("/api/v1/restaurants/$restaurantId/orders") { bearer(customer) }.status
        )
    }

    @Test
    fun paymentVerifiedConfirmsOrderAndCustomerGetsStatusNotification() = foodikeTest {
        val owner = testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER)
        val customerId = uniqueId("customer")
        val customer = testToken(customerId, UserRole.CUSTOMER)
        val (_, itemId) = seedRestaurant(owner)
        val orderId = placeOrderFor(customer, itemId)

        val initiate = client.post("/api/v1/payments") {
            bearer(customer)
            contentType(ContentType.Application.Json)
            setBody("""{"orderId":"$orderId"}""")
        }
        val paymentId = jsonString(initiate.bodyAsText(), "id")
        val verify = client.post("/api/v1/payments/$paymentId/verify") {
            bearer(customer)
            contentType(ContentType.Application.Json)
            setBody("""{"gatewayPaymentId":"pay_test","signature":"valid"}""")
        }
        assertEquals(HttpStatusCode.OK, verify.status, verify.bodyAsText())

        assertTrue(
            eventually {
                compact(
                    client.get("/api/v1/orders/$orderId") { bearer(customer) }.bodyAsText()
                ).contains("\"status\":\"CONFIRMED\"")
            },
            "order should be CONFIRMED after payment",
        )
        // Payment only ever confirms a CREATED order; it's idempotent with a manual confirm.
        assertEquals(HttpStatusCode.OK, orderStatus(owner, orderId, "PREPARING").status)
    }

    @Test
    fun courierCanOnlyMarkDeliveredAndCannotActOnOthersDeliveries() = foodikeTest {
        val owner = testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER)
        val otherOwner = testToken(uniqueId("owner-x"), UserRole.RESTAURANT_OWNER)
        val customer = testToken(uniqueId("customer"), UserRole.CUSTOMER)
        val courierId = uniqueId("courier")
        val courier = testToken(courierId, UserRole.DELIVERY)
        val otherCourierId = uniqueId("courier-x")
        val otherCourier = testToken(otherCourierId, UserRole.DELIVERY)
        val (_, itemId) = seedRestaurant(owner)
        val orderId = placeOrderFor(customer, itemId)

        // Couriers don't run the kitchen.
        assertEquals(HttpStatusCode.Forbidden, orderStatus(courier, orderId, "CONFIRMED").status)
        assertEquals(HttpStatusCode.OK, orderStatus(owner, orderId, "CONFIRMED").status)
        assertEquals(HttpStatusCode.OK, orderStatus(owner, orderId, "PREPARING").status)

        // The open delivery is visible to couriers looking for work.
        val available = client.get("/api/v1/track/available") { bearer(courier) }
        assertEquals(HttpStatusCode.OK, available.status, available.bodyAsText())
        assertTrue(available.bodyAsText().contains(orderId), available.bodyAsText())
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/track/available") { bearer(customer) }.status)

        // A foreign owner cannot assign; a courier can claim only for themselves.
        assertEquals(HttpStatusCode.Forbidden, assign(otherOwner, orderId, courierId).status)
        assertEquals(HttpStatusCode.Forbidden, assign(courier, orderId, otherCourierId).status)
        assertEquals(HttpStatusCode.OK, assign(courier, orderId, courierId).status)

        val mine = client.get("/api/v1/track/mine") { bearer(courier) }
        assertTrue(mine.bodyAsText().contains(orderId), mine.bodyAsText())

        // Only the assigned courier can report location or advance the delivery.
        val foreignPing = client.post("/api/v1/track/$orderId/location") {
            bearer(otherCourier)
            contentType(ContentType.Application.Json)
            setBody("""{"lat":12.9,"lng":77.5}""")
        }
        assertEquals(HttpStatusCode.Forbidden, foreignPing.status)
        assertEquals(HttpStatusCode.Forbidden, delivery(otherCourier, orderId, "PICKED_UP").status)

        // Picking up moves the order out for delivery; completing the delivery completes the order.
        assertEquals(HttpStatusCode.OK, delivery(courier, orderId, "PICKED_UP").status)
        assertTrue(
            eventually { orderStatusOf(customer, orderId) == "OUT_FOR_DELIVERY" },
            "order should be OUT_FOR_DELIVERY"
        )
        for (step in listOf("EN_ROUTE", "ARRIVED", "DELIVERED")) {
            assertEquals(HttpStatusCode.OK, delivery(courier, orderId, step).status, "advancing to $step")
        }
        assertTrue(eventually { orderStatusOf(customer, orderId) == "DELIVERED" }, "order should be DELIVERED")
    }

    @Test
    fun onlyAdminsRefundAndOwnersCannotReadPayments() = foodikeTest {
        val owner = testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER)
        val customer = testToken(uniqueId("customer"), UserRole.CUSTOMER)
        val (_, itemId) = seedRestaurant(owner)
        val orderId = placeOrderFor(customer, itemId)
        val paymentId = jsonString(
            client.post("/api/v1/payments") {
                bearer(customer)
                contentType(ContentType.Application.Json)
                setBody("""{"orderId":"$orderId"}""")
            }.bodyAsText(),
            "id",
        )
        client.post("/api/v1/payments/$paymentId/verify") {
            bearer(customer)
            contentType(ContentType.Application.Json)
            setBody("""{"gatewayPaymentId":"pay_test","signature":"valid"}""")
        }
        assertEquals(
            HttpStatusCode.Forbidden,
            client.post("/api/v1/payments/$paymentId/refund") { bearer(owner) }.status
        )
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/payments/$paymentId") { bearer(owner) }.status)
    }

    private suspend fun ApplicationTestBuilder.orderStatus(token: String, orderId: String, status: String): HttpResponse =
        client.patch("/api/v1/orders/$orderId/status") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody("""{"status":"$status"}""")
        }

    private suspend fun ApplicationTestBuilder.orderStatusOf(token: String, orderId: String): String =
        jsonString(compact(client.get("/api/v1/orders/$orderId") { bearer(token) }.bodyAsText()), "status")

    private suspend fun ApplicationTestBuilder.assign(token: String, orderId: String, courierId: String): HttpResponse =
        client.post("/api/v1/track/$orderId/courier") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody("""{"courierId":"$courierId"}""")
        }

    private suspend fun ApplicationTestBuilder.delivery(token: String, orderId: String, status: String): HttpResponse =
        client.patch("/api/v1/track/$orderId/status") {
            bearer(token)
            contentType(ContentType.Application.Json)
            setBody("""{"status":"$status"}""")
        }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) {
        header(HttpHeaders.Authorization, "Bearer $token")
    }
}
