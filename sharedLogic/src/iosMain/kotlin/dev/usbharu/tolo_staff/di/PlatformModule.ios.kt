package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.streaming.FirestoreOperationsChangeNotifier
import org.koin.core.module.Module
import org.koin.dsl.module

actual fun platformModule(): Module = module {
    includes(
        grpcOperationsModule(
            changeNotifier = { get<FirestoreOperationsChangeNotifier>() },
        ),
    )
    single { FirestoreOperationsChangeNotifier() }
}
