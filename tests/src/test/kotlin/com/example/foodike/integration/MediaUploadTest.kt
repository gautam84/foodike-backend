package com.example.foodike.integration

import com.example.foodike.auth.UserRole
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MediaUploadTest {

    private val uploadDir = Files.createTempDirectory("foodike-uploads").toFile()
    private val storageOverrides = mapOf(
        "storage.provider" to "local",
        "storage.local.dir" to uploadDir.absolutePath,
        "storage.publicBaseUrl" to "http://localhost/media",
        "storage.maxUploadBytes" to "65536",
    )

    @Test
    fun ownerUploadsMenuImageAndReplacingDeletesTheOldFile() = foodikeTest(storageOverrides) {
        val owner = testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER)
        val (_, itemId) = seedRestaurant(owner)

        val first = upload("/api/v1/items/$itemId/image", owner, PNG + ByteArray(32) { 1 }, "image/png", "dish.png")
        assertEquals(HttpStatusCode.OK, first.status, first.bodyAsText())
        val firstUrl = jsonString(first.bodyAsText(), "imageUrl")
        assertTrue(
            firstUrl.startsWith("http://localhost/media/menu-items/$itemId/") && firstUrl.endsWith(".png"),
            firstUrl
        )

        val stored = uploadDir.resolve(firstUrl.removePrefix("http://localhost/media/")).toPath()
        assertEquals(
            "rw-r--r--",
            PosixFilePermissions.toString(Files.getPosixFilePermissions(stored)),
            "Caddy must be able to read media"
        )

        val served = client.get(firstUrl.removePrefix("http://localhost"))
        assertEquals(HttpStatusCode.OK, served.status)
        assertContentEquals(PNG + ByteArray(32) { 1 }, served.bodyAsBytes())

        val second = upload("/api/v1/items/$itemId/image", owner, JPEG + ByteArray(16), "image/jpeg", "dish.jpg")
        assertEquals(HttpStatusCode.OK, second.status, second.bodyAsText())
        val secondUrl = jsonString(second.bodyAsText(), "imageUrl")
        assertNotEquals(firstUrl, secondUrl)
        assertTrue(secondUrl.endsWith(".jpg"), secondUrl)
        assertFalse(
            uploadDir.resolve(firstUrl.removePrefix("http://localhost/media/")).exists(),
            "old image should be deleted"
        )
    }

    @Test
    fun ownerUploadsRestaurantImageAndUserUploadsAvatar() = foodikeTest(storageOverrides) {
        val owner = testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER)
        val (restaurantId, _) = seedRestaurant(owner)
        val restaurant = upload("/api/v1/restaurants/$restaurantId/image", owner, WEBP, "image/webp", "front.webp")
        assertEquals(HttpStatusCode.OK, restaurant.status, restaurant.bodyAsText())
        assertTrue(jsonString(restaurant.bodyAsText(), "imageUrl").endsWith(".webp"))

        val userToken = jsonString(loginWithOtp(randomPhone()), "accessToken")
        val avatar = upload("/api/v1/users/me/avatar", userToken, PNG, "image/png", "me.png")
        assertEquals(HttpStatusCode.OK, avatar.status, avatar.bodyAsText())
        assertTrue(jsonString(avatar.bodyAsText(), "avatarUrl").contains("/media/avatars/"), avatar.bodyAsText())
    }

    @Test
    fun rejectsNonImageAndOversize() = foodikeTest(storageOverrides) {
        val owner = testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER)
        val (_, itemId) = seedRestaurant(owner)

        // Claims to be a PNG but isn't one.
        val fake = upload("/api/v1/items/$itemId/image", owner, "<?php echo 1; ?>".toByteArray(), "image/png", "x.png")
        assertEquals(HttpStatusCode.BadRequest, fake.status, fake.bodyAsText())

        val huge = upload("/api/v1/items/$itemId/image", owner, PNG + ByteArray(70_000), "image/png", "big.png")
        assertEquals(HttpStatusCode.PayloadTooLarge, huge.status, huge.bodyAsText())

        val noFile = client.submitFormWithBinaryData(
            "/api/v1/items/$itemId/image",
            formData { append("caption", "hi") }
        ) {
            header(HttpHeaders.Authorization, "Bearer $owner")
        }
        assertEquals(HttpStatusCode.BadRequest, noFile.status, noFile.bodyAsText())

        assertTrue(uploadDir.walkTopDown().none { it.isFile }, "nothing should be written for rejected uploads")
    }

    @Test
    fun foreignOwnerCannotUpload() = foodikeTest(storageOverrides) {
        val owner = testToken(uniqueId("owner"), UserRole.RESTAURANT_OWNER)
        val stranger = testToken(uniqueId("stranger"), UserRole.RESTAURANT_OWNER)
        val (restaurantId, itemId) = seedRestaurant(owner)

        assertEquals(
            HttpStatusCode.Forbidden,
            upload("/api/v1/items/$itemId/image", stranger, PNG, "image/png", "a.png").status
        )
        assertEquals(
            HttpStatusCode.Forbidden,
            upload("/api/v1/restaurants/$restaurantId/image", stranger, PNG, "image/png", "a.png").status
        )
        assertTrue(uploadDir.walkTopDown().none { it.isFile })
    }

    private suspend fun ApplicationTestBuilder.upload(
        path: String,
        token: String,
        bytes: ByteArray,
        contentType: String,
        filename: String,
    ): HttpResponse = client.submitFormWithBinaryData(
        path,
        formData {
            append(
                "file",
                bytes,
                Headers.build {
                    append(HttpHeaders.ContentType, contentType)
                    append(HttpHeaders.ContentDisposition, "filename=\"$filename\"")
                },
            )
        },
    ) { header(HttpHeaders.Authorization, "Bearer $token") }

    private companion object {
        val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        val WEBP = "RIFF".toByteArray() + byteArrayOf(0, 0, 0, 0) + "WEBPVP8 ".toByteArray()
    }
}
