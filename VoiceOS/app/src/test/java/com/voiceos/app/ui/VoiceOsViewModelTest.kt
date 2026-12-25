package com.voiceos.app.ui

import com.voiceos.app.domain.model.AgentServerEvent
import com.voiceos.app.domain.model.BackendHealth
import com.voiceos.app.domain.model.BackendNotification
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
import org.junit.Assert.assertNull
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
            repository.listeners[0].onEvent(
                AgentServerEvent.Notification(
                    BackendNotification(
                        id = "notification-1",
                        appPackage = "com.example.chat",
                        redactedSummary = "Redacted update",
                        receivedAtMillis = 1L,
                    ),
                ),
            )
            runCurrent()
            assertEquals("Check battery", viewModel.uiState.value.lastBackendUtterance)
            assertEquals("Redacted update", viewModel.uiState.value.notifications.single().redactedSummary)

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

    @Test
    fun paymentConfirmationRequiresPendingActionAndExplicitAcknowledgement() =
        runTest(mainDispatcherRule.dispatcher) {
            val repository = FakeVoiceOsRepository()
            val viewModel = VoiceOsViewModel(repository)
            runCurrent()

            viewModel.confirmAction(paymentAcknowledged = true)
            runCurrent()
            assertEquals(0, repository.confirmCalls)

            repository.listeners[0].onEvent(
                AgentServerEvent.Reply(
                    reply = CommandReply(
                        spokenText = "Review payment",
                        awaitingConfirmation = true,
                        isPayment = true,
                    ),
                    confirmationRequired = true,
                ),
            )
            runCurrent()
            viewModel.confirmAction(paymentAcknowledged = false)
            runCurrent()
            assertEquals(0, repository.confirmCalls)
            assertTrue(viewModel.uiState.value.error.orEmpty().contains("payment warning"))

            viewModel.confirmAction(paymentAcknowledged = true)
            runCurrent()
            assertEquals(1, repository.confirmCalls)
        }

    @Test
    fun commandLengthAndVoiceErrorsFailClosed() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeVoiceOsRepository()
        val viewModel = VoiceOsViewModel(repository)
        runCurrent()

        viewModel.setVoiceState(VoiceInteractionState.LISTENING)
        viewModel.onVoiceError("Microphone permission was not granted.")
        assertEquals(VoiceInteractionState.IDLE, viewModel.uiState.value.voiceState)

        viewModel.sendCommand("x".repeat(2_001))
        runCurrent()
        assertEquals(0, repository.commandCalls)
        assertTrue(viewModel.uiState.value.error.orEmpty().contains("2000"))
    }

    @Test
    fun cancellationIsExplicitAndRequiresAPendingAction() = runTest(mainDispatcherRule.dispatcher) {
        val repository = FakeVoiceOsRepository()
        val viewModel = VoiceOsViewModel(repository)
        runCurrent()

        viewModel.cancelAction()
        runCurrent()
        assertEquals(0, repository.cancelCalls)

        repository.listeners[0].onEvent(
            AgentServerEvent.Reply(
                reply = CommandReply("Confirm or cancel", awaitingConfirmation = true),
                confirmationRequired = true,
            ),
        )
        runCurrent()
        viewModel.cancelAction()
        runCurrent()
        assertEquals(1, repository.cancelCalls)
    }

    @Test
    fun backendTokenIsSavedAndClearedWithoutExposingItsValueInState() =
        runTest(mainDispatcherRule.dispatcher) {
            val repository = FakeVoiceOsRepository()
            val viewModel = VoiceOsViewModel(repository)
            runCurrent()

            viewModel.saveApiToken("private-token")
            runCurrent()
            assertTrue(viewModel.uiState.value.hasApiToken)
            assertEquals("private-token", repository.savedToken)
            assertNull(viewModel.uiState.value.apiTokenError)

            viewModel.clearApiToken()
            runCurrent()
            assertEquals(false, viewModel.uiState.value.hasApiToken)
            assertNull(repository.savedToken)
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
    var commandCalls = 0
    var confirmCalls = 0
    var cancelCalls = 0
    var savedToken: String? = null

    override suspend fun loadApiToken(): String? = savedToken
    override suspend fun saveApiToken(token: String) {
        savedToken = token
    }
    override suspend fun clearApiToken() {
        savedToken = null
    }
    override suspend fun getHealth() = BackendHealth()
    override suspend fun sendCommand(utterance: String): CommandReply {
        commandCalls += 1
        return CommandReply()
    }
    override suspend fun confirmAction(): CommandReply {
        confirmCalls += 1
        return CommandReply()
    }
    override suspend fun cancelAction(): CommandReply {
        cancelCalls += 1
        return CommandReply()
    }

    override fun connectNotifications(listener: NotificationStreamListener): AutoCloseable {
        listeners += listener
        return AutoCloseable { closedStreams += 1 }
    }
}
