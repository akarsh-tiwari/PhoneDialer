package com.phonedialer.app.recording

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

data class AudioFileAnalysis(
    val hasAudioSignal: Boolean,
    val peakAmplitude: Int,
    val rmsDb: Double,
    val sampleRateHz: Int,
    val channelCount: Int,
    val mimeType: String,
    val totalSamplesAnalyzed: Long,
    val summary: String
)

/**
 * Decodes recorded audio files (.m4a / .wav / .3gp) to verify whether actual
 * non-zero PCM audio samples exist or whether the file contains digital silence.
 */
object AudioFileAnalyzer {

    suspend fun analyze(file: File): AudioFileAnalysis = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() <= 44L) {
            return@withContext AudioFileAnalysis(
                hasAudioSignal = false,
                peakAmplitude = 0,
                rmsDb = -96.0,
                sampleRateHz = 0,
                channelCount = 0,
                mimeType = "unknown",
                totalSamplesAnalyzed = 0L,
                summary = "File is empty or too small (${file.length()} bytes)"
            )
        }

        if (file.extension.equals("wav", ignoreCase = true)) {
            return@withContext analyzeWav(file)
        }

        analyzeWithMediaCodec(file)
    }

    private fun analyzeWav(file: File): AudioFileAnalysis {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(44)
                raf.readFully(header)
                val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                val channels = bb.getShort(22).toInt().coerceAtLeast(1)
                val sampleRate = bb.getInt(24).coerceAtLeast(8000)

                val buf = ByteArray(8192)
                var peak = 0
                var sumSquares = 0.0
                var count = 0L
                val maxSamples = sampleRate.toLong() * channels * 15 // inspect up to first 15s

                while (count < maxSamples) {
                    val read = raf.read(buf)
                    if (read <= 1) break
                    val shortCount = read / 2
                    val sb = ByteBuffer.wrap(buf, 0, shortCount * 2).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until shortCount) {
                        val s = sb.short.toInt()
                        val a = abs(s)
                        if (a > peak) peak = a
                        sumSquares += s.toDouble() * s.toDouble()
                        count++
                    }
                }
                buildResult(peak, sumSquares, count, sampleRate, channels, "audio/raw (WAV)")
            }
        } catch (e: Exception) {
            AudioFileAnalysis(
                hasAudioSignal = false,
                peakAmplitude = 0,
                rmsDb = -96.0,
                sampleRateHz = 0,
                channelCount = 0,
                mimeType = "audio/wav",
                totalSamplesAnalyzed = 0L,
                summary = "WAV inspection failed: ${e.message}"
            )
        }
    }

    private fun analyzeWithMediaCodec(file: File): AudioFileAnalysis {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(file.absolutePath)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = trackFormat
                    break
                }
            }

            if (audioTrackIndex == -1 || format == null) {
                return AudioFileAnalysis(
                    hasAudioSignal = false,
                    peakAmplitude = 0,
                    rmsDb = -96.0,
                    sampleRateHz = 0,
                    channelCount = 0,
                    mimeType = "none",
                    totalSamplesAnalyzed = 0L,
                    summary = "No audio track found in container"
                )
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: "audio/mp4a-latm"
            val sampleRate = runCatching { format.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(16000)
            val channels = runCatching { format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(1)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            var peak = 0
            var sumSquares = 0.0
            var sampleCount = 0L
            val maxSamplesToScan = sampleRate.toLong() * channels * 15 // inspect up to 15 seconds

            while (!sawOutputEos && sampleCount < maxSamplesToScan) {
                if (!sawInputEos) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inputBuffer = codec.getInputBuffer(inIdx)
                        if (inputBuffer != null) {
                            val size = extractor.readSampleData(inputBuffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        val shortBuf = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        while (shortBuf.hasRemaining()) {
                            val s = shortBuf.get().toInt()
                            val a = abs(s)
                            if (a > peak) peak = a
                            sumSquares += s.toDouble() * s.toDouble()
                            sampleCount++
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        sawOutputEos = true
                    }
                }
            }

            buildResult(peak, sumSquares, sampleCount, sampleRate, channels, mime)
        } catch (e: Exception) {
            AudioFileAnalysis(
                hasAudioSignal = false,
                peakAmplitude = 0,
                rmsDb = -96.0,
                sampleRateHz = 0,
                channelCount = 0,
                mimeType = "error",
                totalSamplesAnalyzed = 0L,
                summary = "Decode check failed: ${e.message}"
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun buildResult(
        peak: Int,
        sumSquares: Double,
        sampleCount: Long,
        sampleRate: Int,
        channels: Int,
        mime: String
    ): AudioFileAnalysis {
        if (sampleCount == 0L) {
            return AudioFileAnalysis(
                hasAudioSignal = false,
                peakAmplitude = 0,
                rmsDb = -96.0,
                sampleRateHz = sampleRate,
                channelCount = channels,
                mimeType = mime,
                totalSamplesAnalyzed = 0L,
                summary = "No decoded audio samples (0 frames)"
            )
        }

        val rms = sqrt(sumSquares / sampleCount.toDouble())
        val rmsDb = if (rms > 1.0) 20.0 * log10(rms / 32767.0) else -96.0
        val hasSignal = peak >= 80 // above pure digital noise floor / zeroed buffers
        val chLabel = if (channels == 1) "Mono" else "${channels}ch"
        val srKhz = String.format("%.1f kHz", sampleRate / 1000.0)

        val summary = if (hasSignal) {
            "Audio verified • Peak ${((peak * 100) / 32767)}% (${rmsDb.toInt()} dB) • $srKhz $chLabel"
        } else {
            "Silent recording (0% signal / peak=$peak) • OS silenced mic or no audio captured ($srKhz $chLabel)"
        }

        return AudioFileAnalysis(
            hasAudioSignal = hasSignal,
            peakAmplitude = peak,
            rmsDb = rmsDb,
            sampleRateHz = sampleRate,
            channelCount = channels,
            mimeType = mime,
            totalSamplesAnalyzed = sampleCount,
            summary = summary
        )
    }
}
