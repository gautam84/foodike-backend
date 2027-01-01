package com.example.foodike.order.domain.service

import com.example.foodike.auth.UserRole
import com.example.foodike.common.exception.ForbiddenException
import com.example.foodike.order.domain.model.Order
import com.example.foodike.order.domain.model.OrderStatus

/** Identity of the caller performing an order action, derived from the JWT principal. */
data class Actor(
    val userId: String,
    val role: UserRole,
)

/**
 * Who may view an order: its customer, the owner of its restaurant, any courier (they need the
 * order to deliver it) and admins.
 */
internal fun Actor.requireCanView(order: Order, restaurantOwnerId: String?) {
    val allowed = when (role) {
        UserRole.ADMIN, UserRole.DELIVERY -> true
        UserRole.RESTAURANT_OWNER -> restaurantOwnerId == userId || order.userId == userId
        UserRole.CUSTOMER -> order.userId == userId
    }
    if (!allowed) throw ForbiddenException("You do not have access to this order")
}

/**
 * Who may move an order to [target]: admins always; the restaurant's owner for any fulfilment step
 * (many small restaurants deliver themselves); couriers only for the final hand-over.
 */
internal fun Actor.requireCanTransition(restaurantOwnerId: String?, target: OrderStatus) {
    val allowed = when (role) {
        UserRole.ADMIN -> true
        UserRole.RESTAURANT_OWNER -> restaurantOwnerId == userId
        UserRole.DELIVERY -> target == OrderStatus.DELIVERED
        UserRole.CUSTOMER -> false
    }
    if (!allowed) {
        throw ForbiddenException(
            when (role) {
                UserRole.CUSTOMER -> "Requires restaurant owner, admin, or delivery role"
                UserRole.DELIVERY -> "Couriers can only mark an order as delivered"
                else -> "You do not manage this order's restaurant"
            },
        )
    }
}

/** Only the restaurant's owner or an admin can read its order queue. */
internal fun Actor.requireCanManageRestaurant(restaurantOwnerId: String) {
    if (role == UserRole.ADMIN) return
    if (role != UserRole.RESTAURANT_OWNER || restaurantOwnerId != userId) {
        throw ForbiddenException("You do not manage this restaurant")
    }
}
