package dev.usbharu.tolo_staff.streaming

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class FirestoreOperationsChangeNotifierTest {
    @Test
    fun `emits connected and deduplicates latest delivery ids`() = runTest {
        val notifier = FirestoreOperationsChangeNotifier()
        val received = mutableListOf<OperationsChangeHead>()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            notifier.observeGlobal().collect { received += it }
        }

        notifier.onConnected()
        notifier.onLatestDeliveryId("delivery-1")
        notifier.onLatestDeliveryId("delivery-1")
        notifier.onLatestDeliveryId("")
        notifier.onLatestDeliveryId("delivery-2")
        runCurrent()

        assertEquals(
            listOf("firestore.connected", "firestore.latestDeliveryId", "firestore.latestDeliveryId"),
            received.map { it.reason },
        )
        assertEquals(listOf("", "delivery-1", "delivery-2"), received.map { it.entityId })
        assertEquals(listOf(1L, 2L, 3L), received.map { it.version })
        collector.cancel()
    }

    @Test
    fun `delivers changes to staff observers as well`() = runTest {
        val notifier = FirestoreOperationsChangeNotifier()
        val received = mutableListOf<OperationsChangeHead>()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            notifier.observeStaff("staff-1").collect { received += it }
        }

        notifier.onLatestDeliveryId("delivery-1")
        runCurrent()

        assertEquals(listOf("delivery-1"), received.map { it.entityId })
        assertEquals(listOf(OperationEntityType.UNKNOWN), received.map { it.entityType })
        collector.cancel()
    }

    @Test
    fun `disconnect resets deduplication`() = runTest {
        val notifier = FirestoreOperationsChangeNotifier()
        val received = mutableListOf<OperationsChangeHead>()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            notifier.observeGlobal().collect { received += it }
        }

        notifier.onLatestDeliveryId("delivery-1")
        notifier.onDisconnected()
        notifier.onLatestDeliveryId("delivery-1")
        runCurrent()

        assertEquals(listOf("delivery-1", "delivery-1"), received.map { it.entityId })
        collector.cancel()
    }
}
