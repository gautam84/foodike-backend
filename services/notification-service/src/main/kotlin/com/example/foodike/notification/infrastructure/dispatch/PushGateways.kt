package com.example.foodike.notification.infrastructure.dispatch

import com.example.foodike.notification.domain.port.PushGateway
import com.example.foodike.notification.domain.port.PushMessage
import com.example.foodike.notification.domain.port.PushResult
import com.google.auth.oauth2.GoogleCredentials
import com.google.auth.oauth2.ServiceAccountCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Push configuration read from `notifications.push.*`. */
data class PushConfig(
    /** `log` (default, prints pushes) or `fcm`. */
    val provider: String,
    /** Path to a Firebase service-account JSON file; required for `fcm`. */
    val fcmCredentialsFile: String,
    /** Firebase project id; defaults to the one in the service-account file. */
    val fcmProjectId: String,
)

/** Builds the configured gateway, failing fast at startup when FCM is selected but not set up. */
fun createPushGateway(config: PushConfig): PushGateway =
    when (config.provider.lowercase()) {
        "fcm" -> {
            val file = File(config.fcmCredentialsFile)
            require(config.fcmCredentialsFile.isNotBlank() && file.isFile) {
                "PUSH_PROVIDER=fcm requires FIREBASE_CREDENTIALS_FILE to point at a service-account JSON file"
            }
            val credentials = file.inputStream().use { GoogleCredentials.fromStream(it) }
                .createScoped(listOf(FCM_SCOPE))
            val projectId = config.fcmProjectId.ifBlank { (credentials as? ServiceAccountCredentials)?.projectId.orEmpty() }
            require(projectId.isNotBlank()) { "Set FIREBASE_PROJECT_ID; it is not in the credentials file" }
            FcmPushGateway(
                projectId = projectId,
                accessToken = {
                    withContext(Dispatchers.IO) {
                        credentials.refreshIfExpired()
                        checkNotNull(
                            credentials.accessToken
                        ) { "Firebase credentials returned no access token" }.tokenValue
                    }
                },
            )
        }

        "log" -> LoggingPushGateway()
        else -> throw IllegalArgumentException("Unknown PUSH_PROVIDER '${config.provider}'; use 'log' or 'fcm'")
    }

private const val FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging"

/** Minimal HTTP seam so the FCM gateway can be tested without the network. Returns (status, body). */
fun interface FcmHttp {
    suspend fun post(url: String, bearerToken: String, jsonBody: String): Pair<Int, String>
}

/** FCM HTTP v1 sender: https://firebase.google.com/docs/cloud-messaging/send-message */
class FcmPushGateway(
    private val projectId: String,
    private val accessToken: suspend () -> String,
    private val http: FcmHttp = JavaNetFcmHttp(),
) : PushGateway {
    private val logger = LoggerFactory.getLogger(FcmPushGateway::class.java)

    override suspend fun send(token: String, message: PushMessage): PushResult {
        val body = buildJsonObject {
            putJsonObject("message") {
                put("token", token)
                putJsonObject("notification") {
                    put("title", message.title)
                    put("body", message.body)
                }
                if (message.data.isNotEmpty()) {
                    putJsonObject("data") { message.data.forEach { (key, value) -> put(key, value) } }
                }
                putJsonObject("android") { put("priority", "high") }
            }
        }
        val (status, response) = http.post(
            "https://fcm.googleapis.com/v1/projects/$projectId/messages:send",
            accessToken(),
            body.toString(),
        )
        return when {
            status in 200..299 -> PushResult.DELIVERED
            status == 404 || response.contains("UNREGISTERED") -> PushResult.UNREGISTERED
            status == 400 && response.contains("registration token", ignoreCase = true) -> PushResult.UNREGISTERED
            else -> {
                logger.warn("FCM send failed with HTTP {}: {}", status, response.take(300))
                PushResult.FAILED
            }
        }
    }
}

private class JavaNetFcmHttp : FcmHttp {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()

    override suspend fun post(url: String, bearerToken: String, jsonBody: String): Pair<Int, String> {
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(15))
            .header("Authorization", "Bearer $bearerToken")
            .header("Content-Type", "application/json; charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
            .build()
        val response = client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
        return response.statusCode() to response.body()
    }
}

/** Development gateway: logs the push instead of sending it. */
class LoggingPushGateway : PushGateway {
    private val logger = LoggerFactory.getLogger(LoggingPushGateway::class.java)

    override suspend fun send(token: String, message: PushMessage): PushResult {
        logger.info("PUSH to {}…: {} — {}", token.take(12), message.title, message.body)
        return PushResult.DELIVERED
    }
}
