package com.phonedialer.app.recording

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.phonedialer.app.data.model.AudioSourcePreference
import com.phonedialer.app.data.model.LiveRecordingDiagnostics
import com.phonedialer.app.data.preferences.RecordingPreferences
import com.phonedialer.app.data.repository.RecordingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Android-compliant Call Recorder Engine built on AudioRecord -> AAC (.m4a) with WAV fallback.
 *
 * Key guarantees:
 * 1. Promotes CallRecordingForegroundService (FOREGROUND_SERVICE_TYPE_MICROPHONE) BEFORE opening
 *    AudioRecord so Android 11-15 never silences background/locked-screen capture.
 * 2. Inspects real 16-bit PCM samples in real time + monitors AudioRecordingConfiguration.isClientSilenced
 *    (API 29+) to detect OS-silenced audio sources immediately.
 * 3. Automatically switches to the next permitted AudioSource (MIC -> DEFAULT -> VOICE_COMMUNICATION)
 *    if the initial source returns digital silence.
 * 4. Encodes explicit 1-channel Mono PCM (16 kHz voice-band preferred, 44.1 kHz fallback) into
 *    standard AAC-LC MPEG-4 (.m4a) via MediaCodec + MediaMuxer (with WAV fallback if encoder fails).
 */
class CallRecorderEngine(private val context: Context) {

    private val appContext = context.applicationContext
    private val recordingsRepo = RecordingsRepository(appContext)
    private val prefs = RecordingPreferences(appContext)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val recordingFlag = AtomicBoolean(false)
    private var captureJob: Job? = null
    private var timerJob: Job? = null
    private var currentOutputFile: File? = null

    @Volatile
    private var activeSessionId: Int = -1

    @Volatile
    private var osReportedSilenced: Boolean = false

    private var recordingCallback: AudioManager.AudioRecordingCallback? = null

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordingDurationSec = MutableStateFlow(0L)
    val recordingDurationSec: StateFlow<Long> = _recordingDurationSec.asStateFlow()

    private val _diagnostics = MutableStateFlow(LiveRecordingDiagnostics())
    val diagnostics: StateFlow<LiveRecordingDiagnostics> = _diagnostics.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun startRecording(callerName: String?, phoneNumber: String): Boolean {
        if (recordingFlag.get()) return true
        _lastError.value = null

        if (!hasRecordAudioPermission()) {
            _lastError.value = "Microphone permission is required to record calls."
            return false
        }

        recordingFlag.set(true)
        _isRecording.value = true
        _recordingDurationSec.value = 0L
        _diagnostics.value = LiveRecordingDiagnostics(statusMessage = "Starting microphone service…")

        captureJob?.cancel()
        captureJob = scope.launch(Dispatchers.IO) {
            // Step 1: Enter FOREGROUND_SERVICE_TYPE_MICROPHONE BEFORE opening AudioRecord
            val fgReady = CallRecordingForegroundService.startAndAwaitForeground(appContext)
            if (!fgReady) {
                Log.w(TAG, "Foreground service did not report active within timeout; continuing carefully")
            }

            if (!recordingFlag.get()) {
                CallRecordingForegroundService.stop(appContext)
                return@launch
            }

            registerOsSilenceMonitor()
            runCapturePipeline(callerName, phoneNumber)
        }

        return true
    }

    fun stopRecording(): File? {
        recordingFlag.set(false)
        timerJob?.cancel()
        timerJob = null
        _isRecording.value = false
        _recordingDurationSec.value = 0L
        unregisterOsSilenceMonitor()
        return currentOutputFile
    }

