package com.example.foodike.plugins

import com.example.foodike.auth.JwtConfig
import com.example.foodike.auth.JwtService
import com.example.foodike.auth.installJwtAuthentication
import com.example.foodike.di.serviceModules
import com.example.foodike.notification.infrastructure.dispatch.PushConfig
import com.example.foodike.payment.infrastructure.gateway.RazorpayConfig
import com.example.foodike.persistence.DatabaseConfig
import com.example.foodike.persistence.DatabaseFactory
import com.example.foodike.persistence.runMigrations
import com.example.foodike.storage.ImageUploader
import com.example.foodike.storage.ObjectStorage
import com.example.foodike.storage.StorageConfig
import com.example.foodike.storage.createObjectStorage
import com.example.foodike.user.domain.service.AuthProperties
import com.example.foodike.user.infrastructure.auth.GoogleSsoConfig
import com.example.foodike.user.infrastructure.auth.OtpProviderConfig
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.lettuce.core.RedisClient
import io.lettuce.core.api.StatefulRedisConnection
import org.jetbrains.exposed.sql.Database
import org.koin.dsl.module
import org.koin.ktor.plugin.Koin
import org.koin.logger.slf4jLogger
import org.slf4j.LoggerFactory
import java.time.Duration

fun Application.configureInfrastructure() {
    val logger = LoggerFactory.getLogger("InfraConfig")

    val database = initializeDatabase()
    val redisResources = initializeRedis(logger)

    installDependencyInjection(database, redisResources)
    registerShutdownHooks(redisResources)
}

fun Application.configureAuthentication() {
    val koin = org.koin.core.context.GlobalContext.get()
    installJwtAuthentication(koin.get(), koin.get())
}

private fun Application.initializeDatabase(): Database {
    val databaseConfig = DatabaseConfig(
        jdbcUrl = configValue("database.jdbcUrl"),
        driverClassName = configValue("database.driverClassName"),
        username = configValue("database.username"),
        password = configValue("database.password"),
        maximumPoolSize = configValue("database.maximumPoolSize").toInt(),
    )
    val dataSource = DatabaseFactory.createDataSource(databaseConfig)
    val applied = runMigrations(dataSource)
    LoggerFactory.getLogger("InfraConfig").info("Database ready ({} migrations applied)", applied)
    return Database.connect(dataSource)
}

private fun Application.initializeRedis(logger: org.slf4j.Logger): RedisResources? {
    val redisUrl = configValue("redis.url")
    return try {
        val client = RedisClient.create(redisUrl)
        val connection: StatefulRedisConnection<String, String> = client.connect()
        RedisResources(client = client, connection = connection)
    } catch (exception: Exception) {
        logger.warn("Redis unavailable at {}. Falling back to in-memory OTP stores.", redisUrl)
        null
    }
}

private fun Application.installDependencyInjection(database: Database, redisResources: RedisResources?) {
    val jwtConfig = JwtConfig(
        secret = configValue("jwt.secret"),
        issuer = configValue("jwt.issuer"),
        audience = configValue("jwt.audience"),
        accessExpiryMillis = configValue("jwt.accessExpiryMillis").toLong(),
        refreshExpiryMillis = configValue("jwt.refreshExpiryMillis").toLong(),
    )
    val jwtService = JwtService(jwtConfig)
    val authProperties = AuthProperties(
        otpLength = configValue("auth.otp.length").toInt(),
        otpTtl = Duration.ofSeconds(configValue("auth.otp.ttlSeconds").toLong()),
        maxOtpSendsPerWindow = configValue("auth.otp.sendLimit").toInt(),
        otpSendWindow = Duration.ofSeconds(configValue("auth.otp.sendWindowSeconds").toLong()),
        maxOtpVerifyFailures = configValue("auth.otp.verifyFailureLimit").toInt(),
        otpVerifyWindow = Duration.ofSeconds(configValue("auth.otp.verifyWindowSeconds").toLong()),
        otpBlockDuration = Duration.ofSeconds(configValue("auth.otp.blockDurationSeconds").toLong()),
        adminPhones = configValue(
            "auth.adminPhones"
        ).split(',').map { it.trim().replace(" ", "") }.filter { it.isNotEmpty() }.toSet(),
    )
    val otpProviderConfig = OtpProviderConfig(
        provider = configValue("auth.otp.provider"),
        twilioAccountSid = configValue("auth.otp.twilio.accountSid").ifBlank { null },
        twilioAuthToken = configValue("auth.otp.twilio.authToken").ifBlank { null },
        twilioFromNumber = configValue("auth.otp.twilio.fromNumber").ifBlank { null },
    )
    val googleSsoConfig = GoogleSsoConfig(
        mode = configValue("auth.sso.google.mode"),
        clientId = configValue("auth.sso.google.clientId"),
    )
    val razorpayConfig = RazorpayConfig(
        mode = configValue("payments.razorpay.mode"),
        keyId = configValue("payments.razorpay.keyId"),
        keySecret = configValue("payments.razorpay.keySecret"),
    )
    val pushConfig = PushConfig(
        provider = configValue("notifications.push.provider"),
        fcmCredentialsFile = configValue("notifications.push.fcm.credentialsFile"),
        fcmProjectId = configValue("notifications.push.fcm.projectId"),
    )

    val storageConfig = storageConfig()

    install(Koin) {
        slf4jLogger()
        modules(
            serviceModules +
                module {
                    single { database }
                    single { jwtConfig }
                    single { jwtService }
                    single { authProperties }
                    single { otpProviderConfig }
                    single { googleSsoConfig }
                    single { razorpayConfig }
                    single { pushConfig }
                    single { storageConfig }
                    single<ObjectStorage> { createObjectStorage(storageConfig) }
                    single { ImageUploader(storage = get(), maxBytes = storageConfig.maxUploadBytes) }
                } + listOfNotNull(
                    redisResources?.let { resources ->
                        module {
                            single { resources.client }
                            single<StatefulRedisConnection<String, String>> { resources.connection }
                        }
                    },
                ),
        )
    }
}

private fun Application.registerShutdownHooks(redisResources: RedisResources?) {
    monitor.subscribe(io.ktor.server.application.ApplicationStopped) {
        redisResources?.connection?.close()
        redisResources?.client?.shutdown()
    }
}

internal fun Application.storageConfig(): StorageConfig = StorageConfig(
    provider = configValue("storage.provider"),
    localDir = configValue("storage.local.dir"),
    publicBaseUrl = configValue("storage.publicBaseUrl"),
    maxUploadBytes = configValue("storage.maxUploadBytes").toLong(),
    s3Endpoint = configValue("storage.s3.endpoint"),
    s3Region = configValue("storage.s3.region"),
    s3Bucket = configValue("storage.s3.bucket"),
    s3AccessKey = configValue("storage.s3.accessKey"),
    s3SecretKey = configValue("storage.s3.secretKey"),
)

private fun Application.configValue(path: String): String =
    environment.config.property(path).getString()

private data class RedisResources(
    val client: RedisClient,
    val connection: StatefulRedisConnection<String, String>,
)
