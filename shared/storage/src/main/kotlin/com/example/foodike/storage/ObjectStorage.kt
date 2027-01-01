package com.example.foodike.storage

import io.minio.MinioClient
import io.minio.PutObjectArgs
import io.minio.RemoveObjectArgs
import java.io.ByteArrayInputStream
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Stores public media (restaurant, menu and avatar images) under slash-separated keys. */
interface ObjectStorage {
    /** Stores [bytes] at [key] and returns the public URL clients should load it from. */
    suspend fun put(key: String, bytes: ByteArray, contentType: String): String

    suspend fun delete(key: String)

    /** The key behind [url] if this storage issued it, otherwise null (e.g. an external URL). */
    fun keyForUrl(url: String): String?
}

/** Configuration read from `storage.*`. */
data class StorageConfig(
    /** `local` (files on this server, served at /media) or `s3` (any S3-compatible bucket). */
    val provider: String,
    val localDir: String,
    /** Base URL objects are publicly reachable at, without a trailing slash. */
    val publicBaseUrl: String,
    val maxUploadBytes: Long,
    val s3Endpoint: String = "",
    val s3Region: String = "",
    val s3Bucket: String = "",
    val s3AccessKey: String = "",
    val s3SecretKey: String = "",
)

fun createObjectStorage(config: StorageConfig): ObjectStorage =
    when (config.provider.lowercase()) {
        "local" -> LocalDiskStorage(Path.of(config.localDir), config.publicBaseUrl)
        "s3" -> {
            require(config.s3Endpoint.isNotBlank() && config.s3Bucket.isNotBlank()) {
                "STORAGE_PROVIDER=s3 requires S3_ENDPOINT and S3_BUCKET"
            }
            require(config.s3AccessKey.isNotBlank() && config.s3SecretKey.isNotBlank()) {
                "STORAGE_PROVIDER=s3 requires S3_ACCESS_KEY and S3_SECRET_KEY"
            }
            val client = MinioClient.builder()
                .endpoint(config.s3Endpoint)
                .credentials(config.s3AccessKey, config.s3SecretKey)
                .apply { if (config.s3Region.isNotBlank()) region(config.s3Region) }
                .build()
            S3CompatibleStorage(client, config.s3Bucket, config.publicBaseUrl)
        }

        else -> throw IllegalArgumentException("Unknown STORAGE_PROVIDER '${config.provider}'; use 'local' or 's3'")
    }

private fun requireSafeKey(key: String) {
    require(key.isNotBlank() && !key.startsWith("/") && key.split('/').none { it == ".." || it.isEmpty() }) {
        "Unsafe storage key: $key"
    }
}

/** Keeps files on local disk; the app serves [root] at the path of [publicBaseUrl]. */
class LocalDiskStorage(
    private val root: Path,
    publicBaseUrl: String,
) : ObjectStorage {
    private val baseUrl = publicBaseUrl.trimEnd('/')

    override suspend fun put(key: String, bytes: ByteArray, contentType: String): String {
        requireSafeKey(key)
        withContext(Dispatchers.IO) {
            val target = root.resolve(key)
            Files.createDirectories(target.parent)
            // Write then move, so a reader never sees a half-written file.
            val temp = Files.createTempFile(target.parent, ".upload", ".tmp")
            Files.write(temp, bytes)
            // Temp files are created 0600; media must be readable by the web server (Caddy) too.
            if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-r--r--"))
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
        return "$baseUrl/$key"
    }

    override suspend fun delete(key: String) {
        requireSafeKey(key)
        withContext(Dispatchers.IO) { Files.deleteIfExists(root.resolve(key)) }
    }

    override fun keyForUrl(url: String): String? =
        url.takeIf { it.startsWith("$baseUrl/") }?.removePrefix("$baseUrl/")
}

/** AWS S3, Oracle Object Storage, Cloudflare R2, MinIO: anything speaking the S3 API. */
class S3CompatibleStorage(
    private val client: MinioClient,
    private val bucket: String,
    publicBaseUrl: String,
) : ObjectStorage {
    private val baseUrl = publicBaseUrl.trimEnd('/')

    override suspend fun put(key: String, bytes: ByteArray, contentType: String): String {
        requireSafeKey(key)
        withContext(Dispatchers.IO) {
            client.putObject(
                PutObjectArgs.builder()
                    .bucket(bucket)
                    .`object`(key)
                    .stream(ByteArrayInputStream(bytes), bytes.size.toLong(), -1)
                    .contentType(contentType)
                    .headers(mapOf("Cache-Control" to "public, max-age=31536000, immutable"))
                    .build(),
            )
        }
        return "$baseUrl/$key"
    }

    override suspend fun delete(key: String) {
        requireSafeKey(key)
        withContext(Dispatchers.IO) {
            client.removeObject(RemoveObjectArgs.builder().bucket(bucket).`object`(key).build())
        }
    }

    override fun keyForUrl(url: String): String? =
        url.takeIf { it.startsWith("$baseUrl/") }?.removePrefix("$baseUrl/")
}
