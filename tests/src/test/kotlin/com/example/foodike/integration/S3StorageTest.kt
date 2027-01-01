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

/** Exercises the S3-compatible adapter against a real MinIO server (skipped without Docker). */
class S3StorageTest {

    @Test
    fun putsReadsAndDeletesObjects(): Unit = runBlocking {
        assumeTrue(
            "Docker unavailable; skipping S3 storage test",
            runCatching { DockerClientFactory.instance().isDockerAvailable }.getOrDefault(false),
        )
        GenericContainer("minio/minio:latest")
            .withEnv("MINIO_ROOT_USER", "foodike")
            .withEnv("MINIO_ROOT_PASSWORD", "foodike-secret")
            .withCommand("server", "/data")
            .withExposedPorts(9000)
            .waitingFor(Wait.forHttp("/minio/health/live").forPort(9000))
            .use { minio ->
                minio.start()
                val endpoint = "http://${minio.host}:${minio.getMappedPort(9000)}"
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

                val stat = admin.statObject(StatObjectArgs.builder().bucket("media").`object`("menu-items/i-1/photo.png").build())
                assertEquals("image/png", stat.contentType())
                val stored = admin.getObject(GetObjectArgs.builder().bucket("media").`object`("menu-items/i-1/photo.png").build()).use { it.readAllBytes() }
                assertContentEquals(bytes, stored)

                storage.delete("menu-items/i-1/photo.png")
                assertFailsWith<ErrorResponseException> {
                    admin.statObject(StatObjectArgs.builder().bucket("media").`object`("menu-items/i-1/photo.png").build())
                }
            }
    }
}
