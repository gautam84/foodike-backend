package com.example.foodike.plugins

import com.example.foodike.notification.api.routes.registerNotificationRoutes
import com.example.foodike.order.api.routes.registerOrderRoutes
import com.example.foodike.restaurant.api.routes.registerRestaurantRoutes
import com.example.foodike.tracking.api.routes.registerTrackingRoutes
import com.example.foodike.user.api.routes.registerAdminRoutes
import com.example.foodike.user.api.routes.registerUserRoutes
import com.example.foodike.payment.api.routes.registerPaymentRoutes
import io.ktor.server.application.Application
import io.ktor.server.plugins.swagger.swaggerUI
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.http.content.staticFiles
import io.ktor.server.routing.application
import java.io.File

fun Application.configureRouting() {
    routing {
        swaggerUI(path = "docs", swaggerFile = "openapi/documentation.yaml")
        swaggerUI(path = "auth/docs", swaggerFile = "openapi/documentation.yaml") // old path, kept for existing links

        get("/") {
            call.respond(mapOf("name" to "foodike-backend", "architecture" to "modular-monolith"))
        }

        healthRoutes()

        // Local image storage is served straight from disk; S3 objects are served by the bucket.
        val storage = application.storageConfig()
        if (storage.provider.equals("local", ignoreCase = true)) {
            staticFiles("/media", File(storage.localDir))
        }

        route("/api/v1") {
            registerUserRoutes()
            registerAdminRoutes()
            registerRestaurantRoutes()
            registerOrderRoutes()
            registerPaymentRoutes()
            registerNotificationRoutes()
            registerTrackingRoutes()
        }
    }
}
