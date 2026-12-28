package com.example

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Sample payload emitted by [SoundMeterEngine] on each processed audio buffer.
 */
data class SplSampleFrame(
    val smoothedDb: Double,
    val rawDb: Double,
    val peakDb: Double,
    val weightingMode: WeightingMode,
)

/**
 * Real-time PCM audio capture and SPL calculation engine using [AudioRecord]
 * (16-bit PCM, Mono, 44100 Hz) with IEC 61672-1 cascaded biquad weighting filters.
 *
 * Delay states inside the A- and C-weighting filters are preserved across consecutive
 * buffers and reset whenever weighting mode changes or the user presses Reset.
 */
class SoundMeterEngine(
    private val sampleRateHz: Int = FrequencyWeightingFilters.DEFAULT_SAMPLE_RATE_HZ,
) {
    companion object {
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT

        // Acoustic reference mapping normalized full-scale (0 dBFS = 1.0) to approximate dB SPL.
        // 94.0 dB SPL = 1 Pa (standard acoustic calibrator reference level).
        const val REFERENCE_SPL_DB = 94.0

        const val MIN_DB = 0.0
        const val MAX_DB = 140.0

        // Exponential smoothing factor (~125 ms fast meter response with smooth visual damping)
        private const val SMOOTHING_ALPHA = 0.24
        private const val EPSILON_AMPLITUDE = 1e-7
        private const val PCM_16_MAX = 32768.0
    }

    private val aWeightingFilter = FrequencyWeightingFilters.createAWeightingFilter(sampleRateHz.toDouble())
    private val cWeightingFilter = FrequencyWeightingFilters.createCWeightingFilter(sampleRateHz.toDouble())

    @Volatile
    private var activeWeightingMode: WeightingMode = WeightingMode.DBA

    @Volatile
    private var pendingFilterReset: Boolean = false

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var isCapturing: Boolean = false

    private var smoothedDb: Double = 0.0
    private var hasInitialReading: Boolean = false

    fun requestFilterReset() {
        pendingFilterReset = true
    }

    /**
     * Runs a blocking real-time capture loop intended for `Dispatchers.IO`.
     * Releases [AudioRecord] reliably when cancelled or stopped.
     */
    @SuppressLint("MissingPermission")
    suspend fun captureLoop(
        weightingModeProvider: () -> WeightingMode,
        calibrationOffsetProvider: () -> Double,
        onFrame: (SplSampleFrame) -> Unit,
        onError: (String) -> Unit,
    ) {
        val minBufferBytes = AudioRecord.getMinBufferSize(sampleRateHz, CHANNEL_CONFIG, AUDIO_FORMAT)
        if (minBufferBytes <= 0) {
            onError("Unable to initialize microphone buffer on this device.")
            return
        }

        // Target ~50 ms frames (~2205 samples at 44100 Hz) for smooth real-time updates.
        val desiredBufferSamples = (sampleRateHz / 20).coerceAtLeast(minBufferBytes / 2)
        val bufferSizeBytes = maxOf(minBufferBytes * 2, desiredBufferSamples * 2)
        val readBuffer = ShortArray(desiredBufferSamples)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRateHz,
                CHANNEL_CONFIG,
                AUDIO_FORMAT,
                bufferSizeBytes,
            )
        } catch (e: IllegalArgumentException) {
            onError("Microphone initialization failed: ${e.message ?: "unsupported config"}")
            return
        } catch (_: SecurityException) {
            onError("Microphone permission is required to measure sound levels.")
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onError("Microphone hardware is unavailable or in use by another app.")
            return
        }

        audioRecord = recorder
        resetInternalFilters()
        isCapturing = true

        try {
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                onError("Could not start audio recording.")
                return
            }

            while (currentCoroutineContext().isActive && isCapturing) {
                val readCount = recorder.read(readBuffer, 0, readBuffer.size)
                if (readCount <= 0) {
                    if (readCount == AudioRecord.ERROR_INVALID_OPERATION ||
                        readCount == AudioRecord.ERROR_BAD_VALUE ||
                        readCount == AudioRecord.ERROR_DEAD_OBJECT
                    ) {
                        onError("Audio stream interrupted (code $readCount).")
                        break
                    }
                    continue
                }

                val mode = weightingModeProvider()
                val calibrationOffset = calibrationOffsetProvider()

                if (mode != activeWeightingMode || pendingFilterReset) {
                    activeWeightingMode = mode
                    resetInternalFilters()
                    pendingFilterReset = false
                }

                var sumSquares = 0.0
                var maxAbsFiltered = 0.0

                for (i in 0 until readCount) {
                    val normalized = readBuffer[i] / PCM_16_MAX
                    val weighted = when (mode) {
                        WeightingMode.DBA -> aWeightingFilter.process(normalized)
                        WeightingMode.DBC -> cWeightingFilter.process(normalized)
                        WeightingMode.DBZ -> normalized
                    }
                    sumSquares += weighted * weighted
                    val absVal = abs(weighted)
                    if (absVal > maxAbsFiltered) {
                        maxAbsFiltered = absVal
                    }
                }

                val rms = sqrt(sumSquares / readCount).coerceAtLeast(EPSILON_AMPLITUDE)
                val peakAmp = maxAbsFiltered.coerceAtLeast(EPSILON_AMPLITUDE)

                val rawDb = (20.0 * log10(rms) + REFERENCE_SPL_DB + calibrationOffset)
                    .coerceIn(MIN_DB, MAX_DB)
                val peakDb = (20.0 * log10(peakAmp) + REFERENCE_SPL_DB + calibrationOffset)
                    .coerceIn(MIN_DB, MAX_DB)

                smoothedDb = if (!hasInitialReading) {
                    hasInitialReading = true
                    rawDb
                } else {
                    (SMOOTHING_ALPHA * rawDb + (1.0 - SMOOTHING_ALPHA) * smoothedDb)
                        .coerceIn(MIN_DB, MAX_DB)
                }

                onFrame(
                    SplSampleFrame(
                        smoothedDb = smoothedDb,
                        rawDb = rawDb,
                        peakDb = peakDb,
                        weightingMode = mode,
                    )
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            onError("Audio capture error: ${e.message ?: "unexpected failure"}")
        } finally {
            stopAndReleaseRecorder()
        }
    }

    fun stop() {
        isCapturing = false
        stopAndReleaseRecorder()
    }

    private fun resetInternalFilters() {
        aWeightingFilter.reset()
        cWeightingFilter.reset()
        hasInitialReading = false
        smoothedDb = 0.0
    }

    private fun stopAndReleaseRecorder() {
        val recorder = audioRecord ?: return
        audioRecord = null
        try {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                recorder.stop()
            }
        } catch (_: IllegalStateException) {
            // Recorder may already be stopped.
        }
        try {
            recorder.release()
        } catch (_: Exception) {
            // Safe cleanup.
        }
    }
}
