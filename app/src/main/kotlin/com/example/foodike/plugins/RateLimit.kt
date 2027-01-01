package com.example.foodike.plugins

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.forwardedheaders.XForwardedHeaders
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.request.path
import kotlin.time.Duration.Companion.minutes

/** Cost of one OTP send: SMS costs money, so a client gets far fewer of these than ordinary calls. */
private const val OTP_SEND_WEIGHT = 20

/**
 * Per-client rate limiting. Behind Caddy the client address comes from X-Forwarded-For, which
 * [XForwardedHeaders] applies to `request.origin`. Health and metrics probes are exempt.
 */
fun Application.configureRateLimit() {
    install(XForwardedHeaders)

    val requestsPerMinute = environment.config.property("rateLimit.requestsPerMinute").getString().toInt()
    install(RateLimit) {
        global {
            rateLimiter(limit = requestsPerMinute, refillPeriod = 1.minutes)
            requestKey { call ->
                val path = call.request.path()
                if (path == "/health" || path == "/ready" || path == "/metrics") "probe" else call.request.origin.remoteAddress
            }
            requestWeight { call, key ->
                when {
                    key == "probe" -> 0
                    call.request.path() == "/api/v1/auth/send-otp" -> OTP_SEND_WEIGHT
                    else -> 1
                }
            }
        }
    }
}
