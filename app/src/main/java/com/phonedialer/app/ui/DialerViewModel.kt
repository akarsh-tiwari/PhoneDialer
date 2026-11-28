package com.phonedialer.app.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.phonedialer.app.data.model.AudioSourcePreference
import com.phonedialer.app.data.model.AutoRecordMode
import com.phonedialer.app.data.model.CallLogItem
import com.phonedialer.app.data.model.ContactItem
import com.phonedialer.app.data.model.LiveRecordingDiagnostics
import com.phonedialer.app.data.model.RecordingItem
import com.phonedialer.app.data.preferences.RecordingPreferences
import com.phonedialer.app.data.repository.CallLogRepository
import com.phonedialer.app.data.repository.ContactsRepository
import com.phonedialer.app.data.repository.RecordingsRepository
import com.phonedialer.app.recording.CallRecorderEngine
import com.phonedialer.app.telecom.DefaultDialerHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

class DialerViewModel(application: Application) : AndroidViewModel(application) {

    private val contactsRepo = ContactsRepository(application)
    private val callLogRepo = CallLogRepository(application)
    private val recordingsRepo = RecordingsRepository(application)
    private val testRecorder = CallRecorderEngine(application)
    val recordingPrefs = RecordingPreferences(application)

    private val _contacts = MutableStateFlow<List<ContactItem>>(emptyList())
    val contacts: StateFlow<List<ContactItem>> = _contacts.asStateFlow()

    private val _recentCalls = MutableStateFlow<List<CallLogItem>>(emptyList())
    val recentCalls: StateFlow<List<CallLogItem>> = _recentCalls.asStateFlow()

    private val _recordings = MutableStateFlow<List<RecordingItem>>(emptyList())
    val recordings: StateFlow<List<RecordingItem>> = _recordings.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isDefaultDialer = MutableStateFlow(DefaultDialerHelper.isDefaultDialer(application))
    val isDefaultDialer: StateFlow<Boolean> = _isDefaultDialer.asStateFlow()

    private val _hasRecordAudioPermission = MutableStateFlow(checkMicPermission(application))
    val hasRecordAudioPermission: StateFlow<Boolean> = _hasRecordAudioPermission.asStateFlow()

    val isTestRecording: StateFlow<Boolean> = testRecorder.isRecording
    val testDiagnostics: StateFlow<LiveRecordingDiagnostics> = testRecorder.diagnostics
    val testError: StateFlow<String?> = testRecorder.lastError

    val recordingsPath: String
        get() = recordingsRepo.getRecordingsDir().absolutePath

    private fun checkMicPermission(app: Application): Boolean {
        return ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun refreshAll() {
        val ctx = getApplication<Application>()
        _isDefaultDialer.value = DefaultDialerHelper.isDefaultDialer(ctx)
        _hasRecordAudioPermission.value = checkMicPermission(ctx)
        viewModelScope.launch {
            _contacts.value = contactsRepo.getAllContacts()
        }
        viewModelScope.launch {
            _recentCalls.value = callLogRepo.getRecentCalls()
        }
        viewModelScope.launch {
            _recordings.value = recordingsRepo.getAllRecordings()
        }
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            _recordings.value = recordingsRepo.getAllRecordings()
        }
    }

    /**
     * Records a 5-second diagnostic test clip through the exact same CallRecorderEngine
     * pipeline so the user can immediately verify mic capture, AAC encoding, and playback.
     */
    fun runMicTestRecording() {
        if (testRecorder.isRecording.value) {
            testRecorder.stopRecording()
            viewModelScope.launch {
                delay(400L)
                _recordings.value = recordingsRepo.getAllRecordings()
            }
            return
        }

        if (testRecorder.startRecording("Mic Test", "TEST")) {
            viewModelScope.launch {
                delay(5200L)
                if (testRecorder.isRecording.value) {
                    testRecorder.stopRecording()
                    delay(450L)
                    _recordings.value = recordingsRepo.getAllRecordings()
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleFavorite(contact: ContactItem) {
        viewModelScope.launch {
            if (contactsRepo.setContactStarred(contact.id, !contact.isStarred)) {
                _contacts.value = contactsRepo.getAllContacts()
            }
        }
    }

    fun deleteCallLog(id: String) {
        viewModelScope.launch {
            if (callLogRepo.deleteCallLogEntry(id)) {
                _recentCalls.value = callLogRepo.getRecentCalls()
            }
        }
    }

    fun deleteRecording(file: File) {
        viewModelScope.launch {
            if (recordingsRepo.deleteRecording(file)) {
                _recordings.value = recordingsRepo.getAllRecordings()
            }
        }
    }

    fun renameRecording(file: File, newName: String) {
        viewModelScope.launch {
            if (recordingsRepo.renameRecording(file, newName)) {
                _recordings.value = recordingsRepo.getAllRecordings()
            }
        }
    }

    fun setAutoRecordMode(mode: AutoRecordMode) {
        recordingPrefs.setAutoRecordMode(mode)
    }

    fun setAudioSource(source: AudioSourcePreference) {
        recordingPrefs.setAudioSource(source)
    }

    fun toggleSelectedContactForRecording(normalizedNumber: String) {
        recordingPrefs.toggleSelectedNumber(normalizedNumber)
    }

    override fun onCleared() {
        testRecorder.stopRecording()
        super.onCleared()
    }
}
