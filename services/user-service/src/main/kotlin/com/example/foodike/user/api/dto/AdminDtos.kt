package com.example.foodike.user.api.dto

import com.example.foodike.auth.UserRole
import com.example.foodike.user.domain.model.User
import kotlinx.serialization.Serializable

@Serializable
data class ChangeRoleRequest(
    val role: UserRole,
)

@Serializable
data class AdminUserResponse(
    val id: String,
    val phone: String? = null,
    val email: String? = null,
    val name: String? = null,
    val role: UserRole,
) {
    companion object {
        fun from(user: User) = AdminUserResponse(
            id = user.id,
            phone = user.phone,
            email = user.email,
            name = user.name,
            role = user.role,
        )
    }
}