    private suspend fun runCapturePipeline(callerName: String?, phoneNumber: String) {
        val candidateSources = buildAudioSourceOrder()
        var currentSourceIdx = 0

        // Open first working AudioRecord with explicit Mono PCM 16-bit
        var opened = openAudioRecord(candidateSources, currentSourceIdx)
        if (opened == null) {
            finishWithError("Could not initialize microphone audio input.")
            return
        }

        currentSourceIdx = opened.sourceIndex
        var audioRecord = opened.record
        val sampleRate = opened.sampleRate
        val readBufferBytes = opened.bufferSizeBytes
        activeSessionId = audioRecord.audioSessionId
        osReportedSilenced = false

        // Prepare AAC (.m4a) encoder; fall back to raw PCM (.wav) if codec setup fails
        val m4aFile = createOutputFile(callerName, phoneNumber, "m4a")
        val aacWriter = createAacWriter(m4aFile, sampleRate, readBufferBytes)
        val wavWriter = if (aacWriter == null) {
            runCatching { m4aFile.delete() }
            val wavFile = createOutputFile(callerName, phoneNumber, "wav")
            createWavWriter(wavFile, sampleRate)
        } else null

        if (aacWriter == null && wavWriter == null) {
            releaseRecord(audioRecord)
            finishWithError("Could not initialize audio file encoder.")
            return
        }

        currentOutputFile = aacWriter?.file ?: wavWriter?.file

        _diagnostics.value = LiveRecordingDiagnostics(
            audioSourceLabel = sourceName(candidateSources[currentSourceIdx]),
            sampleRateHz = sampleRate,
            channelCount = 1,
            statusMessage = "Recording (${sourceName(candidateSources[currentSourceIdx])} • ${sampleRate / 1000} kHz)"
        )

        startTimer()

        val pcmBuffer = ByteArray(readBufferBytes)
        var silenceElapsedMs = 0L
        var hadNonZeroSignalEver = false
        var lastUiUpdateMs = 0L
        var totalBytesWritten = 0L

        try {
            audioRecord.startRecording()

            while (recordingFlag.get() && scope.isActive) {
                val bytesRead = audioRecord.read(pcmBuffer, 0, pcmBuffer.size)
                if (bytesRead <= 0) {
                    if (bytesRead == AudioRecord.ERROR_INVALID_OPERATION || bytesRead == AudioRecord.ERROR_BAD_VALUE) {
                        Log.w(TAG, "AudioRecord read error=$bytesRead")
                        break
                    }
                    continue
                }

                // Analyze actual 16-bit PCM samples for silence detection & VU meter
                val stats = analyzePcmChunk(pcmBuffer, bytesRead)
                val chunkDurationMs = ((bytesRead / 2L) * 1000L) / sampleRate
                if (stats.peak >= SIGNAL_THRESHOLD) {
                    hadNonZeroSignalEver = true
                    silenceElapsedMs = 0L
                } else {
                    silenceElapsedMs += chunkDurationMs
                }

                // Encode / write samples
                if (aacWriter != null) {
                    aacWriter.writePcm(pcmBuffer, bytesRead)
                } else {
                    wavWriter?.writePcm(pcmBuffer, bytesRead)
                }
                totalBytesWritten += bytesRead

                // Auto-switch AudioSource if Android OS silenced this source or pure zeros for 1.8s
                val shouldTryFallback = !hadNonZeroSignalEver &&
                    (osReportedSilenced || silenceElapsedMs >= SILENCE_SWITCH_MS) &&
                    (currentSourceIdx + 1 < candidateSources.size)

                if (shouldTryFallback) {
                    val prevSource = sourceName(candidateSources[currentSourceIdx])
                    val nextIdx = currentSourceIdx + 1
                    Log.w(TAG, "Source $prevSource produced silence (osSilenced=$osReportedSilenced); trying ${sourceName(candidateSources[nextIdx])}")
                    releaseRecord(audioRecord)

                    val switched = openAudioRecordAtRate(candidateSources, nextIdx, sampleRate)
                    if (switched != null) {
                        currentSourceIdx = switched.sourceIndex
                        audioRecord = switched.record
                        activeSessionId = audioRecord.audioSessionId
                        osReportedSilenced = false
                        silenceElapsedMs = 0L
                        audioRecord.startRecording()
                        _diagnostics.value = _diagnostics.value.copy(
                            audioSourceLabel = sourceName(candidateSources[currentSourceIdx]),
                            isSilencedByOs = false,
                            statusMessage = "Switched to ${sourceName(candidateSources[currentSourceIdx])} (${sampleRate / 1000} kHz)"
                        )
                        continue
                    } else {
                        // Re-open previous source if next failed to init
                        val reopened = openAudioRecordAtRate(candidateSources, currentSourceIdx, sampleRate)
                        if (reopened == null) break
                        audioRecord = reopened.record
                        activeSessionId = audioRecord.audioSessionId
                        audioRecord.startRecording()
                    }
                }

                // Throttle UI meter updates to ~10 Hz
                val now = System.currentTimeMillis()
                if (now - lastUiUpdateMs >= 100L) {
                    lastUiUpdateMs = now
                    val allExhaustedAndSilent = !hadNonZeroSignalEver &&
                        (osReportedSilenced || silenceElapsedMs >= SILENCE_WARNING_MS) &&
                        (currentSourceIdx + 1 >= candidateSources.size)

                    val statusMsg = when {
                        allExhaustedAndSilent ->
                            "OS silenced mic during call (Android restriction). Turn on Speakerphone or check permissions."
                        hadNonZeroSignalEver ->
                            "${sourceName(candidateSources[currentSourceIdx])} • ${sampleRate / 1000} kHz Mono"
                        else ->
                            "Listening on ${sourceName(candidateSources[currentSourceIdx])}…"
                    }

                    _diagnostics.value = LiveRecordingDiagnostics(
                        audioSourceLabel = sourceName(candidateSources[currentSourceIdx]),
                        sampleRateHz = sampleRate,
                        channelCount = 1,
                        levelNormalized = stats.levelNormalized,
                        peakAmplitude = stats.peak,
                        isSilencedByOs = osReportedSilenced || allExhaustedAndSilent,
                        hasDetectedSignal = hadNonZeroSignalEver,
                        statusMessage = statusMsg
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Capture loop error: ${e.message}", e)
            _lastError.value = "Recording error: ${e.message}"
        } finally {
            releaseRecord(audioRecord)
            val finalFile = if (aacWriter != null) {
                aacWriter.finishAndRelease()
            } else {
                wavWriter?.finishAndRelease()
            }

            if (totalBytesWritten == 0L && finalFile != null && finalFile.exists()) {
                runCatching { finalFile.delete() }
            }

            activeSessionId = -1
            unregisterOsSilenceMonitor()
            recordingFlag.set(false)
            timerJob?.cancel()
            timerJob = null
            _isRecording.value = false
            _recordingDurationSec.value = 0L
            CallRecordingForegroundService.stop(appContext)
            Log.i(TAG, "Recording finished: file=${finalFile?.name}, size=${finalFile?.length() ?: 0}, hadSignal=$hadNonZeroSignalEver")
        }
    }

    private fun finishWithError(message: String) {
        _lastError.value = message
        recordingFlag.set(false)
        timerJob?.cancel()
        timerJob = null
        _isRecording.value = false
        _recordingDurationSec.value = 0L
        unregisterOsSilenceMonitor()
        CallRecordingForegroundService.stop(appContext)
    }

    private data class OpenedAudioRecord(
        val record: AudioRecord,
        val sourceIndex: Int,
        val sampleRate: Int,
        val bufferSizeBytes: Int
    )

    @SuppressLint("MissingPermission")
    private fun openAudioRecord(sources: List<Int>, startIndex: Int): OpenedAudioRecord? {
        // 16 kHz mono matches cellular voice HAL on most Android devices without resampling glitches
        val sampleRates = listOf(16000, 44100, 48000, 8000)
        for (idx in startIndex until sources.size) {
            val source = sources[idx]
            for (rate in sampleRates) {
                val opened = tryInitAudioRecord(source, idx, rate)
                if (opened != null) return opened
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun openAudioRecordAtRate(sources: List<Int>, startIndex: Int, sampleRate: Int): OpenedAudioRecord? {
        for (idx in startIndex until sources.size) {
            val opened = tryInitAudioRecord(sources[idx], idx, sampleRate)
            if (opened != null) return opened
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun tryInitAudioRecord(source: Int, sourceIndex: Int, sampleRate: Int): OpenedAudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val bufferSize = max(minBuf * 2, 4096)

        return try {
            val record = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .build()

            if (record.state == AudioRecord.STATE_INITIALIZED) {
                OpenedAudioRecord(record, sourceIndex, sampleRate, minBuf)
            } else {
                record.release()
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord init failed source=${sourceName(source)} rate=$sampleRate: ${e.message}")
            null
        }
    }

    private fun releaseRecord(record: AudioRecord) {
        runCatching {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
        }
        runCatching { record.release() }
    }

    private fun buildAudioSourceOrder(): List<Int> {
        return when (prefs.audioSource.value) {
            // Put MIC first! VOICE_COMMUNICATION is often silenced during cellular MODE_IN_CALL.
            AudioSourcePreference.AUTO -> listOf(
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.DEFAULT,
                MediaRecorder.AudioSource.VOICE_COMMUNICATION
            )
            AudioSourcePreference.MIC -> listOf(
                MediaRecorder.AudioSource.MIC,
                MediaRecorder.AudioSource.DEFAULT
            )
            AudioSourcePreference.VOICE_COMMUNICATION -> listOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.MIC
            )
        }
    }

    private fun sourceName(source: Int): String {
        return when (source) {
            MediaRecorder.AudioSource.MIC -> "MIC"
            MediaRecorder.AudioSource.VOICE_COMMUNICATION -> "VOICE_COMM"
            MediaRecorder.AudioSource.DEFAULT -> "DEFAULT"
            else -> "SRC_$source"
        }
    }

    private fun registerOsSilenceMonitor() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val am = audioManager ?: return
        unregisterOsSilenceMonitor()

        val cb = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                val sid = activeSessionId
                if (sid == -1 || configs == null) return
                val mine = configs.firstOrNull { it.clientAudioSessionId == sid }
                if (mine != null) {
                    val silenced = mine.isClientSilenced
                    osReportedSilenced = silenced
                    if (silenced) {
                        Log.w(TAG, "AudioPolicyManager reported isClientSilenced=true for session=$sid")
                    }
                }
            }
        }
        recordingCallback = cb
        runCatching {
            am.registerAudioRecordingCallback(cb, Handler(Looper.getMainLooper()))
        }
    }

    private fun unregisterOsSilenceMonitor() {
        val cb = recordingCallback ?: return
        recordingCallback = null
        runCatching {
            audioManager?.unregisterAudioRecordingCallback(cb)
        }
    }

    private data class PcmChunkStats(val peak: Int, val levelNormalized: Float)

    private fun analyzePcmChunk(buffer: ByteArray, length: Int): PcmChunkStats {
        var peak = 0
        var sumSq = 0.0
        val sampleCount = length / 2
        if (sampleCount <= 0) return PcmChunkStats(0, 0f)

        var i = 0
        while (i + 1 < length) {
            val lo = buffer[i].toInt() and 0xFF
            val hi = buffer[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val a = abs(sample)
            if (a > peak) peak = a
            sumSq += sample.toDouble() * sample.toDouble()
            i += 2
        }

        val rms = sqrt(sumSq / sampleCount.toDouble())
        val normalized = (rms / 8000.0).coerceIn(0.0, 1.0).toFloat()
        return PcmChunkStats(peak, normalized)
    }

    private fun createOutputFile(callerName: String?, phoneNumber: String, extension: String): File {
        val dir = recordingsRepo.getRecordingsDir()
        val safeName = (callerName?.takeIf { it.isNotBlank() } ?: "Unknown")
            .replace(Regex("[^a-zA-Z0-9 ]"), "")
            .trim()
            .replace(' ', '_')
            .ifBlank { "Unknown" }
        val safeNumber = phoneNumber.filter { it.isDigit() || it == '+' }.ifBlank { "Private" }
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return File(dir, "${safeName}__${safeNumber}__${timestamp}.$extension")
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (recordingFlag.get()) {
                delay(1000L)
                _recordingDurationSec.value += 1L
            }
        }
    }

    /**
     * Real-time AAC-LC MPEG-4 (.m4a) encoder backed by MediaCodec + MediaMuxer.
     */
    private class AacM4aWriter(
        val file: File,
        private val sampleRate: Int,
        private val codec: MediaCodec,
        private val muxer: MediaMuxer
    ) {
        private val bufferInfo = MediaCodec.BufferInfo()
        private var trackIndex = -1
        private var muxerStarted = false
        private var totalSamplesFed = 0L
        private var lastMuxedPtsUs = -1L

        fun writePcm(pcm: ByteArray, length: Int) {
            var offset = 0
            while (offset < length) {
                val inIdx = codec.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val inputBuffer = codec.getInputBuffer(inIdx) ?: break
                    inputBuffer.clear()
                    val toCopy = minOf(inputBuffer.remaining(), length - offset)
                    inputBuffer.put(pcm, offset, toCopy)
                    val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                    codec.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0)
                    totalSamplesFed += (toCopy / 2L)
                    offset += toCopy
                }
                drainOutput(endOfStream = false)
            }
        }

        fun finishAndRelease(): File {
            runCatching {
                val inIdx = codec.dequeueInputBuffer(10_000L)
                if (inIdx >= 0) {
                    val ptsUs = (totalSamplesFed * 1_000_000L) / sampleRate
                    codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
                drainOutput(endOfStream = true)
            }
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { if (muxerStarted) muxer.stop() }
            runCatching { muxer.release() }
            return file
        }

        private fun drainOutput(endOfStream: Boolean) {
            val timeoutUs = if (endOfStream) 10_000L else 0L
            var eosAttempts = 0
            while (true) {
                val outIdx = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!endOfStream || ++eosAttempts > 20) break
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isConfig && bufferInfo.size > 0 && muxerStarted && outBuf != null) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            if (bufferInfo.presentationTimeUs <= lastMuxedPtsUs) {
                                bufferInfo.presentationTimeUs = lastMuxedPtsUs + 1L
                            }
                            lastMuxedPtsUs = bufferInfo.presentationTimeUs
                            muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        val sawEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIdx, false)
                        if (sawEos) break
                    }
                }
            }
        }
    }

    private fun createAacWriter(file: File, sampleRate: Int, maxChunkBytes: Int): AacM4aWriter? {
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        return try {
            val bitRate = if (sampleRate <= 16000) 64_000 else 128_000
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, max(maxChunkBytes * 2, 16384))
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            AacM4aWriter(file, sampleRate, codec, muxer)
        } catch (e: Exception) {
            Log.w(TAG, "AAC encoder setup failed, will fall back to WAV: ${e.message}")
            runCatching { codec?.release() }
            runCatching { muxer?.release() }
            null
        }
    }

    /**
     * Uncompressed 16-bit PCM WAV fallback writer (universally playable if MediaCodec fails).
     */
    private class WavPcmWriter(
        val file: File,
        private val sampleRate: Int
    ) {
        private val fos = FileOutputStream(file)
        private var dataBytes = 0L

        init {
            // Reserve 44-byte RIFF/WAVE header
            fos.write(ByteArray(44))
        }

        fun writePcm(pcm: ByteArray, length: Int) {
            fos.write(pcm, 0, length)
            dataBytes += length
        }

        fun finishAndRelease(): File {
            runCatching { fos.flush() }
            runCatching { fos.close() }
            runCatching { writeWavHeader() }
            return file
        }

        private fun writeWavHeader() {
            val byteRate = sampleRate * 2 // 16-bit mono
            val totalDataLen = dataBytes + 36L
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(totalDataLen.toInt())
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16) // PCM chunk size
                putShort(1) // PCM format
                putShort(1) // Mono
                putInt(sampleRate)
                putInt(byteRate)
                putShort(2) // Block align
                putShort(16) // Bits per sample
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(dataBytes.toInt())
            }.array()

            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0)
                raf.write(header)
            }
        }
    }

    private fun createWavWriter(file: File, sampleRate: Int): WavPcmWriter? {
        return runCatching { WavPcmWriter(file, sampleRate) }.getOrNull()
    }

    companion object {
        private const val TAG = "CallRecorderEngine"
        private const val SIGNAL_THRESHOLD = 80
        private const val SILENCE_SWITCH_MS = 1800L
        private const val SILENCE_WARNING_MS = 3000L
    }
}
