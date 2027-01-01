package com.example.foodike.user.domain.service

import com.example.foodike.auth.UserRole
import com.example.foodike.common.exception.ConflictException
import com.example.foodike.common.exception.ForbiddenException
import com.example.foodike.common.exception.NotFoundException
import com.example.foodike.common.model.PageRequest
import com.example.foodike.user.domain.model.User
import com.example.foodike.user.domain.port.UserRepository

/** Back-office user management. Every operation requires the caller to be an ADMIN. */
class AdminService(
    private val userRepository: UserRepository,
) {
    suspend fun listUsers(actorRole: UserRole, role: UserRole?, page: PageRequest): Pair<List<User>, Long> {
        requireAdmin(actorRole)
        val normalized = page.copy(page = page.page.coerceAtLeast(1), size = page.size.coerceIn(1, 100))
        return userRepository.list(role, normalized)
    }

    /**
     * Changes [userId]'s role. The new role is carried by the next access token the user obtains
     * (login or refresh). Admins cannot demote themselves, so the system is never left without one.
     */
    suspend fun changeRole(actorId: String, actorRole: UserRole, userId: String, role: UserRole): User {
        requireAdmin(actorRole)
        if (actorId == userId && role != UserRole.ADMIN) {
            throw ConflictException("Admins cannot remove their own admin role")
        }
        val user = userRepository.findById(userId) ?: throw NotFoundException("User not found")
        if (user.role == role) return user
        return userRepository.save(user.copy(role = role))
    }

    private fun requireAdmin(role: UserRole) {
        if (role != UserRole.ADMIN) throw ForbiddenException("Requires admin role")
    }
}
