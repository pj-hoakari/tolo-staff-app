package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.auth.DpopKeyStore
import dev.usbharu.tolo_staff.feature.appshell.AppShellViewModel
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.feature.session.SessionViewModel
import dev.usbharu.tolo_staff.runtime.DeploymentUrls
import dev.usbharu.tolo_staff.runtime.StackEndpointProvider
import dev.usbharu.tolo_staff.streaming.AppForegroundState
import dev.usbharu.tolo_staff.streaming.ConnectionStateReporter
import dev.usbharu.tolo_staff.streaming.DeviceTokenRegistrar
import dev.usbharu.tolo_staff.streaming.OperationsSession
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

class KoinHelper : KoinComponent {
    fun getAppShellViewModel(): AppShellViewModel = get()

    fun getSessionViewModel(): SessionViewModel = get()

    fun getAuthRepository(): AuthRepository = get()

    fun getDpopKeyStore(): DpopKeyStore = get()

    fun getStackEndpointProvider(): StackEndpointProvider = get()

    fun getCurrentStackUrls(): DeploymentUrls? = get<StackEndpointProvider>().current

    fun getConnectionStateReporter(): ConnectionStateReporter = get()

    fun getAppForegroundState(): AppForegroundState = get()

    fun getDeviceTokenRegistrar(): DeviceTokenRegistrar = get()

    fun getOperationsSession(): OperationsSession = get()
}
