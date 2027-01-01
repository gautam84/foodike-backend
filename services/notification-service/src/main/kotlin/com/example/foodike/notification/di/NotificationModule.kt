package com.example.foodike.notification.di

import com.example.foodike.notification.domain.port.DeviceTokenRepository
import com.example.foodike.notification.domain.port.NotificationRepository
import com.example.foodike.notification.domain.port.NotificationSender
import com.example.foodike.notification.domain.port.PushGateway
import com.example.foodike.notification.domain.service.NotificationEventConsumer
import com.example.foodike.notification.domain.service.NotificationService
import com.example.foodike.notification.infrastructure.dispatch.ChannelNotificationSender
import com.example.foodike.notification.infrastructure.dispatch.PushConfig
import com.example.foodike.notification.infrastructure.dispatch.createPushGateway
import com.example.foodike.notification.infrastructure.persistence.ExposedDeviceTokenRepository
import com.example.foodike.notification.infrastructure.persistence.ExposedNotificationRepository
import org.koin.core.module.Module
import org.koin.dsl.module

/** Requires a [PushConfig] binding, provided by the app composition root from configuration. */
val notificationModule: Module = module {
    single<NotificationRepository> { ExposedNotificationRepository() }
    single<DeviceTokenRepository> { ExposedDeviceTokenRepository() }
    single<PushGateway> { createPushGateway(get<PushConfig>()) }
    single<NotificationSender> { ChannelNotificationSender(deviceTokens = get(), push = get()) }
    single { NotificationService(repository = get(), sender = get(), deviceTokens = get()) }
    single { NotificationEventConsumer(eventBus = get(), service = get()) }
}
