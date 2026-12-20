package dev.usbharu.tolo_staff.streaming

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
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
    fun `fallback refresh emits an unknown change each time`() = runTest {
        val notifier = FirestoreOperationsChangeNotifier()
        val received = mutableListOf<OperationsChangeHead>()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            notifier.observeGlobal().collect { received += it }
        }

        notifier.onFallbackRefresh()
        notifier.onFallbackRefresh()
        runCurrent()

        assertEquals(listOf("firestore.fallback", "firestore.fallback"), received.map { it.reason })
        assertEquals(listOf(OperationEntityType.UNKNOWN, OperationEntityType.UNKNOWN), received.map { it.entityType })
        assertEquals(listOf(1L, 2L), received.map { it.version })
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

    @Test
    fun `concurrent updates emit unique monotonic versions`() = runTest {
        val notifier = FirestoreOperationsChangeNotifier()
        val received = mutableListOf<OperationsChangeHead>()
        val collector = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            notifier.observeGlobal().collect { received += it }
        }

        coroutineScope {
            repeat(4) { worker ->
                launch(Dispatchers.Default) {
                    repeat(50) { index ->
                        notifier.onLatestDeliveryId("delivery-$worker-$index")
                    }
                }
            }
        }
        runCurrent()

        assertTrue(received.isNotEmpty())
        val versions = received.map { it.version }
        assertEquals(versions.size, versions.distinct().size)
        assertTrue(versions.zipWithNext().all { (a, b) -> a < b })
        assertEquals(received.size, received.map { it.entityId }.distinct().size)
        collector.cancel()
    }
}
