package com.example.foodike.integration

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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AdminRoleTest {

    @Test
    fun bootstrapAdminPromotesUserAndNewRoleAppearsAfterRefresh() {
        val adminPhone = randomPhone()
        foodikeTest(overrides = mapOf("auth.adminPhones" to "+910000000000, $adminPhone")) {
            val adminLogin = loginWithOtp(adminPhone)
            val adminToken = jsonString(adminLogin, "accessToken")
            val adminMe = client.get("/api/v1/auth/me") { header(HttpHeaders.Authorization, "Bearer $adminToken") }
            assertTrue(compact(adminMe.bodyAsText()).contains("\"role\":\"ADMIN\""), adminMe.bodyAsText())

            val userLogin = loginWithOtp(randomPhone())
            val userToken = jsonString(userLogin, "accessToken")
            val userRefresh = jsonString(userLogin, "refreshToken")
            val userId = jsonString(
                client.get("/api/v1/auth/me") { header(HttpHeaders.Authorization, "Bearer $userToken") }.bodyAsText(),
                "id",
            )

            // A customer cannot use admin endpoints.
            val forbidden = client.patch("/api/v1/admin/users/$userId/role") {
                header(HttpHeaders.Authorization, "Bearer $userToken")
                contentType(ContentType.Application.Json)
                setBody("""{"role":"ADMIN"}""")
            }
            assertEquals(HttpStatusCode.Forbidden, forbidden.status)

            val promote = client.patch("/api/v1/admin/users/$userId/role") {
                header(HttpHeaders.Authorization, "Bearer $adminToken")
                contentType(ContentType.Application.Json)
                setBody("""{"role":"RESTAURANT_OWNER"}""")
            }
            assertEquals(HttpStatusCode.OK, promote.status, promote.bodyAsText())
            assertTrue(compact(promote.bodyAsText()).contains("\"role\":\"RESTAURANT_OWNER\""))

            val invalidRole = client.patch("/api/v1/admin/users/$userId/role") {
                header(HttpHeaders.Authorization, "Bearer $adminToken")
                contentType(ContentType.Application.Json)
                setBody("""{"role":"KING"}""")
            }
            assertEquals(HttpStatusCode.BadRequest, invalidRole.status)

            val refreshed = client.post("/api/v1/auth/refresh") {
                contentType(ContentType.Application.Json)
                setBody("""{"refreshToken":"$userRefresh"}""")
            }
            assertEquals(HttpStatusCode.OK, refreshed.status, refreshed.bodyAsText())
            val newToken = jsonString(refreshed.bodyAsText(), "accessToken")
            val me = client.get("/api/v1/auth/me") { header(HttpHeaders.Authorization, "Bearer $newToken") }
            assertTrue(compact(me.bodyAsText()).contains("\"role\":\"RESTAURANT_OWNER\""), me.bodyAsText())

            val owners = client.get("/api/v1/admin/users?role=RESTAURANT_OWNER&size=100") {
                header(HttpHeaders.Authorization, "Bearer $adminToken")
            }
            assertEquals(HttpStatusCode.OK, owners.status)
            assertTrue(owners.bodyAsText().contains(userId), owners.bodyAsText())
        }
    }

    @Test
    fun adminCannotDemoteThemselves() {
        val adminPhone = randomPhone()
        foodikeTest(overrides = mapOf("auth.adminPhones" to adminPhone)) {
            val adminToken = jsonString(loginWithOtp(adminPhone), "accessToken")
            val adminId = jsonString(
                client.get("/api/v1/auth/me") { header(HttpHeaders.Authorization, "Bearer $adminToken") }.bodyAsText(),
                "id",
            )
            val response = client.patch("/api/v1/admin/users/$adminId/role") {
                header(HttpHeaders.Authorization, "Bearer $adminToken")
                contentType(ContentType.Application.Json)
                setBody("""{"role":"CUSTOMER"}""")
            }
            assertEquals(HttpStatusCode.Conflict, response.status, response.bodyAsText())
        }
    }

}
