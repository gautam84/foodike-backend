package com.example.foodike.integration

import com.example.foodike.auth.UserRole
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Backend support for the admin console: full catalog, all orders, owner reassignment. */
class AdminConsoleTest {

    private val admin = testToken(uniqueId("admin"), UserRole.ADMIN)

    @Test
    fun disabledRestaurantsAreVisibleToAdminsOnly() = foodikeTest {
        val ownerId = uniqueId("owner")
        val owner = testToken(ownerId, UserRole.RESTAURANT_OWNER)
        val name = uniqueId("Hidden")
        val (restaurantId, _) = seedRestaurant(owner, name = name)
        val disable = client.patch("/api/v1/restaurants/$restaurantId") {
            bearer(owner)
            contentType(ContentType.Application.Json)
            setBody("""{"enabled":false}""")
        }
        assertEquals(HttpStatusCode.OK, disable.status)

        // The public catalog hides it, and asking for disabled ones requires an admin.
        assertFalse(client.get("/api/v1/restaurants?q=$name").bodyAsText().contains(restaurantId))
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/restaurants?enabled=false").status)
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/restaurants?enabled=all") { bearer(owner) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/v1/restaurants?enabled=maybe").status)

        val all = client.get("/api/v1/restaurants?enabled=all&q=$name") { bearer(admin) }
        assertEquals(HttpStatusCode.OK, all.status)
        assertTrue(all.bodyAsText().contains(restaurantId))
        val disabledOnly = client.get("/api/v1/restaurants?enabled=false&q=$name") { bearer(admin) }.bodyAsText()
        assertTrue(disabledOnly.contains(restaurantId))
    }

    @Test
    fun adminListsOrdersAcrossRestaurants() = foodikeTest {
        val (_, itemA) = seedRestaurant(testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER))
        val (_, itemB) = seedRestaurant(testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER))
        val orderA = placeOrderFor(testToken(uniqueId("customer"), UserRole.CUSTOMER), itemA)
        val orderB = placeOrderFor(testToken(uniqueId("customer"), UserRole.CUSTOMER), itemB)

        val customer = testToken(uniqueId("customer"), UserRole.CUSTOMER)
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/admin/orders") { bearer(customer) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/admin/orders").status)

        val created = client.get("/api/v1/admin/orders?status=CREATED&size=100") { bearer(admin) }
        assertEquals(HttpStatusCode.OK, created.status)
        val body = created.bodyAsText()
        assertTrue(body.contains(orderA) && body.contains(orderB), body)
        assertFalse(
            client.get("/api/v1/admin/orders?status=DELIVERED&size=100") { bearer(admin) }.bodyAsText().contains(orderA)
        )
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/v1/admin/orders?status=LOST") { bearer(admin) }.status)
    }

    @Test
    fun adminReassignsRestaurantOwner() = foodikeTest {
        val ownerA = testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER)
        val ownerBId = uniqueId("owner")
        val ownerB = testToken(ownerBId, UserRole.RESTAURANT_OWNER)
        val (restaurantId, _) = seedRestaurant(ownerA)

        val hijack = client.patch("/api/v1/restaurants/$restaurantId") {
            bearer(ownerA)
            contentType(ContentType.Application.Json)
            setBody("""{"ownerId":"$ownerBId"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, hijack.status, "owners cannot transfer restaurants")

        val transfer = client.patch("/api/v1/restaurants/$restaurantId") {
            bearer(admin)
            contentType(ContentType.Application.Json)
            setBody("""{"ownerId":"$ownerBId"}""")
        }
        assertEquals(HttpStatusCode.OK, transfer.status, transfer.bodyAsText())
        assertEquals(ownerBId, jsonString(transfer.bodyAsText(), "ownerId"))

        val rename = """{"name":"New name"}"""
        assertEquals(
            HttpStatusCode.OK,
            client.patch("/api/v1/restaurants/$restaurantId") {
                bearer(ownerB)
                contentType(ContentType.Application.Json)
                setBody(rename)
            }.status,
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            client.patch("/api/v1/restaurants/$restaurantId") {
                bearer(ownerA)
                contentType(ContentType.Application.Json)
                setBody(rename)
            }.status,
        )
    }

    private fun io.ktor.client.request.HttpRequestBuilder.bearer(token: String) =
        header(HttpHeaders.Authorization, "Bearer $token")
}
