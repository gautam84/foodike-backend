package com.example.foodike.storage

import com.example.foodike.common.exception.PayloadTooLargeException
import com.example.foodike.common.exception.ValidationException
import io.ktor.http.content.PartData
import io.ktor.http.content.forEachPart
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveMultipart
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import org.slf4j.LoggerFactory
import java.util.UUID

enum class ImageType(val extension: String, val contentType: String) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp"),
    ;

    companion object {
        /** Identifies the image from its leading magic bytes; the client's Content-Type is not trusted. */
        fun detect(bytes: ByteArray): ImageType? = when {
            bytes.startsWith(0xFF, 0xD8, 0xFF) -> JPEG
            bytes.startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> PNG
            bytes.size >= 12 && bytes.startsWith(0x52, 0x49, 0x46, 0x46) &&
                bytes.copyOfRange(8, 12).contentEquals("WEBP".toByteArray()) -> WEBP
            else -> null
        }

        private fun ByteArray.startsWith(vararg prefix: Int): Boolean =
            size >= prefix.size && prefix.indices.all { this[it] == prefix[it].toByte() }
    }
}

/** Validates uploaded images and swaps them into storage, cleaning up what they replace. */
class ImageUploader(
    private val storage: ObjectStorage,
    val maxBytes: Long,
) {
    private val logger = LoggerFactory.getLogger(ImageUploader::class.java)

    /**
     * Stores [bytes] as a new object under [prefix] and deletes [previousUrl] if this storage owns it.
     * Returns the new public URL. Each upload gets a fresh key, so caches never serve a stale image.
     */
    suspend fun replace(prefix: String, bytes: ByteArray, previousUrl: String?): String {
        val type = validate(bytes)
        val url = storage.put("$prefix/${UUID.randomUUID()}.${type.extension}", bytes, type.contentType)
        previousUrl?.let(storage::keyForUrl)?.let { key ->
            runCatching { storage.delete(key) }.onFailure { logger.warn("Could not delete replaced image {}", key, it) }
        }
        return url
    }

    fun validate(bytes: ByteArray): ImageType {
        if (bytes.size > maxBytes) throw PayloadTooLargeException("Image exceeds ${maxBytes / 1024} KiB")
        if (bytes.isEmpty()) throw ValidationException("Empty file", mapOf("file" to "Upload an image"))
        return ImageType.detect(bytes)
            ?: throw ValidationException("Unsupported image", mapOf("file" to "Use a JPEG, PNG or WebP image"))
    }
}

/**
 * Reads the multipart field named `file`, refusing to buffer more than [maxBytes] + 1 bytes so an
 * oversized upload is rejected without being held in memory.
 */
suspend fun ApplicationCall.receiveImageBytes(maxBytes: Long): ByteArray {
    var bytes: ByteArray? = null
    val multipart = try {
        // Our own capped read below bounds memory; this limit only guards the other form fields.
        receiveMultipart(formFieldLimit = maxBytes * 4 + 1_048_576)
    } catch (exception: Exception) {
        throw ValidationException(
            "Expected multipart/form-data",
            mapOf("file" to "Send the image as a 'file' form field")
        )
    }
    try {
        multipart.forEachPart { part ->
            try {
                if (part is PartData.FileItem && part.name == "file" && bytes == null) {
                    bytes = part.provider().readRemaining(maxBytes + 1).readByteArray()
                }
            } finally {
                part.dispose()
            }
        }
    } catch (exception: com.example.foodike.common.exception.DomainException) {
        throw exception
    } catch (exception: Exception) {
        if (exception.message?.contains("limit", ignoreCase = true) == true) {
            throw PayloadTooLargeException("Image exceeds ${maxBytes / 1024} KiB")
        }
        throw ValidationException("Malformed multipart body", mapOf("file" to "Send the image as a 'file' form field"))
    }
    val received = bytes ?: throw ValidationException("Missing file", mapOf("file" to "Send the image as a 'file' form field"))
    if (received.size > maxBytes) throw PayloadTooLargeException("Image exceeds ${maxBytes / 1024} KiB")
    return received
}
