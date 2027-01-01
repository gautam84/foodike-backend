package com.example.foodike.notification.domain.port

import com.example.foodike.common.model.PageRequest
import com.example.foodike.notification.domain.model.DevicePlatform
import com.example.foodike.notification.domain.model.DeviceToken
import com.example.foodike.notification.domain.model.Notification
import com.example.foodike.notification.domain.model.NotificationStatus
import java.time.Instant

data class NotificationPage(
    val items: List<Notification>,
    val total: Long,
)

interface NotificationRepository {
    suspend fun create(notification: Notification): Notification
    suspend fun findById(id: String): Notification?
    suspend fun findByUser(userId: String, page: PageRequest): NotificationPage
    suspend fun markRead(userId: String, id: String): Notification?
    suspend fun updateStatus(id: String, status: NotificationStatus, sentAt: Instant?): Notification?
    suspend fun countUnread(userId: String): Long
}

interface DeviceTokenRepository {
    /** Registers [token] for [userId]; a token already registered (to anyone) moves to this user. */
    suspend fun register(userId: String, token: String, platform: DevicePlatform): DeviceToken
    suspend fun findByUser(userId: String): List<DeviceToken>

    /** Removes [token] if it belongs to [userId]; returns false when no such registration exists. */
    suspend fun remove(userId: String, token: String): Boolean

    /** Drops a token the push provider reported as no longer valid, whoever owns it. */
    suspend fun removeToken(token: String)
}

data class PushMessage(
    val title: String,
    val body: String,
    val data: Map<String, String> = emptyMap(),
)

enum class PushResult {
    DELIVERED,

    /** The provider says the token is dead (app uninstalled, token rotated); it should be deleted. */
    UNREGISTERED,

    /** A transient or unknown failure; keep the token. */
    FAILED,
}

/** Sends one push message to one device token through a provider such as FCM. */
fun interface PushGateway {
    suspend fun send(token: String, message: PushMessage): PushResult
}

/** Channel-dispatch port. Implementations deliver a notification over its channel. */
interface NotificationSender {
    suspend fun send(notification: Notification): Boolean
}
