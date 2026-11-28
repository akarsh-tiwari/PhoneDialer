package com.phonedialer.app.ui.incall

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonedialer.app.data.model.ActiveCallState
import com.phonedialer.app.data.model.ActiveCallUiState
import com.phonedialer.app.data.model.AudioRoute
import com.phonedialer.app.ui.components.ContactAvatar
import com.phonedialer.app.ui.components.formatDuration
import com.phonedialer.app.ui.theme.CallAcceptGreen
import com.phonedialer.app.ui.theme.CallEndRed
import com.phonedialer.app.ui.theme.RecordingRed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InCallScreen(
    state: ActiveCallUiState,
    onAnswer: () -> Unit,
    onEndOrReject: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onSelectAudioRoute: (AudioRoute) -> Unit,
    onToggleHold: () -> Unit,
    onToggleRecord: () -> Unit,
    onDtmfDigit: (Char) -> Unit
) {
    var showKeypad by remember { mutableStateOf(false) }
    var dtmfInput by remember { mutableStateOf("") }
    var showAudioRouteSheet by remember { mutableStateOf(false) }

    val pulseTransition = rememberInfiniteTransition(label = "incoming_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF141B29),
            Color(0xFF0E131D),
            Color(0xFF0B0E14)
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        // Caller Avatar with pulsing halo during incoming call
        Box(contentAlignment = Alignment.Center) {
            if (state.callState == ActiveCallState.RINGING) {
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .scale(pulseScale)
                        .clip(CircleShape)
                        .background(CallAcceptGreen.copy(alpha = 0.22f))
                )
            }
            ContactAvatar(name = state.displayName, size = 96.dp)
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Caller Name
        Text(
            text = state.displayName,
            fontSize = 30.sp,
            fontWeight = FontWeight.Normal,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )

        if (!state.callerName.isNullOrBlank() && state.phoneNumber.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = state.phoneNumber,
                fontSize = 16.sp,
                color = Color(0xFFBDC1C6)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Call Status / Timer
        val statusText = when (state.callState) {
            ActiveCallState.DIALING -> "Calling…"
            ActiveCallState.RINGING -> "Incoming call"
            ActiveCallState.ACTIVE -> formatDuration(state.durationSeconds)
            ActiveCallState.HOLDING -> "On hold • ${formatDuration(state.durationSeconds)}"
            ActiveCallState.DISCONNECTED -> "Call ended"
            ActiveCallState.IDLE -> ""
        }
        Text(
            text = statusText,
            fontSize = 16.sp,
            color = Color(0xFF9AA0A6)
        )

        // Visible Recording Status Badge + Live Audio Level Meter & Diagnostics
        AnimatedVisibility(visible = state.isRecording) {
            val diag = state.recordingDiagnostics
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = 12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (diag.isSilencedByOs) {
                        Color(0xFFE37400).copy(alpha = 0.25f)
                    } else {
                        RecordingRed.copy(alpha = 0.22f)
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.FiberManualRecord,
                            contentDescription = null,
                            tint = if (diag.isSilencedByOs) Color(0xFFFFB74D) else RecordingRed,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Recording ${formatDuration(state.recordingDurationSeconds)}",
                            color = Color(0xFFFFCDD2),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        LinearProgressIndicator(
                            progress = { diag.levelNormalized.coerceIn(0.03f, 1f) },
                            modifier = Modifier
                                .width(44.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = if (diag.hasDetectedSignal) CallAcceptGreen else Color(0xFFFFB74D),
                            trackColor = Color.White.copy(alpha = 0.18f)
                        )
                    }
                }

                diag.statusMessage?.let { msg ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = msg,
                        color = if (diag.isSilencedByOs) Color(0xFFFFCC80) else Color(0xFF9AA0A6),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }

                if (!state.isSpeakerOn && !diag.isSilencedByOs) {
                    Text(
                        text = "Tip: Turn on Speaker to capture both voices clearly",
                        color = Color(0xFF8AB4F8),
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        state.recordingError?.let { err ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = err,
                color = Color(0xFFFFAB91),
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        // Optional In-Call DTMF Keypad
        if (showKeypad && state.callState != ActiveCallState.RINGING) {
            if (dtmfInput.isNotEmpty()) {
                Text(
                    text = dtmfInput,
                    color = Color.White,
                    fontSize = 24.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }
            InCallDtmfPad(
                onDigitClick = { digit ->
                    dtmfInput += digit
                    onDtmfDigit(digit)
                }
            )
            Spacer(modifier = Modifier.height(20.dp))
        }

        // Bottom Controls
        if (state.callState == ActiveCallState.RINGING) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 36.dp, start = 24.dp, end = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(CallEndRed)
                            .clickable(onClick = onEndOrReject),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "Decline",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Decline", color = Color(0xFFBDC1C6), fontSize = 14.sp)
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(CallAcceptGreen)
                            .clickable(onClick = onAnswer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Call,
                            contentDescription = "Answer",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Answer", color = Color(0xFFBDC1C6), fontSize = 14.sp)
                }
            }
        } else {
            val hasMultipleAudioRoutes = state.availableRoutes.size > 2
            val audioIcon = when (state.audioRoute) {
                AudioRoute.BLUETOOTH -> Icons.Default.BluetoothAudio
                AudioRoute.WIRED_HEADSET -> Icons.Default.Headset
                AudioRoute.SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp
                AudioRoute.EARPIECE -> Icons.AutoMirrored.Outlined.VolumeUp
            }
            val audioLabel = if (hasMultipleAudioRoutes) state.audioRoute.label else "Speaker"
            val audioActive = state.audioRoute != AudioRoute.EARPIECE

            Surface(
                shape = RoundedCornerShape(32.dp),
                color = Color(0xFF1D2433),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(vertical = 22.dp, horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        InCallActionButton(
                            icon = Icons.Default.Dialpad,
                            label = "Keypad",
                            active = showKeypad,
                            onClick = { showKeypad = !showKeypad }
                        )
                        InCallActionButton(
                            icon = if (state.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            label = "Mute",
                            active = state.isMuted,
                            onClick = onToggleMute
                        )
                        InCallActionButton(
                            icon = audioIcon,
                            label = audioLabel,
                            active = audioActive,
                            onClick = {
                                if (hasMultipleAudioRoutes) {
                                    showAudioRouteSheet = true
                                } else {
                                    onToggleSpeaker()
                                }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        InCallActionButton(
                            icon = if (state.isOnHold) Icons.Default.PlayArrow else Icons.Default.Pause,
                            label = if (state.isOnHold) "Resume" else "Hold",
                            active = state.isOnHold,
                            onClick = onToggleHold
                        )
                        InCallActionButton(
                            icon = if (state.isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                            label = if (state.isRecording) "Stop rec" else "Record",
                            active = state.isRecording,
                            activeContainerColor = RecordingRed,
                            activeIconTint = Color.White,
                            onClick = onToggleRecord
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(CallEndRed)
                    .clickable(onClick = onEndOrReject),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CallEnd,
                    contentDescription = "End Call",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showAudioRouteSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAudioRouteSheet = false },
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Audio output",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                state.availableRoutes.forEach { route ->
                    val icon = when (route) {
                        AudioRoute.BLUETOOTH -> Icons.Default.BluetoothAudio
                        AudioRoute.WIRED_HEADSET -> Icons.Default.Headset
                        AudioRoute.SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp
                        AudioRoute.EARPIECE -> Icons.Default.PhoneInTalk
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                onSelectAudioRoute(route)
                                showAudioRouteSheet = false
                            }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(icon, contentDescription = null)
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = route.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.audioRoute == route) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun InCallActionButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeContainerColor: Color = Color.White,
    activeIconTint: Color = Color(0xFF141B29),
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(84.dp)
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(if (active) activeContainerColor else Color(0xFF2D3548))
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) activeIconTint else Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = Color(0xFFDADCE0),
            maxLines = 1
        )
    }
}

@Composable
private fun InCallDtmfPad(onDigitClick: (Char) -> Unit) {
    val rows = listOf(
        listOf('1', '2', '3'),
        listOf('4', '5', '6'),
        listOf('7', '8', '9'),
        listOf('*', '0', '#')
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        rows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                row.forEach { digit ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(25.dp))
                            .background(Color(0xFF263042))
                            .clickable { onDigitClick(digit) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = digit.toString(),
                            color = Color.White,
                            fontSize = 22.sp,
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                }
            }
        }
    }
}
