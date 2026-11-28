package com.phonedialer.app.telecom

import android.content.Context
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import com.phonedialer.app.data.model.ActiveCallState
import com.phonedialer.app.data.model.ActiveCallUiState
import com.phonedialer.app.data.model.AudioRoute
import com.phonedialer.app.data.preferences.RecordingPreferences
import com.phonedialer.app.data.repository.ContactsRepository
import com.phonedialer.app.recording.CallRecorderEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Central reactive Call Manager bridging Android Telecom InCallService,
 * the InCallActivity UI, and the Android-compliant CallRecorderEngine.
 */
object CallManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var inCallService: DialerInCallService? = null
    private var activeCall: Call? = null
    private var recorderEngine: CallRecorderEngine? = null
    private var recordingPrefs: RecordingPreferences? = null
    private var contactsRepo: ContactsRepository? = null

    private var callTimerJob: Job? = null
    private var recorderObserverJob: Job? = null
    private var autoRecordTriggeredForCurrentCall = false

    private val _uiState = MutableStateFlow(ActiveCallUiState())
    val uiState: StateFlow<ActiveCallUiState> = _uiState.asStateFlow()

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            handleStateChange(call, state)
        }
    }

    fun attachService(service: DialerInCallService) {
        inCallService = service
        initDependencies(service.applicationContext)
    }

    fun detachService(service: DialerInCallService) {
        if (inCallService === service) {
            inCallService = null
        }
    }

    private fun initDependencies(context: Context) {
        if (recorderEngine == null) {
            recorderEngine = CallRecorderEngine(context)
            observeRecorderState()
        }
        if (recordingPrefs == null) {
            recordingPrefs = RecordingPreferences(context)
        }
        if (contactsRepo == null) {
            contactsRepo = ContactsRepository(context)
        }
    }

    private fun observeRecorderState() {
        val engine = recorderEngine ?: return
        recorderObserverJob?.cancel()
        recorderObserverJob = scope.launch {
            launch {
                engine.isRecording.collect { recording ->
                    _uiState.update { it.copy(isRecording = recording) }
                }
            }
            launch {
                engine.recordingDurationSec.collect { sec ->
                    _uiState.update { it.copy(recordingDurationSeconds = sec) }
                }
            }
            launch {
                engine.diagnostics.collect { diag ->
                    _uiState.update { it.copy(recordingDiagnostics = diag) }
                }
            }
            launch {
                engine.lastError.collect { err ->
                    _uiState.update { it.copy(recordingError = err) }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    fun onCallAdded(call: Call, context: Context) {
        initDependencies(context)
        activeCall?.unregisterCallback(callCallback)
        activeCall = call
        autoRecordTriggeredForCurrentCall = false
        call.registerCallback(callCallback)

        val number = call.details?.handle?.schemeSpecificPart.orEmpty()
        val contactName = contactsRepo?.lookupContactNameSync(number)
        val isIncoming = call.state == Call.STATE_RINGING

        _uiState.value = ActiveCallUiState(
            callState = mapState(call.state),
            phoneNumber = number,
            callerName = contactName,
            isIncoming = isIncoming
        )

        handleStateChange(call, call.state)
    }

    fun onCallRemoved(call: Call) {
        if (activeCall === call) {
            call.unregisterCallback(callCallback)
            stopCallTimer()
            recorderEngine?.stopRecording()
            activeCall = null
            autoRecordTriggeredForCurrentCall = false
            _uiState.update {
                it.copy(
                    callState = ActiveCallState.DISCONNECTED,
                    isRecording = false
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    fun onAudioStateChanged(audioState: CallAudioState) {
        val currentRoute = when (audioState.route) {
            CallAudioState.ROUTE_SPEAKER -> AudioRoute.SPEAKER
            CallAudioState.ROUTE_BLUETOOTH -> AudioRoute.BLUETOOTH
            CallAudioState.ROUTE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
            else -> AudioRoute.EARPIECE
        }

        val mask = audioState.supportedRouteMask
        val routes = buildList {
            if (mask and CallAudioState.ROUTE_BLUETOOTH != 0) add(AudioRoute.BLUETOOTH)
            if (mask and CallAudioState.ROUTE_WIRED_HEADSET != 0) add(AudioRoute.WIRED_HEADSET)
            if (mask and CallAudioState.ROUTE_EARPIECE != 0) add(AudioRoute.EARPIECE)
            if (mask and CallAudioState.ROUTE_SPEAKER != 0) add(AudioRoute.SPEAKER)
        }.ifEmpty { listOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER) }

        _uiState.update {
            it.copy(
                isMuted = audioState.isMuted,
                isSpeakerOn = currentRoute == AudioRoute.SPEAKER,
                audioRoute = currentRoute,
                availableRoutes = routes
            )
        }
    }

    private fun handleStateChange(call: Call, state: Int) {
        val mapped = mapState(state)
        _uiState.update {
            it.copy(
                callState = mapped,
                isOnHold = mapped == ActiveCallState.HOLDING
            )
        }

        when (mapped) {
            ActiveCallState.ACTIVE -> {
                startCallTimer()
                maybeTriggerAutoRecord()
            }
            ActiveCallState.DISCONNECTED -> {
                stopCallTimer()
                recorderEngine?.stopRecording()
            }
            else -> Unit
        }
    }

    private fun maybeTriggerAutoRecord() {
        if (autoRecordTriggeredForCurrentCall) return
        val prefs = recordingPrefs ?: return
        val state = _uiState.value
        val isKnownContact = !state.callerName.isNullOrBlank()
        if (prefs.shouldAutoRecord(state.phoneNumber, isKnownContact)) {
            autoRecordTriggeredForCurrentCall = true
            recorderEngine?.startRecording(state.callerName, state.phoneNumber)
        }
    }

    fun answerCall() {
        activeCall?.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    @Suppress("DEPRECATION")
    fun rejectOrEndCall() {
        val call = activeCall ?: return
        if (call.state == Call.STATE_RINGING) {
            call.reject(false, null)
        } else {
            call.disconnect()
        }
    }

    fun toggleMute() {
        val newMuted = !_uiState.value.isMuted
        inCallService?.setMuted(newMuted)
        _uiState.update { it.copy(isMuted = newMuted) }
    }

    @Suppress("DEPRECATION")
    fun selectAudioRoute(route: AudioRoute) {
        val telecomRoute = when (route) {
            AudioRoute.SPEAKER -> CallAudioState.ROUTE_SPEAKER
            AudioRoute.BLUETOOTH -> CallAudioState.ROUTE_BLUETOOTH
            AudioRoute.WIRED_HEADSET -> CallAudioState.ROUTE_WIRED_HEADSET
            AudioRoute.EARPIECE -> CallAudioState.ROUTE_EARPIECE
        }
        inCallService?.setAudioRoute(telecomRoute)
        _uiState.update {
            it.copy(
                audioRoute = route,
                isSpeakerOn = route == AudioRoute.SPEAKER
            )
        }
    }

    fun toggleSpeaker() {
        val next = if (_uiState.value.isSpeakerOn) AudioRoute.EARPIECE else AudioRoute.SPEAKER
        selectAudioRoute(next)
    }

    fun toggleHold() {
        val call = activeCall ?: return
        if (_uiState.value.isOnHold) {
            call.unhold()
        } else {
            call.hold()
        }
    }

    fun toggleRecording() {
        val engine = recorderEngine ?: return
        if (engine.isRecording.value) {
            engine.stopRecording()
        } else {
            val state = _uiState.value
            engine.startRecording(state.callerName, state.phoneNumber)
        }
    }

    fun playDtmf(digit: Char) {
        activeCall?.playDtmfTone(digit)
        scope.launch {
            delay(180L)
            activeCall?.stopDtmfTone()
        }
    }

    private fun startCallTimer() {
        if (callTimerJob?.isActive == true) return
        callTimerJob = scope.launch {
            while (true) {
                delay(1000L)
                _uiState.update { it.copy(durationSeconds = it.durationSeconds + 1L) }
            }
        }
    }

    private fun stopCallTimer() {
        callTimerJob?.cancel()
        callTimerJob = null
    }

    @Suppress("DEPRECATION")
    private fun mapState(state: Int): ActiveCallState {
        return when (state) {
            Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW -> ActiveCallState.DIALING
            Call.STATE_RINGING -> ActiveCallState.RINGING
            Call.STATE_ACTIVE -> ActiveCallState.ACTIVE
            Call.STATE_HOLDING -> ActiveCallState.HOLDING
            Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> ActiveCallState.DISCONNECTED
            else -> ActiveCallState.IDLE
        }
    }
}
