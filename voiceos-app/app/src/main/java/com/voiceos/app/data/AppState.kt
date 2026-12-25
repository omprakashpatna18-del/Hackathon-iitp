package com.voiceos.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class VoiceUiSnapshot(
    val orbState: OrbState = OrbState.IDLE,
    val lastSpokenText: String = "Tap the orb or speak anytime to control your phone.",
    val lastUserText: String = "",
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
    val overlayVisible: Boolean = false
)

object AppState {
    private val _snapshot = MutableStateFlow(VoiceUiSnapshot())
    val snapshot: StateFlow<VoiceUiSnapshot> = _snapshot.asStateFlow()

    fun update(transform: (VoiceUiSnapshot) -> VoiceUiSnapshot) {
        _snapshot.update(transform)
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
