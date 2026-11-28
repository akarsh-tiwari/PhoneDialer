package com.phonedialer.app.ui.screens

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.phonedialer.app.data.model.LiveRecordingDiagnostics
import com.phonedialer.app.data.model.RecordingItem
import com.phonedialer.app.recording.AudioFileAnalysis
import com.phonedialer.app.recording.AudioFileAnalyzer
import com.phonedialer.app.ui.components.formatDuration
import com.phonedialer.app.ui.theme.CallAcceptGreen
import com.phonedialer.app.ui.theme.RecordingRed
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingsScreen(
    recordings: List<RecordingItem>,
    isTestRecording: Boolean,
    testDiagnostics: LiveRecordingDiagnostics,
    testError: String?,
    onRunMicTest: () -> Unit,
    onBack: () -> Unit,
    onDelete: (File) -> Unit,
    onRename: (File, String) -> Unit
) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    var playingFilePath by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var useSpeakerForPlayback by remember { mutableStateOf(true) }
    var progressMs by remember { mutableFloatStateOf(0f) }
    var durationMs by remember { mutableFloatStateOf(1f) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var volumeMutedWarning by remember { mutableStateOf(false) }

    val mediaPlayer = remember { MediaPlayer() }
    var audioFocusRequest by remember { mutableStateOf<AudioFocusRequest?>(null) }

    // Decoded audio verification cache per file path
    val analyses = remember { mutableStateMapOf<String, AudioFileAnalysis>() }

    var renameTarget by remember { mutableStateOf<RecordingItem?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<RecordingItem?>(null) }

    fun abandonFocus() {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { req -> runCatching { am.abandonAudioFocusRequest(req) } }
            audioFocusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(null) }
        }
    }

    fun requestPlaybackAudioFocus(useSpeaker: Boolean) {
        val am = audioManager ?: return

        // Reset lingering call audio mode when no phone call is active
        if (am.mode != AudioManager.MODE_IN_CALL) {
            runCatching { am.mode = AudioManager.MODE_NORMAL }
        }

        val stream = if (useSpeaker) AudioManager.STREAM_MUSIC else AudioManager.STREAM_VOICE_CALL
        val currentVol = runCatching { am.getStreamVolume(stream) }.getOrDefault(1)
        volumeMutedWarning = currentVol == 0

        val attrs = AudioAttributes.Builder()
            .setUsage(if (useSpeaker) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { focus ->
                    if (focus == AudioManager.AUDIOFOCUS_LOSS || focus == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        runCatching { if (mediaPlayer.isPlaying) mediaPlayer.pause() }
                        isPlaying = false
                    }
                }
                .build()
            audioFocusRequest = req
            runCatching { am.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                am.requestAudioFocus(null, stream, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                if (mediaPlayer.isPlaying) mediaPlayer.stop()
                mediaPlayer.release()
            }
            abandonFocus()
        }
    }

    // Automatically inspect audio samples of recordings in the background
    LaunchedEffect(recordings) {
        recordings.forEach { item ->
            val key = "${item.file.absolutePath}_${item.file.length()}"
            if (!analyses.containsKey(key)) {
                analyses[key] = AudioFileAnalyzer.analyze(item.file)
            }
        }
    }

    LaunchedEffect(playingFilePath, isPlaying) {
        while (isPlaying && playingFilePath != null) {
            runCatching {
                progressMs = mediaPlayer.currentPosition.toFloat()
            }
            delay(200L)
        }
    }

    fun startFreshPlayback(item: RecordingItem, speaker: Boolean) {
        playbackError = null
        val file = item.file
        if (!file.exists() || file.length() == 0L) {
            playbackError = "Recording file is missing or empty."
            return
        }

        try {
            requestPlaybackAudioFocus(speaker)
            mediaPlayer.reset()
            val attrs = AudioAttributes.Builder()
                .setUsage(if (speaker) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            mediaPlayer.setAudioAttributes(attrs)
            mediaPlayer.setVolume(1.0f, 1.0f)

            FileInputStream(file).use { fis ->
                mediaPlayer.setDataSource(fis.fd)
            }

            mediaPlayer.setOnErrorListener { _, what, extra ->
                playbackError = "Playback error (code=$what, extra=$extra)"
                isPlaying = false
                true
            }
            mediaPlayer.setOnCompletionListener {
                isPlaying = false
                progressMs = 0f
                abandonFocus()
            }

            mediaPlayer.prepare()
            durationMs = mediaPlayer.duration.coerceAtLeast(1).toFloat()
            progressMs = 0f
            mediaPlayer.start()
            playingFilePath = file.absolutePath
            isPlaying = true
        } catch (e: Exception) {
            playbackError = "Could not play audio: ${e.message}"
            isPlaying = false
            abandonFocus()
        }
    }

    fun togglePlayback(item: RecordingItem) {
        val path = item.file.absolutePath
        if (playingFilePath == path) {
            if (isPlaying) {
                runCatching { mediaPlayer.pause() }
                isPlaying = false
                abandonFocus()
            } else {
                requestPlaybackAudioFocus(useSpeakerForPlayback)
                runCatching { mediaPlayer.start() }
                isPlaying = true
            }
        } else {
            startFreshPlayback(item, useSpeakerForPlayback)
        }
    }

    fun shareRecording(file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val mime = if (file.extension.equals("wav", true)) "audio/wav" else "audio/mp4"
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share recording"))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Call recordings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    // Speaker vs Earpiece playback toggle
                    IconButton(onClick = {
                        useSpeakerForPlayback = !useSpeakerForPlayback
                        val currentItem = recordings.firstOrNull { it.file.absolutePath == playingFilePath }
                        if (currentItem != null && isPlaying) {
                            startFreshPlayback(currentItem, useSpeakerForPlayback)
                        }
                    }) {
                        Icon(
                            imageVector = if (useSpeakerForPlayback) {
                                Icons.AutoMirrored.Filled.VolumeUp
                            } else {
                                Icons.Default.Hearing
                            },
                            contentDescription = if (useSpeakerForPlayback) "Speaker output" else "Earpiece output"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Mic Pipeline Diagnostic Test Banner
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Audio Pipeline Check",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (isTestRecording) {
                                    testDiagnostics.statusMessage ?: "Speak now to test mic capture…"
                                } else {
                                    "Record a 5s mic test clip to verify capture & speaker playback"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(onClick = onRunMicTest) {
                            Icon(
                                imageVector = if (isTestRecording) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = null,
                                tint = if (isTestRecording) RecordingRed else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isTestRecording) "Stop" else "Test 5s")
                        }
                    }

                    if (isTestRecording) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { testDiagnostics.levelNormalized.coerceIn(0.03f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = if (testDiagnostics.hasDetectedSignal) CallAcceptGreen else MaterialTheme.colorScheme.primary
                        )
                    }

                    testError?.let { err ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // Playback volume / error warnings
            if (volumeMutedWarning) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Media volume is 0 — press Volume Up on your phone to hear playback.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            playbackError?.let { err ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (recordings.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No call recordings yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Use \"Test 5s\" above or tap Record during a call",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(recordings, key = { it.file.absolutePath }) { item ->
                        val isThisSelected = playingFilePath == item.file.absolutePath
                        val isThisPlaying = isThisSelected && isPlaying
                        val analysisKey = "${item.file.absolutePath}_${item.file.length()}"
                        val analysis = analyses[analysisKey]

                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    FilledTonalIconButton(onClick = { togglePlayback(item) }) {
                                        Icon(
                                            imageVector = if (isThisPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = if (isThisPlaying) "Pause" else "Play"
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val subtitle = buildString {
                                            if (item.phoneNumber.isNotBlank()) {
                                                append(item.phoneNumber)
                                                append(" • ")
                                            }
                                            append(formatTimestamp(item.timestampMillis))
                                            append(" • ")
                                            append(formatDuration(item.durationMillis / 1000L))
                                            append(" • ")
                                            append("${(item.sizeBytes / 1024L).coerceAtLeast(1)} KB")
                                        }
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                // Real Decoded Audio Signal Verification Line
                                analysis?.let { info ->
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(start = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (info.hasAudioSignal) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                                            contentDescription = null,
                                            tint = if (info.hasAudioSignal) CallAcceptGreen else MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = info.summary,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (info.hasAudioSignal) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            }
                                        )
                                    }
                                }

                                if (isThisSelected) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Slider(
                                        value = progressMs.coerceIn(0f, durationMs),
                                        onValueChange = { newPos ->
                                            progressMs = newPos
                                            runCatching { mediaPlayer.seekTo(newPos.toInt()) }
                                        },
                                        valueRange = 0f..durationMs
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    IconButton(onClick = {
                                        renameTarget = item
                                        renameText = item.file.nameWithoutExtension
                                    }) {
                                        Icon(Icons.Default.Edit, contentDescription = "Rename")
                                    }
                                    IconButton(onClick = { shareRecording(item.file) }) {
                                        Icon(Icons.Default.Share, contentDescription = "Share")
                                    }
                                    IconButton(onClick = { deleteTarget = item }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename recording") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("File name") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (playingFilePath == target.file.absolutePath) {
                        runCatching { mediaPlayer.stop() }
                        playingFilePath = null
                        isPlaying = false
                        abandonFocus()
                    }
                    onRename(target.file, renameText)
                    renameTarget = null
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete recording?") },
            text = { Text("Delete \"${target.displayName}\" permanently?") },
            confirmButton = {
                TextButton(onClick = {
                    if (playingFilePath == target.file.absolutePath) {
                        runCatching { mediaPlayer.stop() }
                        playingFilePath = null
                        isPlaying = false
                        abandonFocus()
                    }
                    onDelete(target.file)
                    deleteTarget = null
                }) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

private fun formatTimestamp(ms: Long): String {
    return SimpleDateFormat("dd MMM, h:mm a", Locale.getDefault()).format(Date(ms))
}
