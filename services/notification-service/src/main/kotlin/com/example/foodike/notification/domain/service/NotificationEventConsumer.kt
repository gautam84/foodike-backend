package com.example.foodike.notification.domain.service

import com.example.foodike.events.EventBus
import com.example.foodike.events.EventEnvelope
import com.example.foodike.notification.domain.model.NotificationChannel
import com.example.foodike.notification.domain.model.NotificationType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory

/**
 * The codebase's first [EventBus] subscriber: it collects domain events and turns the ones that
 * carry an addressable user into persisted, dispatched notifications. Each event is handled in
 * isolation so a single malformed payload can never tear down the collector.
 */
class NotificationEventConsumer(
    private val eventBus: EventBus,
    private val service: NotificationService,
) {
    private val logger = LoggerFactory.getLogger(NotificationEventConsumer::class.java)

    fun start(scope: CoroutineScope) {
        scope.launch {
            eventBus.subscribe().collect { envelope ->
                try {
                    handle(envelope)
                } catch (exception: Exception) {
                    logger.warn("Failed to process event {} ({})", envelope.type, envelope.eventId, exception)
                }
            }
        }
    }

    private suspend fun handle(envelope: EventEnvelope) {
        when (envelope.type) {
            "user.registered" -> {
                val userId = envelope.string("userId") ?: return
                service.notify(
                    userId = userId,
                    type = NotificationType.WELCOME,
                    channel = NotificationChannel.SMS,
                    title = "Welcome to Foodike",
                    body = "Your account is ready. Start exploring restaurants near you.",
                    recipient = envelope.string("phone"),
                )
            }

            "order.placed" -> {
                val userId = envelope.string("userId") ?: return
                val orderId = envelope.string("orderId")
                service.notify(
                    userId = userId,
                    type = NotificationType.ORDER_PLACED,
                    channel = NotificationChannel.PUSH,
                    title = "Order placed",
                    body = "We've received your order${orderId?.let { " #$it" } ?: ""}. You'll be notified as it progresses.",
                )
            }

            "payment.verified" -> {
                val userId = envelope.string("userId") ?: return
                val orderId = envelope.string("orderId")
                service.notify(
                    userId = userId,
                    type = NotificationType.PAYMENT_VERIFIED,
                    channel = NotificationChannel.PUSH,
                    title = "Payment successful",
                    body = "Your payment${orderId?.let { " for order #$it" } ?: ""} was received. Your order is confirmed.",
                )
            }

            "order.status_changed" -> handleOrderStatus(envelope)

            "delivery.status_changed" -> {
                val userId = envelope.string("userId") ?: return
                val orderId = envelope.string("orderId") ?: return
                // PICKED_UP and DELIVERED are already announced through the order's own status.
                val (title, body) = when (envelope.string("status")) {
                    "ASSIGNED" -> "Courier assigned" to "A delivery partner is heading to the restaurant for your order."
                    "ARRIVED" -> "Your courier has arrived" to "Your order is at your door."
                    else -> return
                }
                service.notify(
                    userId = userId,
                    type = NotificationType.DELIVERY_STATUS,
                    channel = NotificationChannel.PUSH,
                    title = title,
                    body = body,
                    data = mapOf("orderId" to orderId),
                )
            }
        }
    }

    private suspend fun handleOrderStatus(envelope: EventEnvelope) {
        val orderId = envelope.string("orderId") ?: return
        val status = envelope.string("status") ?: return
        val data = mapOf("orderId" to orderId, "status" to status)

        // The restaurant learns about an order once it is paid, i.e. ready to cook.
        val ownerId = envelope.string("restaurantOwnerId")
        if (status == "CONFIRMED" && envelope.string("source") == "payment" && ownerId != null) {
            service.notify(
                userId = ownerId,
                type = NotificationType.NEW_ORDER,
                channel = NotificationChannel.PUSH,
                title = "New order",
                body = "Order #${orderId.take(8)} is paid and waiting for you.",
                data = data,
            )
        }

        val userId = envelope.string("userId") ?: return
        val (title, body) = when (status) {
            "CONFIRMED" -> "Order confirmed" to "The restaurant has your order."
            "PREPARING" -> "Your food is being prepared" to "The kitchen has started on your order."
            "OUT_FOR_DELIVERY" -> "Out for delivery" to "Your order is on its way."
            "DELIVERED" -> "Delivered" to "Enjoy your meal! Tap to rate the restaurant."
            "CANCELLED" -> "Order cancelled" to "Your order #${orderId.take(8)} was cancelled."
            else -> return
        }
        service.notify(
            userId = userId,
            type = NotificationType.ORDER_STATUS,
            channel = NotificationChannel.PUSH,
            title = title,
            body = body,
            data = data,
        )
    }

    private fun EventEnvelope.string(key: String): String? =
        payload[key]?.jsonPrimitive?.content
}
