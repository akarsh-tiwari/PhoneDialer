package com.phonedialer.app.ui.incall

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.phonedialer.app.data.model.ActiveCallState
import com.phonedialer.app.data.model.AudioRoute
import com.phonedialer.app.telecom.CallManager
import com.phonedialer.app.ui.theme.PhoneDialerTheme
import kotlinx.coroutines.delay

class InCallActivity : ComponentActivity() {

    private var proximityWakeLock: PowerManager.WakeLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenFlags()
        initProximityWakeLock()
        enableEdgeToEdge()

        setContent {
            PhoneDialerTheme(darkTheme = true) {
                val state by CallManager.uiState.collectAsState()

                // Turn screen off via proximity sensor only when using earpiece during a call
                LaunchedEffect(state.callState, state.audioRoute) {
                    val shouldHoldProximity =
                        (state.callState == ActiveCallState.ACTIVE || state.callState == ActiveCallState.DIALING) &&
                            state.audioRoute == AudioRoute.EARPIECE
                    updateProximityLock(shouldHoldProximity)
                }

                LaunchedEffect(state.callState) {
                    if (state.callState == ActiveCallState.DISCONNECTED) {
                        updateProximityLock(false)
                        delay(1100L)
                        finish()
                    }
                }

                InCallScreen(
                    state = state,
                    onAnswer = { CallManager.answerCall() },
                    onEndOrReject = { CallManager.rejectOrEndCall() },
                    onToggleMute = { CallManager.toggleMute() },
                    onToggleSpeaker = { CallManager.toggleSpeaker() },
                    onSelectAudioRoute = { CallManager.selectAudioRoute(it) },
                    onToggleHold = { CallManager.toggleHold() },
                    onToggleRecord = { CallManager.toggleRecording() },
                    onDtmfDigit = { CallManager.playDtmf(it) }
                )
            }
        }
    }

    override fun onDestroy() {
        updateProximityLock(false)
        super.onDestroy()
    }

    private fun initProximityWakeLock() {
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        if (powerManager.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
            proximityWakeLock = powerManager.newWakeLock(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                "PhoneDialer:ProximityLock"
            )
        }
    }

    private fun updateProximityLock(acquire: Boolean) {
        val lock = proximityWakeLock ?: return
        runCatching {
            if (acquire && !lock.isHeld) {
                lock.acquire(60 * 60 * 1000L) // max 1 hour safety timeout
            } else if (!acquire && lock.isHeld) {
                lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
            }
        }
    }

    private fun configureLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(KeyguardManager::class.java)
            km?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
    }
}
