package com.example.foodike.integration

import com.example.foodike.auth.UserRole
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NearbySearchTest {

    @Test
    fun nearbySearchOrdersByDistanceAndRespectsRadius() = foodikeTest {
        val owner = testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER)
        // A spot far from any other test data so results are deterministic.
        val originLat = -33.0
        val originLng = 151.0
        val tag = "Geo${uniqueId("t").takeLast(6)}"
        // 0.009° of latitude ≈ 1 km.
        seedRestaurant(owner, name = "$tag Three", latitude = originLat + 0.027, longitude = originLng)
        seedRestaurant(owner, name = "$tag One", latitude = originLat + 0.009, longitude = originLng)
        seedRestaurant(owner, name = "$tag Twenty", latitude = originLat + 0.18, longitude = originLng)

        val response = client.get("/api/v1/restaurants?lat=$originLat&lng=$originLng&radiusKm=5&size=50")
        val body = response.bodyAsText()
        assertEquals(HttpStatusCode.OK, response.status, body)
        val oneAt = body.indexOf("$tag One")
        val threeAt = body.indexOf("$tag Three")
        assertTrue(oneAt in 0 until threeAt, "nearest first: $body")
        assertFalse(body.contains("$tag Twenty"), "20 km is outside a 5 km radius: $body")

        val distances = Regex(
            """"distanceKm"\s*:\s*([0-9.]+)"""
        ).findAll(body).map { it.groupValues[1].toDouble() }.toList()
        assertEquals(2, distances.size, body)
        assertTrue(abs(distances[0] - 1.0) < 0.2, "≈1 km: $distances")
        assertTrue(abs(distances[1] - 3.0) < 0.2, "≈3 km: $distances")

        val wide = client.get("/api/v1/restaurants?lat=$originLat&lng=$originLng&radiusKm=25&size=50").bodyAsText()
        assertTrue(wide.contains("$tag Twenty"), wide)
    }

    @Test
    fun invalidCoordinatesAreRejected() = foodikeTest {
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/v1/restaurants?lat=12.9").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/v1/restaurants?lat=95&lng=10").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/v1/restaurants?lat=12&lng=abc").status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/v1/restaurants?lat=12&lng=77&radiusKm=500").status)
        // Without coordinates there is no distance in the response.
        assertFalse(client.get("/api/v1/restaurants").bodyAsText().contains("\"distanceKm\":"))
    }
}
