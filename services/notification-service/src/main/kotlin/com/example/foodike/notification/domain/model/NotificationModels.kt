package com.example.foodike.notification.domain.model

import java.time.Instant
import kotlinx.serialization.Serializable

@Serializable
enum class NotificationChannel {
    PUSH,
    SMS,
    EMAIL,
}

@Serializable
enum class NotificationType {
    WELCOME,
    ORDER_PLACED,
    PAYMENT_VERIFIED,
    ORDER_STATUS,
    DELIVERY_STATUS,
    NEW_ORDER,
    GENERIC,
}

@Serializable
enum class NotificationStatus {
    PENDING,
    SENT,
    FAILED,
}

data class Notification(
    val id: String,
    val userId: String,
    val type: NotificationType,
    val channel: NotificationChannel,
    val title: String,
    val body: String,
    val recipient: String? = null,
    val status: NotificationStatus = NotificationStatus.PENDING,
    val read: Boolean = false,
    val createdAt: Instant,
    val sentAt: Instant? = null,
    /** Key/value payload for the client (e.g. orderId) delivered with a push; not persisted. */
    val data: Map<String, String> = emptyMap(),
)

@Serializable
enum class DevicePlatform {
    ANDROID,
    IOS,
    WEB,
}

/** A push registration token for one of a user's devices. */
data class DeviceToken(
    val id: String,
    val userId: String,
    val token: String,
    val platform: DevicePlatform,
    val createdAt: Instant,
    val lastSeenAt: Instant,
)
