package com.example

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

private val Context.splDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "spl_meter_preferences"
)

/**
 * Classifies live SPL readings along the Bad-to-Good scale.
 */
enum class SplQuality(val label: String, val description: String) {
    GOOD(
        label = "GOOD",
        description = "Quiet & Safe (e.g., Library, Bedroom)"
    ),
    MODERATE(
        label = "MODERATE",
        description = "Normal Conversation / Office"
    ),
    ELEVATED(
        label = "ELEVATED",
        description = "Loud Environment / Traffic"
    ),
    BAD(
        label = "BAD",
        description = "Harmful Noise! Use Hearing Protection"
    );

    companion object {
        fun fromDecibels(db: Double): SplQuality = when {
            db < 55.0 -> GOOD
            db < 75.0 -> MODERATE
            db < 90.0 -> ELEVATED
            else -> BAD
        }
    }
}

/**
 * Immutable snapshot of real-time acoustic telemetry shared between [SplMeterService]
 * and [SplViewModel].
 */
data class SplMeasurementState(
    val currentDb: Double = 0.0,
    val rawDb: Double = 0.0,
    val peakDb: Double = 0.0,
    val minDb: Double = 0.0,
    val avgDb: Double = 0.0,
    val maxDb: Double = 0.0,
    val history: List<Float> = emptyList(),
    val quality: SplQuality = SplQuality.GOOD,
    val isMeasuring: Boolean = false,
    val hasSamples: Boolean = false,
    val isThresholdExceeded: Boolean = false,
    val lastAlertTimestampMs: Long = 0L,
    val errorMessage: String? = null,
)

/**
 * Persisted user configuration for SPL weighting, calibration, and noise alerts.
 */
data class SplSettings(
    val weightingMode: WeightingMode = WeightingMode.DBA,
    val calibrationOffsetDb: Double = 0.0,
    val alertEnabled: Boolean = true,
    val alertThresholdDb: Double = DEFAULT_ALERT_THRESHOLD_DB,
    val vibrationEnabled: Boolean = true,
    val notificationEnabled: Boolean = true,
) {
    companion object {
        const val MIN_CALIBRATION_DB = -20.0
        const val MAX_CALIBRATION_DB = 20.0
        const val MIN_ALERT_THRESHOLD_DB = 70.0
        const val MAX_ALERT_THRESHOLD_DB = 120.0
        const val DEFAULT_ALERT_THRESHOLD_DB = 90.0
    }
}

/**
 * Thread-safe singleton state holder and DataStore-backed preferences repository bridging
 * [SplMeterService] and [SplViewModel] across Activity pause/resume and screen-off cycles.
 */
object SplStateRepository {

    const val MAX_HISTORY_POINTS = 60

    private object Keys {
        val WEIGHTING_MODE = stringPreferencesKey("weighting_mode")
        val CALIBRATION_OFFSET_DB = doublePreferencesKey("calibration_offset_db")
        val ALERT_ENABLED = booleanPreferencesKey("alert_enabled")
        val ALERT_THRESHOLD_DB = doublePreferencesKey("alert_threshold_db")
        val VIBRATION_ENABLED = booleanPreferencesKey("vibration_enabled")
        val NOTIFICATION_ENABLED = booleanPreferencesKey("notification_enabled")
    }

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var observerStarted = false

    private val _measurementState = MutableStateFlow(SplMeasurementState())
    val measurementState: StateFlow<SplMeasurementState> = _measurementState.asStateFlow()

    private val _settings = MutableStateFlow(SplSettings())
    val settings: StateFlow<SplSettings> = _settings.asStateFlow()

    private val statsLock = Any()
    private var runningSumDb: Double = 0.0
    private var sampleCount: Long = 0L
    private var minAccum: Double = Double.MAX_VALUE
    private var maxAccum: Double = 0.0
    private var peakAccum: Double = 0.0
    private val historyBuffer = ArrayDeque<Float>(MAX_HISTORY_POINTS)

    // Monotonically incremented whenever user hits Reset or switches weighting mode
    // so the active engine resets its biquad delay states deterministically.
    private val _filterResetToken = MutableStateFlow(0L)
    val filterResetToken: StateFlow<Long> = _filterResetToken.asStateFlow()

    fun initialize(context: Context) {
        val applicationContext = context.applicationContext
        appContext = applicationContext
        if (observerStarted) return
        synchronized(this) {
            if (observerStarted) return
            observerStarted = true
            repoScope.launch {
                applicationContext.splDataStore.data
                    .catch { throwable ->
                        if (throwable is IOException) {
                            emit(emptyPreferences())
                        } else {
                            throw throwable
                        }
                    }
                    .collect { prefs ->
                        val loaded = SplSettings(
                            weightingMode = WeightingMode.fromNameOrDefault(prefs[Keys.WEIGHTING_MODE]),
                            calibrationOffsetDb = (prefs[Keys.CALIBRATION_OFFSET_DB] ?: 0.0)
                                .coerceIn(SplSettings.MIN_CALIBRATION_DB, SplSettings.MAX_CALIBRATION_DB),
                            alertEnabled = prefs[Keys.ALERT_ENABLED] ?: true,
                            alertThresholdDb = (prefs[Keys.ALERT_THRESHOLD_DB]
                                ?: SplSettings.DEFAULT_ALERT_THRESHOLD_DB)
                                .coerceIn(SplSettings.MIN_ALERT_THRESHOLD_DB, SplSettings.MAX_ALERT_THRESHOLD_DB),
                            vibrationEnabled = prefs[Keys.VIBRATION_ENABLED] ?: true,
                            notificationEnabled = prefs[Keys.NOTIFICATION_ENABLED] ?: true,
                        )
                        _settings.value = loaded
                        // Re-evaluate threshold exceeded state immediately when user adjusts threshold
                        _measurementState.update { current ->
                            current.copy(
                                isThresholdExceeded = current.isMeasuring &&
                                    current.hasSamples &&
                                    loaded.alertEnabled &&
                                    current.currentDb >= loaded.alertThresholdDb
                            )
                        }
                    }
            }
        }
    }

