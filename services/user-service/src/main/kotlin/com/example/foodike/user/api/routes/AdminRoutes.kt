package com.example.foodike.user.api.routes

import com.example.foodike.auth.UserPrincipal
import com.example.foodike.auth.UserRole
import com.example.foodike.common.exception.UnauthorizedException
import com.example.foodike.common.exception.ValidationException
import com.example.foodike.common.model.PageRequest
import com.example.foodike.common.model.PaginatedResponse
import com.example.foodike.user.api.dto.AdminUserResponse
import com.example.foodike.user.api.dto.ChangeRoleRequest
import com.example.foodike.user.domain.service.AdminService
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.route
import kotlin.math.ceil
import org.koin.ktor.ext.inject

fun Route.registerAdminRoutes() {
    val adminService by inject<AdminService>()

    authenticate("auth-jwt") {
        route("/admin/users") {
            get {
                val principal = call.principal<UserPrincipal>() ?: throw UnauthorizedException()
                val params = call.request.queryParameters
                val role = params["role"]?.let { raw ->
                    UserRole.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
                        ?: throw ValidationException("Unknown role", mapOf("role" to "Supported: ${UserRole.entries.joinToString()}"))
                }
                val page = (params["page"]?.toIntOrNull() ?: 1).coerceAtLeast(1)
                val size = (params["size"]?.toIntOrNull() ?: 20).coerceIn(1, 100)
                val (users, total) = adminService.listUsers(principal.role, role, PageRequest(page = page, size = size))
                call.respond(
                    PaginatedResponse(
                        data = users.map(AdminUserResponse::from),
                        page = page,
                        size = size,
                        totalPages = if (total == 0L) 0 else ceil(total.toDouble() / size).toInt(),
                    ),
                )
            }

            patch("/{id}/role") {
                val principal = call.principal<UserPrincipal>() ?: throw UnauthorizedException()
                val userId = call.parameters["id"] ?: throw ValidationException("User id required")
                val request = call.receive<ChangeRoleRequest>()
                val updated = adminService.changeRole(principal.userId, principal.role, userId, request.role)
                call.respond(AdminUserResponse.from(updated))
            }
        }
    }
}
