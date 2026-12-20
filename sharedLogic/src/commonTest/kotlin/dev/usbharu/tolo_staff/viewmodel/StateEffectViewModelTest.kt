package dev.usbharu.tolo_staff.viewmodel

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class StateEffectViewModelTest {
    @Test
    fun `buffers effects sent before a collector subscribes`() = runTest {
        val viewModel = TestViewModel(StandardTestDispatcher(testScheduler))

        viewModel.emit("first")
        viewModel.emit("second")

        val received = mutableListOf<String>()
        viewModel.observeEffect { received += it }
        advanceUntilIdle()

        assertEquals(listOf("first", "second"), received)
        viewModel.clear()
    }

    @Test
    fun `updates state through atomic update calls`() = runTest {
        val viewModel = TestViewModel(StandardTestDispatcher(testScheduler))

        viewModel.increment()
        viewModel.increment()
        viewModel.increment()

        assertEquals(3, viewModel.uiState.value)
        viewModel.clear()
    }

    private class TestViewModel(
        coroutineContext: kotlin.coroutines.CoroutineContext,
    ) : StateEffectViewModel<Int, String>(
        initialState = 0,
        coroutineContext = coroutineContext,
    ) {
        fun emit(effect: String) = sendEffect(effect)

        fun increment() = updateState { it + 1 }
    }
}
