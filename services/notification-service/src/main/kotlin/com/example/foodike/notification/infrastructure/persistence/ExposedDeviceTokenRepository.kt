package com.example.foodike.notification.infrastructure.persistence

import com.example.foodike.notification.domain.model.DevicePlatform
import com.example.foodike.notification.domain.model.DeviceToken
import com.example.foodike.notification.domain.port.DeviceTokenRepository
import com.example.foodike.persistence.dbQuery
import java.time.Instant
import java.util.UUID
import org.jetbrains.exposed.sql.ResultRow
import org.jetbrains.exposed.sql.SqlExpressionBuilder.eq
import org.jetbrains.exposed.sql.and
import org.jetbrains.exposed.sql.deleteWhere
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.selectAll
import org.jetbrains.exposed.sql.update

class ExposedDeviceTokenRepository : DeviceTokenRepository {
    override suspend fun register(userId: String, token: String, platform: DevicePlatform): DeviceToken =
        dbQuery {
            val now = Instant.now()
            val existing = DeviceTokensTable.selectAll().where { DeviceTokensTable.token eq token }.singleOrNull()
            if (existing == null) {
                DeviceTokensTable.insert {
                    it[id] = UUID.randomUUID().toString()
                    it[DeviceTokensTable.userId] = userId
                    it[DeviceTokensTable.token] = token
                    it[DeviceTokensTable.platform] = platform.name
                    it[createdAt] = now
                    it[lastSeenAt] = now
                }
            } else {
                // Same physical device signing into another account: the token follows the latest user.
                DeviceTokensTable.update({ DeviceTokensTable.token eq token }) {
                    it[DeviceTokensTable.userId] = userId
                    it[DeviceTokensTable.platform] = platform.name
                    it[lastSeenAt] = now
                }
            }
            DeviceTokensTable.selectAll().where { DeviceTokensTable.token eq token }.single().toDeviceToken()
        }

    override suspend fun findByUser(userId: String): List<DeviceToken> =
        dbQuery {
            DeviceTokensTable.selectAll().where { DeviceTokensTable.userId eq userId }.map { it.toDeviceToken() }
        }

    override suspend fun remove(userId: String, token: String): Boolean =
        dbQuery {
            DeviceTokensTable.deleteWhere { (DeviceTokensTable.userId eq userId) and (DeviceTokensTable.token eq token) } > 0
        }

    override suspend fun removeToken(token: String) {
        dbQuery { DeviceTokensTable.deleteWhere { DeviceTokensTable.token eq token } }
    }
}

private fun ResultRow.toDeviceToken() = DeviceToken(
    id = this[DeviceTokensTable.id],
    userId = this[DeviceTokensTable.userId],
    token = this[DeviceTokensTable.token],
    platform = DevicePlatform.valueOf(this[DeviceTokensTable.platform]),
    createdAt = this[DeviceTokensTable.createdAt],
    lastSeenAt = this[DeviceTokensTable.lastSeenAt],
)
