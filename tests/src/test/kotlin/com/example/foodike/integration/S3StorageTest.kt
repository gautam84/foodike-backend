package com.example.foodike.integration

import com.example.foodike.storage.StorageConfig
import com.example.foodike.storage.createObjectStorage
import io.minio.BucketExistsArgs
import io.minio.GetObjectArgs
import io.minio.MakeBucketArgs
import io.minio.MinioClient
import io.minio.StatObjectArgs
import io.minio.errors.ErrorResponseException
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Exercises the S3-compatible adapter against a real S3-compatible server (S3Mock) (skipped without Docker). */
class S3StorageTest {

    @Test
    fun putsReadsAndDeletesObjects(): Unit = runBlocking {
        assumeTrue(
            "Docker unavailable; skipping S3 storage test",
            runCatching { DockerClientFactory.instance().isDockerAvailable }.getOrDefault(false),
        )
        // Adobe S3Mock: a maintained S3-compatible test server (MinIO no longer publishes public images).
        // It accepts any credentials, so the keys below only need to be non-empty.
        GenericContainer("adobe/s3mock:5.2")
            .withExposedPorts(9090)
            .waitingFor(Wait.forHttp("/").forPort(9090).forStatusCode(200))
            .use { s3 ->
                s3.start()
                val endpoint = "http://${s3.host}:${s3.getMappedPort(9090)}"
                val admin = MinioClient.builder().endpoint(endpoint).credentials("foodike", "foodike-secret").build()
                if (!admin.bucketExists(BucketExistsArgs.builder().bucket("media").build())) {
                    admin.makeBucket(MakeBucketArgs.builder().bucket("media").build())
                }

                val storage = createObjectStorage(
                    StorageConfig(
                        provider = "s3",
                        localDir = "",
                        publicBaseUrl = "https://cdn.example.com/media",
                        maxUploadBytes = 1024,
                        s3Endpoint = endpoint,
                        s3Region = "us-east-1",
                        s3Bucket = "media",
                        s3AccessKey = "foodike",
                        s3SecretKey = "foodike-secret",
                    ),
                )
                val bytes = byteArrayOf(1, 2, 3, 4)
                val url = storage.put("menu-items/i-1/photo.png", bytes, "image/png")
                assertEquals("https://cdn.example.com/media/menu-items/i-1/photo.png", url)
                assertEquals("menu-items/i-1/photo.png", storage.keyForUrl(url))

                val stat = admin.statObject(
                    StatObjectArgs.builder().bucket("media").`object`("menu-items/i-1/photo.png").build()
                )
                assertEquals("image/png", stat.contentType())
                val stored = admin.getObject(
                    GetObjectArgs.builder().bucket("media").`object`("menu-items/i-1/photo.png").build()
                ).use {
                    it.readAllBytes()
                }
                assertContentEquals(bytes, stored)

                storage.delete("menu-items/i-1/photo.png")
                assertFailsWith<ErrorResponseException> {
                    admin.statObject(
                        StatObjectArgs.builder().bucket("media").`object`("menu-items/i-1/photo.png").build()
                    )
                }
            }
    }
}
