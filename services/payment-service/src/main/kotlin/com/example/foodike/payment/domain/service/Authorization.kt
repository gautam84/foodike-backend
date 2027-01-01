package com.example.foodike.payment.domain.service

import com.example.foodike.auth.UserRole
import com.example.foodike.common.exception.ForbiddenException
import com.example.foodike.payment.domain.model.Payment

/** Identity of the caller performing a payment action, derived from the JWT principal. */
data class Actor(
    val userId: String,
    val role: UserRole,
)

/** Roles permitted to administer payments (e.g. issue refunds). */
/**
 * Payments are between the customer and the platform: restaurant owners see order totals, never
 * payment records, and only admins can issue refunds.
 */
private val STAFF_ROLES = setOf(UserRole.ADMIN)

/** Caller must be an admin to administer a payment. */
internal fun Actor.requireStaffRole() {
    if (role !in STAFF_ROLES) {
        throw ForbiddenException("Requires admin role")
    }
}

/** Caller must own [payment], or be an admin, to read it. */
internal fun Actor.requireCanView(payment: Payment) {
    if (role in STAFF_ROLES) return
    if (payment.userId != userId) {
        throw ForbiddenException("You do not have access to this payment")
    }
}
