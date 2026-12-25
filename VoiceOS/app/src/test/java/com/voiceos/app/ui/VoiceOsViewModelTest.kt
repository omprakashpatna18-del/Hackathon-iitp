package com.voiceos.app.ui

import com.voiceos.app.domain.model.AgentServerEvent
import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.CommandReply
import com.voiceos.app.domain.repository.NotificationStreamListener
import com.voiceos.app.domain.repository.VoiceOsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceOsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun notificationEventsUpdateStateAndReconnectWithIncreasingDelay() =
        runTest(mainDispatcherRule.dispatcher) {
            val repository = FakeVoiceOsRepository()
            val viewModel = VoiceOsViewModel(repository)
            runCurrent()
            assertEquals(1, repository.listeners.size)

            repository.listeners[0].onEvent(AgentServerEvent.Utterance("Check battery"))
            runCurrent()
            assertEquals("Check battery", viewModel.uiState.value.lastBackendUtterance)

            repository.listeners[0].onError("disconnected")
            runCurrent()
            assertEquals(EventStreamState.DISCONNECTED, viewModel.uiState.value.eventStreamState)
            advanceTimeBy(999)
            runCurrent()
            assertEquals(1, repository.listeners.size)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(2, repository.listeners.size)

            repository.listeners[1].onError("disconnected")
            runCurrent()
            advanceTimeBy(1_999)
            runCurrent()
            assertEquals(2, repository.listeners.size)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(3, repository.listeners.size)
            assertTrue(repository.closedStreams >= 2)
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val dispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(dispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

private class FakeVoiceOsRepository : VoiceOsRepository {
    val listeners = mutableListOf<NotificationStreamListener>()
    var closedStreams = 0

    override suspend fun getHealth() = BackendHealth()
    override suspend fun sendCommand(utterance: String) = CommandReply()
    override suspend fun confirmAction() = CommandReply()
    override suspend fun cancelAction() = CommandReply()

    override fun connectNotifications(listener: NotificationStreamListener): AutoCloseable {
        listeners += listener
        return AutoCloseable { closedStreams += 1 }
    }
}
