package dev.usbharu.tolo_staff.streaming

import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.FirebaseOptions
import dev.gitlive.firebase.apps
import dev.gitlive.firebase.auth.auth
import dev.gitlive.firebase.firestore.firestore
import dev.gitlive.firebase.initialize
import dev.usbharu.tolo_staff.logging.AppLogger

actual class OperationsFirebaseBootstrap {
    private val logger = AppLogger.withTag("OperationsFirebaseBootstrap")

    actual fun initialize(context: Any?, config: OperationsStreamingConfig) {
        if (Firebase.apps(context).isNotEmpty()) {
            logger.debug { "Firebase initialization skipped because an app already exists" }
            return
        }

        Firebase.initialize(
            context = context,
            options = FirebaseOptions(
                applicationId = config.applicationId,
                apiKey = config.apiKey,
                projectId = config.projectId,
                gcmSenderId = config.senderId,
            )
        )
        if (config.enabled) {
            Firebase.firestore.useEmulator(config.host, config.port)
            Firebase.auth.useEmulator(config.host, config.authPort)
            logger.info {
                "Configured Firebase emulators during bootstrap: host=${config.host}, firestorePort=${config.port}, authPort=${config.authPort}, projectId=${config.projectId}"
            }
        } else {
            logger.info {
                "Configured Firebase for ${config.projectId} without emulators (appId=${config.applicationId})"
            }
        }
    }
}
