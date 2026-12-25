package com.voiceos.app.domain.model

import java.util.Locale

enum class VoiceLanguage(
    val localeTag: String,
    val label: String,
) {
    ENGLISH("en-IN", "English"),
    HINDI("hi-IN", "हिन्दी");

    val locale: Locale
        get() = Locale.forLanguageTag(localeTag)
}
