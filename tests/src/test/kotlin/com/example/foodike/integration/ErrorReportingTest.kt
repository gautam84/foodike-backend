package com.example.foodike.integration

import com.sun.net.httpserver.HttpServer
import io.sentry.Sentry
import org.slf4j.LoggerFactory
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPInputStream
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ErrorReportingTest {

    @Test
    fun errorLogsAreSentToSentryWhenDsnIsSet() {
        val envelopes = CopyOnWriteArrayList<String>()
        val fakeSentry = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                val raw = exchange.requestBody.readBytes()
                val gzipped = exchange.requestHeaders.getFirst("Content-Encoding")?.contains("gzip") == true
                envelopes += String(if (gzipped) GZIPInputStream(raw.inputStream()).readBytes() else raw)
                exchange.sendResponseHeaders(200, -1)
                exchange.close()
            }
            start()
        }
        try {
            val dsn = "http://publickey@127.0.0.1:${fakeSentry.address.port}/42"
            foodikeTest(overrides = mapOf("sentry.dsn" to dsn, "sentry.release" to "test-sha")) {
                startApplication()
                assertTrue(Sentry.isEnabled(), "Sentry should be initialised when SENTRY_DSN is set")

                LoggerFactory.getLogger("com.example.foodike.ErrorReportingTest")
                    .error("order consumer crashed", IllegalStateException("boom-marker"))

                assertTrue(
                    eventually(5_000) { envelopes.any { "boom-marker" in it } },
                    "no Sentry event received: $envelopes"
                )
                val event = envelopes.first { "boom-marker" in it }
                assertTrue("test-sha" in event, "release tag missing")
                assertTrue("\"environment\":\"development\"" in event, "environment missing")
            }
            assertFalse(Sentry.isEnabled(), "Sentry should be closed when the application stops")
        } finally {
            fakeSentry.stop(0)
        }
    }

    @Test
    fun reportingIsOffWithoutDsn() = foodikeTest {
        startApplication()
        assertFalse(Sentry.isEnabled())
    }
}
