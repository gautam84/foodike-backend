package com.example.foodike.plugins

import com.example.foodike.notification.infrastructure.persistence.DeviceTokensTable
import com.example.foodike.notification.infrastructure.persistence.NotificationsTable
import com.example.foodike.order.infrastructure.persistence.CartItemsTable
import com.example.foodike.order.infrastructure.persistence.CartsTable
import com.example.foodike.order.infrastructure.persistence.OrderItemsTable
import com.example.foodike.order.infrastructure.persistence.OrdersTable
import com.example.foodike.payment.infrastructure.persistence.PaymentsTable
import com.example.foodike.restaurant.infrastructure.persistence.MenuCategoriesTable
import com.example.foodike.restaurant.infrastructure.persistence.MenuItemsTable
import com.example.foodike.restaurant.infrastructure.persistence.RestaurantHoursTable
import com.example.foodike.restaurant.infrastructure.persistence.RestaurantsTable
import com.example.foodike.restaurant.infrastructure.persistence.ReviewsTable
import com.example.foodike.tracking.infrastructure.persistence.TrackingSessionsTable
import com.example.foodike.user.infrastructure.persistence.AddressesTable
import com.example.foodike.user.infrastructure.persistence.RefreshTokensTable
import com.example.foodike.user.infrastructure.persistence.SsoIdentitiesTable
import com.example.foodike.user.infrastructure.persistence.UsersTable
import org.jetbrains.exposed.sql.Table

/**
 * Every Exposed table the monolith owns. Flyway migrations create the schema; this list exists so
 * tests can assert the migrated schema matches these definitions exactly.
 */
val AllTables: List<Table> = listOf(
    UsersTable,
    RefreshTokensTable,
    SsoIdentitiesTable,
    AddressesTable,
    RestaurantsTable,
    RestaurantHoursTable,
    MenuCategoriesTable,
    MenuItemsTable,
    ReviewsTable,
    CartsTable,
    CartItemsTable,
    OrdersTable,
    OrderItemsTable,
    NotificationsTable,
    DeviceTokensTable,
    TrackingSessionsTable,
    PaymentsTable,
)