    fun onMeasurementReading(
        smoothedDb: Double,
        rawDb: Double,
        bufferPeakDb: Double,
        appendToHistory: Boolean,
    ) {
        val currentSettings = _settings.value
        val quality = SplQuality.fromDecibels(smoothedDb)
        val exceeded = currentSettings.alertEnabled && smoothedDb >= currentSettings.alertThresholdDb

        val nextSnapshot: SplMeasurementState = synchronized(statsLock) {
            sampleCount += 1L
            runningSumDb += smoothedDb
            if (smoothedDb < minAccum) minAccum = smoothedDb
            if (smoothedDb > maxAccum) maxAccum = smoothedDb
            if (bufferPeakDb > peakAccum) peakAccum = bufferPeakDb

            if (appendToHistory) {
                if (historyBuffer.size >= MAX_HISTORY_POINTS) {
                    historyBuffer.removeFirst()
                }
                historyBuffer.addLast(smoothedDb.toFloat())
            }

            _measurementState.value.copy(
                currentDb = smoothedDb,
                rawDb = rawDb,
                peakDb = peakAccum,
                minDb = if (minAccum == Double.MAX_VALUE) smoothedDb else minAccum,
                avgDb = runningSumDb / sampleCount,
                maxDb = maxAccum,
                history = historyBuffer.toList(),
                quality = quality,
                isMeasuring = true,
                hasSamples = true,
                isThresholdExceeded = exceeded,
                errorMessage = null,
            )
        }
        _measurementState.value = nextSnapshot
    }

    fun setMeasuring(measuring: Boolean, errorMessage: String? = null) {
        _measurementState.update { current ->
            current.copy(
                isMeasuring = measuring,
                isThresholdExceeded = if (!measuring) false else current.isThresholdExceeded,
                errorMessage = errorMessage,
            )
        }
    }

    fun recordAlertTriggered(timestampMs: Long) {
        _measurementState.update { current ->
            current.copy(lastAlertTimestampMs = timestampMs)
        }
    }

    fun resetStatistics() {
        synchronized(statsLock) {
            runningSumDb = 0.0
            sampleCount = 0L
            minAccum = Double.MAX_VALUE
            maxAccum = 0.0
            peakAccum = 0.0
            historyBuffer.clear()
        }
        _filterResetToken.update { it + 1L }
        _measurementState.update { current ->
            current.copy(
                currentDb = 0.0,
                rawDb = 0.0,
                peakDb = 0.0,
                minDb = 0.0,
                avgDb = 0.0,
                maxDb = 0.0,
                history = emptyList(),
                quality = SplQuality.GOOD,
                hasSamples = false,
                isThresholdExceeded = false,
                errorMessage = null,
            )
        }
    }

    fun updateWeightingMode(mode: WeightingMode) {
        val previousMode = _settings.value.weightingMode
        _settings.update { it.copy(weightingMode = mode) }
        if (previousMode != mode) {
            _filterResetToken.update { it + 1L }
        }
        persistSettings { prefs ->
            prefs[Keys.WEIGHTING_MODE] = mode.name
        }
    }

    fun updateCalibrationOffset(offsetDb: Double) {
        val clamped = offsetDb.coerceIn(SplSettings.MIN_CALIBRATION_DB, SplSettings.MAX_CALIBRATION_DB)
        _settings.update { it.copy(calibrationOffsetDb = clamped) }
        persistSettings { prefs ->
            prefs[Keys.CALIBRATION_OFFSET_DB] = clamped
        }
    }

    fun updateAlertSettings(
        enabled: Boolean,
        thresholdDb: Double,
        vibrationEnabled: Boolean,
        notificationEnabled: Boolean,
    ) {
        val clampedThreshold = thresholdDb.coerceIn(
            SplSettings.MIN_ALERT_THRESHOLD_DB,
            SplSettings.MAX_ALERT_THRESHOLD_DB,
        )
        _settings.update {
            it.copy(
                alertEnabled = enabled,
                alertThresholdDb = clampedThreshold,
                vibrationEnabled = vibrationEnabled,
                notificationEnabled = notificationEnabled,
            )
        }
        _measurementState.update { current ->
            current.copy(
                isThresholdExceeded = current.isMeasuring &&
                    current.hasSamples &&
                    enabled &&
                    current.currentDb >= clampedThreshold
            )
        }
        persistSettings { prefs ->
            prefs[Keys.ALERT_ENABLED] = enabled
            prefs[Keys.ALERT_THRESHOLD_DB] = clampedThreshold
            prefs[Keys.VIBRATION_ENABLED] = vibrationEnabled
            prefs[Keys.NOTIFICATION_ENABLED] = notificationEnabled
        }
    }

    private fun persistSettings(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        val ctx = appContext ?: return
        repoScope.launch {
            try {
                ctx.splDataStore.edit(block)
            } catch (_: IOException) {
                // Keep in-memory state responsive even if disk write transiently fails.
            }
        }
    }
}
