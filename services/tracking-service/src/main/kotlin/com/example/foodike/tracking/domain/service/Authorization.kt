package com.example.foodike.tracking.domain.service

import com.example.foodike.auth.UserRole
import com.example.foodike.common.exception.ForbiddenException
import com.example.foodike.tracking.domain.model.TrackingSession
import com.example.foodike.tracking.domain.port.OrderSnapshot

/** Identity of the caller performing a tracking action, derived from the JWT principal. */
data class Actor(
    val userId: String,
    val role: UserRole,
)

private fun Actor.ownsRestaurantOf(order: OrderSnapshot?): Boolean =
    role == UserRole.RESTAURANT_OWNER && order?.restaurantOwnerId == userId

private fun Actor.isAssignedCourier(session: TrackingSession): Boolean =
    role == UserRole.DELIVERY && session.courierId == userId

/** Couriers browsing open deliveries, or admins. */
internal fun Actor.requireCourierRole() {
    if (role != UserRole.DELIVERY && role != UserRole.ADMIN) {
        throw ForbiddenException("Requires delivery or admin role")
    }
}

/**
 * Who may view a delivery: its customer, the restaurant's owner, couriers (the assigned one, or any
 * courier while it is still unassigned so they can decide to claim it) and admins.
 */
internal fun Actor.requireCanView(order: OrderSnapshot, session: TrackingSession?) {
    val allowed = when (role) {
        UserRole.ADMIN -> true
        UserRole.CUSTOMER -> order.userId == userId
        UserRole.RESTAURANT_OWNER -> ownsRestaurantOf(order) || order.userId == userId
        UserRole.DELIVERY -> session == null || session.courierId == null || session.courierId == userId
    }
    if (!allowed) throw ForbiddenException("You do not have access to this delivery")
}

/** Admins and the restaurant's owner may assign anyone; a courier may only claim it for themselves. */
internal fun Actor.requireCanAssign(order: OrderSnapshot?, courierId: String) {
    val allowed = when (role) {
        UserRole.ADMIN -> true
        UserRole.RESTAURANT_OWNER -> ownsRestaurantOf(order)
        UserRole.DELIVERY -> courierId == userId
        UserRole.CUSTOMER -> false
    }
    if (!allowed) {
        throw ForbiddenException(
            if (role == UserRole.DELIVERY) "Couriers can only assign deliveries to themselves" else "You cannot assign this delivery",
        )
    }
}

/** Only the assigned courier (or an admin) reports live location. */
internal fun Actor.requireCanReportLocation(session: TrackingSession) {
    if (role == UserRole.ADMIN || isAssignedCourier(session)) return
    throw ForbiddenException("Only the assigned courier can report location")
}

/** The assigned courier, the restaurant's owner, or an admin may advance the delivery. */
internal fun Actor.requireCanAdvance(order: OrderSnapshot?, session: TrackingSession) {
    if (role == UserRole.ADMIN || isAssignedCourier(session) || ownsRestaurantOf(order)) return
    throw ForbiddenException("You cannot update this delivery")
}
