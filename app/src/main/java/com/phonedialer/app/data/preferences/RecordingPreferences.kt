package com.phonedialer.app.data.preferences

import android.content.Context
import android.content.SharedPreferences
import com.phonedialer.app.data.model.AudioSourcePreference
import com.phonedialer.app.data.model.AutoRecordMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class RecordingPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _autoRecordMode = MutableStateFlow(loadAutoRecordMode())
    val autoRecordMode: StateFlow<AutoRecordMode> = _autoRecordMode.asStateFlow()

    private val _selectedNumbers = MutableStateFlow(loadSelectedNumbers())
    val selectedNumbers: StateFlow<Set<String>> = _selectedNumbers.asStateFlow()

    private val _audioSource = MutableStateFlow(loadAudioSource())
    val audioSource: StateFlow<AudioSourcePreference> = _audioSource.asStateFlow()

    private fun loadAutoRecordMode(): AutoRecordMode {
        val raw = prefs.getString(KEY_AUTO_RECORD_MODE, AutoRecordMode.OFF.name)
        return runCatching { AutoRecordMode.valueOf(raw ?: AutoRecordMode.OFF.name) }
            .getOrDefault(AutoRecordMode.OFF)
    }

    private fun loadSelectedNumbers(): Set<String> {
        return prefs.getStringSet(KEY_SELECTED_NUMBERS, emptySet())?.toSet() ?: emptySet()
    }

    private fun loadAudioSource(): AudioSourcePreference {
        val raw = prefs.getString(KEY_AUDIO_SOURCE, AudioSourcePreference.AUTO.name)
        return runCatching { AudioSourcePreference.valueOf(raw ?: AudioSourcePreference.AUTO.name) }
            .getOrDefault(AudioSourcePreference.AUTO)
    }

    fun setAutoRecordMode(mode: AutoRecordMode) {
        prefs.edit().putString(KEY_AUTO_RECORD_MODE, mode.name).apply()
        _autoRecordMode.value = mode
    }

    fun setAudioSource(source: AudioSourcePreference) {
        prefs.edit().putString(KEY_AUDIO_SOURCE, source.name).apply()
        _audioSource.value = source
    }

    fun toggleSelectedNumber(normalizedNumber: String) {
        val current = _selectedNumbers.value.toMutableSet()
        if (!current.add(normalizedNumber)) {
            current.remove(normalizedNumber)
        }
        prefs.edit().putStringSet(KEY_SELECTED_NUMBERS, current).apply()
        _selectedNumbers.value = current.toSet()
    }

    fun shouldAutoRecord(phoneNumber: String, isKnownContact: Boolean): Boolean {
        val normalized = normalizePhone(phoneNumber)
        return when (_autoRecordMode.value) {
            AutoRecordMode.OFF -> false
            AutoRecordMode.ALL -> true
            AutoRecordMode.UNKNOWN_NUMBERS -> !isKnownContact
            AutoRecordMode.SELECTED_CONTACTS -> _selectedNumbers.value.any { saved ->
                saved == normalized || (normalized.length >= 10 && saved.endsWith(normalized.takeLast(10)))
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "phone_dialer_recording_prefs"
        private const val KEY_AUTO_RECORD_MODE = "auto_record_mode"
        private const val KEY_SELECTED_NUMBERS = "selected_numbers"
        private const val KEY_AUDIO_SOURCE = "audio_source"

        fun normalizePhone(number: String): String {
            return number.filter { it.isDigit() || it == '+' }
        }
    }
}
