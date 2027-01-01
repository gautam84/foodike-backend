package com.example.foodike.order.domain.service

import com.example.foodike.events.EventBus
import com.example.foodike.events.EventEnvelope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory

/**
 * Keeps orders in step with the services that act on them: a verified payment confirms the order,
 * and courier progress moves it out for delivery and then to delivered.
 */
class OrderEventConsumer(
    private val eventBus: EventBus,
    private val orderService: OrderService,
) {
    private val logger = LoggerFactory.getLogger(OrderEventConsumer::class.java)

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
            "payment.verified" -> envelope.string("orderId")?.let { orderService.confirmPaid(it) }
            "delivery.status_changed" -> {
                val orderId = envelope.string("orderId") ?: return
                val status = envelope.string("status") ?: return
                orderService.syncDeliveryStatus(orderId, status)
            }
        }
    }

    private fun EventEnvelope.string(key: String): String? = payload[key]?.jsonPrimitive?.content
}
