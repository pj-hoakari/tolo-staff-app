package dev.usbharu.tolo_staff

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.DONT_KILL_APP
import com.google.firebase.iid.FirebaseInstanceIdReceiver
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import dev.usbharu.tolo_staff.di.KoinHelper
import dev.usbharu.tolo_staff.streaming.PushTokenProvider
import kotlinx.coroutines.tasks.await

class ToloStaffMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        KoinHelper().getDeviceTokenRegistrar().onTokenRefreshed()
    }
}

internal class FirebasePushTokenProvider(context: Context) : PushTokenProvider {
    private val packageManager = context.packageManager
    private val pushReceiver = ComponentName(context, FirebaseInstanceIdReceiver::class.java)

    override suspend fun token(): String {
        val messaging = FirebaseMessaging.getInstance()
        if (packageManager.getComponentEnabledSetting(pushReceiver) == COMPONENT_ENABLED_STATE_DISABLED) {
            messaging.deleteToken().await()
            setPushReceiverState(COMPONENT_ENABLED_STATE_DEFAULT)
        }
        return messaging.token.await()
    }

    override suspend fun deleteToken() {
        setPushReceiverState(COMPONENT_ENABLED_STATE_DISABLED)
        FirebaseMessaging.getInstance().deleteToken().await()
    }

    private fun setPushReceiverState(state: Int) {
        packageManager.setComponentEnabledSetting(pushReceiver, state, DONT_KILL_APP)
    }
}
