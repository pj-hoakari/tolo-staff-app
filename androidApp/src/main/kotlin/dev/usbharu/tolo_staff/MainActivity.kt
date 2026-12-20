package dev.usbharu.tolo_staff

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import dev.usbharu.tolo_staff.di.KoinHelper

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        val oidcCoordinator = AndroidOidcCoordinator(
            context = applicationContext,
            endpointProvider = KoinHelper().getStackEndpointProvider(),
            repository = KoinHelper().getAuthRepository(),
            dpopKeyStore = KoinHelper().getDpopKeyStore(),
        )

        setContent {
            ToloStaffAndroidRoot(oidcCoordinator = oidcCoordinator)
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    ToloStaffAndroidApp()
}
