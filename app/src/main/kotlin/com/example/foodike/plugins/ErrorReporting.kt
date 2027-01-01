package com.example.foodike.plugins

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.log
import io.sentry.Sentry
import io.sentry.logback.SentryAppender
import org.slf4j.LoggerFactory

private const val SENTRY_APPENDER = "SENTRY"

/**
 * Sends every ERROR log to Sentry (unhandled request exceptions, failed event consumers, push or
 * payment gateway errors), with recent INFO+ logs attached as breadcrumbs. Disabled unless
 * SENTRY_DSN is set. No personal data is sent beyond what the log lines themselves contain.
 */
fun Application.configureErrorReporting() {
    fun value(path: String) = environment.config.propertyOrNull(path)?.getString().orEmpty()
    val dsn = value("sentry.dsn")
    if (dsn.isBlank()) return

    Sentry.init { options ->
        options.dsn = dsn
        options.environment = value("app.env").ifBlank { "development" }
        value("sentry.release").takeIf { it.isNotBlank() }?.let { options.release = it }
        options.isSendDefaultPii = false
        options.isEnableUncaughtExceptionHandler = true
    }

    val context = LoggerFactory.getILoggerFactory() as LoggerContext
    val root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME)
    val appender = SentryAppender().apply {
        this.context = context
        name = SENTRY_APPENDER
        setMinimumEventLevel(Level.ERROR)
        setMinimumBreadcrumbLevel(Level.INFO)
        start()
    }
    root.addAppender(appender)
    log.info("Error reporting enabled (Sentry, environment={})", value("app.env").ifBlank { "development" })

    monitor.subscribe(ApplicationStopped) {
        detachSentry(root)
    }
}

private fun detachSentry(root: Logger) {
    root.getAppender(SENTRY_APPENDER)?.let {
        root.detachAppender(it)
        it.stop()
    }
    Sentry.close()
}
