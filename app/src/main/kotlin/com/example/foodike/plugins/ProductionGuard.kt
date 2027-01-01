package com.example.foodike.plugins

import io.ktor.server.application.Application
import io.ktor.server.application.log

/**
 * With APP_ENV=production, refuses to start on settings that would be unsafe or broken in
 * production, and warns about integrations still in their development mode. Every problem is
 * reported at once so a misconfigured deploy can be fixed in one pass.
 */
fun Application.verifyProductionConfig() {
    fun value(path: String) = environment.config.propertyOrNull(path)?.getString().orEmpty()
    if (!value("app.env").equals("production", ignoreCase = true)) return

    val errors = buildList {
        val secret = value("jwt.secret")
        if (secret == "local-dev-secret" || secret.length < 32) {
            add("JWT_SECRET must be set to a random value of at least 32 characters (try: openssl rand -hex 32)")
        }
        if (!value("database.jdbcUrl").startsWith("jdbc:postgresql:")) {
            add(
                "DB_URL must point at PostgreSQL (jdbc:postgresql://...); the in-memory H2 default loses all data on restart"
            )
        }
        if (value("storage.publicBaseUrl").contains("localhost")) {
            add(
                "STORAGE_PUBLIC_BASE_URL must be the public URL clients load images from, e.g. https://foodike.gautamhz.com/media"
            )
        }
    }
    if (errors.isNotEmpty()) {
        throw IllegalStateException("Refusing to start in production:\n - " + errors.joinToString("\n - "))
    }

    val warnings = buildList {
        if (value("auth.otp.provider") == "console") add(
            "OTP_PROVIDER=console: OTPs are only written to the log; set OTP_PROVIDER=twilio"
        )
        if (value("payments.razorpay.mode") != "live") add(
            "PAYMENTS_RAZORPAY_MODE is not 'live': payments are simulated"
        )
        if (value("auth.sso.google.mode") != "live") add(
            "AUTH_SSO_GOOGLE_MODE is not 'live': Google sign-in accepts stub tokens"
        )
        if (value("notifications.push.provider") != "fcm") add(
            "PUSH_PROVIDER is not 'fcm': push notifications are only logged"
        )
    }
    warnings.forEach { log.warn("Production config: {}", it) }
}
