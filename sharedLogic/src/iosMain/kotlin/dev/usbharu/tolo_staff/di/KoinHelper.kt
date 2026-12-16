package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.auth.DpopKeyStore
import dev.usbharu.tolo_staff.feature.appshell.AppShellViewModel
import dev.usbharu.tolo_staff.feature.auth.AuthRepository
import dev.usbharu.tolo_staff.feature.auth.AuthViewModel
import dev.usbharu.tolo_staff.feature.contactchat.ContactChatViewModel
import dev.usbharu.tolo_staff.feature.sample.SampleViewModel
import dev.usbharu.tolo_staff.feature.session.SessionViewModel
import dev.usbharu.tolo_staff.runtime.DeploymentEnvironment
import dev.usbharu.tolo_staff.runtime.DeploymentUrls
import dev.usbharu.tolo_staff.runtime.StackEndpointProvider
import dev.usbharu.tolo_staff.streaming.ConnectionStateReporter
import dev.usbharu.tolo_staff.streaming.FirestoreOperationsChangeNotifier
import dev.usbharu.tolo_staff.streaming.FirestoreTokenIssuer
import dev.usbharu.tolo_staff.streaming.OperationsSession
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

class KoinHelper : KoinComponent {
    fun getAppShellViewModel(): AppShellViewModel = get()

    fun getContactChatViewModel(): ContactChatViewModel = get()

    fun getSampleViewModel(): SampleViewModel = get()

    fun getSessionViewModel(): SessionViewModel = get()

    fun getAuthViewModel(): AuthViewModel = get()

    fun getAuthRepository(): AuthRepository = get()

    fun getDpopKeyStore(): DpopKeyStore = get()

    fun getDeploymentEnvironment(): DeploymentEnvironment = get()

    fun getStackEndpointProvider(): StackEndpointProvider = get()

    fun getCurrentStackUrls(): DeploymentUrls? = get<StackEndpointProvider>().current

    fun getFirestoreTokenIssuer(): FirestoreTokenIssuer = get()

    fun getFirestoreOperationsChangeNotifier(): FirestoreOperationsChangeNotifier = get()

    fun getConnectionStateReporter(): ConnectionStateReporter = get()

    fun getOperationsSession(): OperationsSession = get()
}
