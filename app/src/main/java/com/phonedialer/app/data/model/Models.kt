package com.phonedialer.app.data.model

import java.io.File

data class ContactItem(
    val id: String,
    val name: String,
    val phoneNumber: String,
    val normalizedNumber: String,
    val isStarred: Boolean = false,
    val photoUri: String? = null
)

enum class CallLogType {
    INCOMING,
    OUTGOING,
    MISSED,
    REJECTED,
    UNKNOWN
}

data class CallLogItem(
    val id: String,
    val number: String,
    val cachedName: String?,
    val type: CallLogType,
    val dateMillis: Long,
    val durationSec: Long
) {
    val displayName: String
        get() = cachedName?.takeIf { it.isNotBlank() } ?: number.ifBlank { "Unknown" }
}

data class RecordingItem(
    val file: File,
    val displayName: String,
    val phoneNumber: String,
    val timestampMillis: Long,
    val durationMillis: Long,
    val sizeBytes: Long
)

enum class AutoRecordMode(val label: String, val description: String) {
    OFF("Off", "Only record when you tap Record during a call"),
    ALL("All calls", "Automatically start recording when a call connects"),
    UNKNOWN_NUMBERS("Unknown numbers", "Auto-record calls from numbers not saved in your contacts"),
    SELECTED_CONTACTS("Selected contacts", "Auto-record only selected contacts")
}

enum class AudioSourcePreference(val label: String, val description: String) {
    AUTO("Auto (Recommended)", "Starts with Microphone (most reliable during calls) and auto-switches if silenced"),
    MIC("Standard Microphone", "Direct device microphone (captures your voice; use Speaker for remote voice)"),
    VOICE_COMMUNICATION("Voice Communication", "VoIP/communication mic path with echo cancellation (may be silenced on some phones during cellular calls)")
}

enum class AudioRoute(val label: String) {
    EARPIECE("Phone"),
    SPEAKER("Speaker"),
    BLUETOOTH("Bluetooth"),
    WIRED_HEADSET("Headset")
}

enum class ActiveCallState {
    IDLE,
    DIALING,
    RINGING,
    ACTIVE,
    HOLDING,
    DISCONNECTED
}

data class LiveRecordingDiagnostics(
    val audioSourceLabel: String = "",
    val sampleRateHz: Int = 0,
    val channelCount: Int = 1,
    val levelNormalized: Float = 0f,
    val peakAmplitude: Int = 0,
    val isSilencedByOs: Boolean = false,
    val hasDetectedSignal: Boolean = false,
    val statusMessage: String? = null
)

data class ActiveCallUiState(
    val callState: ActiveCallState = ActiveCallState.IDLE,
    val phoneNumber: String = "",
    val callerName: String? = null,
    val isIncoming: Boolean = false,
    val durationSeconds: Long = 0L,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val audioRoute: AudioRoute = AudioRoute.EARPIECE,
    val availableRoutes: List<AudioRoute> = listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER),
    val isOnHold: Boolean = false,
    val isRecording: Boolean = false,
    val recordingDurationSeconds: Long = 0L,
    val recordingDiagnostics: LiveRecordingDiagnostics = LiveRecordingDiagnostics(),
    val recordingError: String? = null
) {
    val displayName: String
        get() = callerName?.takeIf { it.isNotBlank() } ?: phoneNumber.ifBlank { "Unknown" }
}
