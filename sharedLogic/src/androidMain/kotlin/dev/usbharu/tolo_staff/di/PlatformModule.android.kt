package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.streaming.AppForegroundState
import dev.usbharu.tolo_staff.streaming.FirestoreLatestDeliveryIds
import dev.usbharu.tolo_staff.streaming.GrpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.InstallationDeviceId
import dev.usbharu.tolo_staff.streaming.OperationsSession
import dev.usbharu.tolo_staff.streaming.RealtimeDeliveryFeed
import dev.usbharu.tolo_staff.streaming.RealtimeDeliveryRepository
import dev.usbharu.tolo_staff.streaming.RealtimeFeedEvent
import dev.usbharu.tolo_staff.streaming.RealtimeOperationsChangeNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.shareIn
import org.koin.core.module.Module
import org.koin.dsl.module

actual fun platformModule(): Module = module {
    includes(grpcOperationsModule(changeNotifier = { RealtimeOperationsChangeNotifier(get<SharedFlow<RealtimeFeedEvent>>()) }))
    single<CoroutineScope> { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    single<SharedFlow<RealtimeFeedEvent>> {
        val eventClient = get<ConnectClients>().event
        RealtimeDeliveryFeed(
            realtime = eventClient.realtimeFetchService,
            deliveryCoordination = eventClient.deliveryCoordinationService,
            scopeFlow = get<OperationsSession>().scope,
            latestDeliveryIds = FirestoreLatestDeliveryIds(eventClient.realtimeFetchService)::observe,
            deviceId = get<InstallationDeviceId>().value,
            foregroundFlow = get<AppForegroundState>().isActive,
            scopedDeliveryCoordination = { scope ->
                eventClient.withMetadataProvider(
                    GrpcMetadataProvider {
                        mapOf("authorization" to "Bearer ${scope.accessToken}")
                    }
                ).deliveryCoordinationService
            },
        ).events().shareIn(get(), SharingStarted.Eagerly)
    }
    single { RealtimeDeliveryRepository(events = get<SharedFlow<RealtimeFeedEvent>>(), scope = get()) }
}
