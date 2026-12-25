package com.voiceos.app.data.remote

import com.voiceos.app.domain.model.AgentServerEvent
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceOsApiClientTest {
    @Test
    fun healthUsesActualResponseAndDoesNotSendOptionalToken() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse().setBody(
                    """{"status":"ok","device":"Pixel","adb_connected":true,"apps_cached":12,"awaiting_confirmation":false}""",
                ),
            )
            val client = VoiceOsApiClient(server.url("/").toString(), "secret-token")

            val health = client.getHealth()
            val request = server.takeRequest()

            assertEquals("ok", health.status)
            assertEquals("Pixel", health.device)
            assertTrue(health.adbConnected)
            assertEquals("/health", request.path)
            assertEquals(null, request.getHeader("Authorization"))
        }
    }

    @Test
    fun commandsConfirmAndCancelUseBackendContractAndBearerAuth() = runBlocking {
        MockWebServer().use { server ->
            repeat(3) {
                server.enqueue(
                    MockResponse().setBody(
                        """{"spoken_text":"Done","awaiting_confirmation":false,"is_payment":false}""",
                    ),
                )
            }
            val client = VoiceOsApiClient(server.url("/").toString(), "api-token")

            assertEquals("Done", client.sendCommand("Battery check karo.").spokenText)
            assertEquals("Done", client.confirmAction().spokenText)
            assertEquals("Done", client.cancelAction().spokenText)

            val commandRequest = server.takeRequest()
            assertEquals("/command", commandRequest.path)
            assertEquals("Bearer api-token", commandRequest.getHeader("Authorization"))
            assertEquals("""{"utterance":"Battery check karo."}""", commandRequest.body.readUtf8())
            assertEquals("/confirm", server.takeRequest().path)
            assertEquals("/cancel", server.takeRequest().path)
        }
    }

    @Test
    fun httpAndInvalidJsonResponsesFailExplicitly() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401))
            server.enqueue(MockResponse().setBody("not-json"))
            val client = VoiceOsApiClient(server.url("/").toString())

            val httpError = runCatching { client.sendCommand("hello") }.exceptionOrNull()
            val jsonError = runCatching { client.sendCommand("hello") }.exceptionOrNull()

            assertTrue(httpError is IOException)
            assertTrue(httpError?.message.orEmpty().contains("HTTP 401"))
            assertTrue(jsonError is IOException)
            assertTrue(jsonError?.message.orEmpty().contains("invalid response"))
        }
    }

    @Test
    fun websocketParsesAllBackendEventsAndUsesRequiredTokenQuery() {
        MockWebServer().use { server ->
            val connected = CountDownLatch(1)
            val receivedEvents = CountDownLatch(4)
            val events = mutableListOf<AgentServerEvent>()
            val eventLock = Any()
            server.enqueue(
                MockResponse().withWebSocketUpgrade(
                    object : WebSocketListener() {
                        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
                            webSocket.send("""{"type":"utterance","data":{"text":"Hello"}}""")
                            webSocket.send(
                                """{"type":"reply","data":{"spoken_text":"Hi","awaiting_confirmation":false,"is_payment":false}}""",
                            )
                            webSocket.send(
                                """{"type":"confirmation_required","data":{"spoken_text":"Review this","awaiting_confirmation":true,"is_payment":true}}""",
                            )
                            webSocket.send(
                                """{"type":"notification","data":{"brief":"Redacted message","app":"com.example.chat"}}""",
                            )
                        }
                    },
                ),
            )
            val client = VoiceOsApiClient(server.url("/").toString(), "socket-token")

            val socket = client.connectNotifications(
                onConnected = { connected.countDown() },
                onEvent = { event ->
                    synchronized(eventLock) { events.add(event) }
                    receivedEvents.countDown()
                },
                onError = {},
            )

            assertTrue(connected.await(3, TimeUnit.SECONDS))
            assertTrue(receivedEvents.await(3, TimeUnit.SECONDS))
            val request = server.takeRequest()
            assertEquals("/ws/events", request.requestUrl?.encodedPath)
            assertEquals("socket-token", request.requestUrl?.queryParameter("token"))
            assertEquals(null, request.getHeader("Authorization"))
            synchronized(eventLock) {
                assertEquals(4, events.size)
                assertEquals(AgentServerEvent.Utterance("Hello"), events[0])
                assertEquals(false, (events[1] as AgentServerEvent.Reply).reply.awaitingConfirmation)
                assertTrue((events[2] as AgentServerEvent.Reply).confirmationRequired)
                val notification = (events[3] as AgentServerEvent.Notification).notification
                assertEquals("Redacted message", notification.redactedSummary)
                assertEquals("com.example.chat", notification.appPackage)
                assertFalse(notification.redactedSummary.contains("secret-token"))
            }
            socket.close(1000, "test complete")
        }
    }
}
