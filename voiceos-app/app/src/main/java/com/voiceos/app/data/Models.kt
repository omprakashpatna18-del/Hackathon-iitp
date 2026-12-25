package com.voiceos.app.data

import kotlinx.serialization.Serializable

@Serializable
data class CommandRequest(val utterance: String)

@Serializable
data class CommandResponse(
    val spoken_text: String,
    val awaiting_confirmation: Boolean = false,
    val is_payment: Boolean = false,
    val outcomes: List<String>? = null
)

@Serializable
data class HealthResponse(
    val status: String = "offline",
    val version: String = "0.3.0",
    val execution_mode: String = "adb_fallback",
    val remote_connected: Boolean = false,
    val adb_connected: Boolean = false,
    val device: String = "Unknown",
    val apps_cached: Int = 0,
    val awaiting_confirmation: Boolean = false,
    val pending_insights: Int = 0
)

@Serializable
data class SuggestedActionDto(
    val action_type: String = "none",
    val target: String = "",
    val payload: String = "",
    val dismiss_action_type: String = "none",
    val risk_level: String = "low"
)

@Serializable
data class InsightDto(
    val insight_id: String,
    val event_type: String,
    val urgency: String = "actionable",
    val autonomy_level: String = "L2_suggest",
    val spoken_brief: String,
    val reason: String = "",
    val is_scam_warning: Boolean = false,
    val is_payment: Boolean = false,
    val suppressed: Boolean = false,
    val status: String = "pending",
    val suggested_action: SuggestedActionDto = SuggestedActionDto()
)

@Serializable
data class InsightsResponse(val insights: List<InsightDto> = emptyList())

@Serializable
data class ApproveResponse(
    val ok: Boolean = false,
    val spoken_text: String = "",
    val awaiting_confirmation: Boolean = false,
    val is_payment: Boolean = false,
    val method: String = ""
)

@Serializable
data class PreferencesRequest(val preferences: Map<String, String>)

@Serializable
data class MemoryTurnDto(val role: String = "user", val text: String = "")

@Serializable
data class MemoryStatusDto(val word: String = "Idle", val detail: String = "")

@Serializable
data class MemoryResponse(
    val turns: List<MemoryTurnDto> = emptyList(),
    val status: MemoryStatusDto = MemoryStatusDto()
)

@Serializable
data class ContextCalendarEvent(
    val event_id: String = "",
    val title: String = "",
    val start_ts: Double = 0.0,
    val end_ts: Double = 0.0,
    val location: String = ""
)

@Serializable
data class ContextResponse(
    val device_state: Map<String, Map<String, kotlinx.serialization.json.JsonElement>> = emptyMap(),
    val upcoming_calendar: List<ContextCalendarEvent> = emptyList(),
    val user_preferences: Map<String, String> = emptyMap()
)

@Serializable
data class PlanStepDto(
    val index: Int = 1,
    val title: String = "",
    val status: String = "pending"
)

@Serializable
data class TaskPlanDto(
    val task_id: String = "",
    val title: String = "",
    val skill: String = "",
    val overall: String = "running",
    val steps: List<PlanStepDto> = emptyList()
)

enum class OrbState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    CONFIRM_REQUIRED,
    ERROR
}
