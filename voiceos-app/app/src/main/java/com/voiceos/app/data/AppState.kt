package com.voiceos.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ChatMsg(val text: String, val mine: Boolean)

data class VoiceUiSnapshot(
    val orbState: OrbState = OrbState.IDLE,
    val lastSpokenText: String = "How can I help?",
    val lastUserText: String = "",
    val messages: List<ChatMsg> = emptyList(),
    val darkTheme: Boolean = true,
    val backendConnected: Boolean = false,
    val remoteWsConnected: Boolean = false,
    val executionMode: String = "offline",
    val deviceName: String = "",
    val appsCached: Int = 0,
    val awaitingConfirmation: Boolean = false,
    val confirmationPrompt: String = "",
    val isPaymentConfirmation: Boolean = false,
    val insights: List<InsightDto> = emptyList(),
    val batteryLevel: Int = -1,
    val batteryCharging: Boolean = false,
    val networkStatus: String = "unknown",
    val upcomingCalendar: List<ContextCalendarEvent> = emptyList(),
    val statusWord: String = "Idle",
    val statusDetail: String = "",
    val memoryTurns: List<ChatMsg> = emptyList(),
    val activePlan: TaskPlanDto? = null,
    val overlayVisible: Boolean = false
)

object AppState {
    private val _snapshot = MutableStateFlow(VoiceUiSnapshot())
    val snapshot: StateFlow<VoiceUiSnapshot> = _snapshot.asStateFlow()

    fun update(transform: (VoiceUiSnapshot) -> VoiceUiSnapshot) {
        _snapshot.update(transform)
    }

    fun addMessage(text: String, mine: Boolean) {
        if (text.isBlank()) return
        _snapshot.update { cur ->
            val updated = (cur.messages + ChatMsg(text, mine)).takeLast(40)
            cur.copy(
                messages = updated,
                lastUserText = if (mine) text else cur.lastUserText,
                lastSpokenText = if (!mine) text else cur.lastSpokenText
            )
        }
    }

    fun toggleTheme() {
        _snapshot.update { it.copy(darkTheme = !it.darkTheme) }
    }

    fun addOrUpdateInsight(insight: InsightDto) {
        _snapshot.update { cur ->
            val filtered = cur.insights.filterNot { it.insight_id == insight.insight_id }
            cur.copy(insights = listOf(insight) + filtered.take(29))
        }
    }

    fun setInsightStatus(id: String, status: String) {
        _snapshot.update { cur ->
            cur.copy(
                insights = cur.insights.map {
                    if (it.insight_id == id) it.copy(status = status) else it
                }
            )
        }
    }
}
