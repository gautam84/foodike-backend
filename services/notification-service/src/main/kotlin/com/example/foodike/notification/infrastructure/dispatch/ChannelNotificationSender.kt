package com.example.foodike.notification.infrastructure.dispatch

import com.example.foodike.notification.domain.model.Notification
import com.example.foodike.notification.domain.model.NotificationChannel
import com.example.foodike.notification.domain.port.DeviceTokenRepository
import com.example.foodike.notification.domain.port.NotificationSender
import com.example.foodike.notification.domain.port.PushGateway
import com.example.foodike.notification.domain.port.PushMessage
import com.example.foodike.notification.domain.port.PushResult
import org.slf4j.LoggerFactory

/**
 * Routes a notification to its channel. PUSH fans out to every device the user registered and
 * prunes tokens the provider reports as dead. Every notification is also kept in the user's
 * in-app inbox, so a user with no devices still counts as delivered; PUSH fails only when every
 * device send fails. SMS and EMAIL have no provider yet and are logged.
 */
class ChannelNotificationSender(
    private val deviceTokens: DeviceTokenRepository,
    private val push: PushGateway,
) : NotificationSender {
    private val logger = LoggerFactory.getLogger(ChannelNotificationSender::class.java)

    override suspend fun send(notification: Notification): Boolean =
        when (notification.channel) {
            NotificationChannel.PUSH -> sendPush(notification)
            NotificationChannel.SMS, NotificationChannel.EMAIL -> {
                logger.info(
                    "{} notification for user={} recipient={}: {}",
                    notification.channel,
                    notification.userId,
                    notification.recipient ?: "-",
                    notification.title,
                )
                true
            }
        }

    private suspend fun sendPush(notification: Notification): Boolean {
        val devices = deviceTokens.findByUser(notification.userId)
        if (devices.isEmpty()) return true

        val message = PushMessage(
            title = notification.title,
            body = notification.body,
            data = notification.data + mapOf("notificationId" to notification.id, "type" to notification.type.name),
        )
        val results = devices.map { device ->
            val result = try {
                push.send(device.token, message)
            } catch (exception: Exception) {
                logger.warn("Push to device {} failed", device.id, exception)
                PushResult.FAILED
            }
            if (result == PushResult.UNREGISTERED) deviceTokens.removeToken(device.token)
            result
        }
        // Dead tokens are cleaned up rather than counted as a failed delivery.
        return results.any { it == PushResult.DELIVERED } || results.all { it == PushResult.UNREGISTERED }
    }
}
