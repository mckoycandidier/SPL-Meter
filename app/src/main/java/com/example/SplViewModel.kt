package com.example

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.StateFlow

/**
 * Coordinates UI intents with [SplMeterService] and exposes live [StateFlow] state
 * sourced directly from [SplStateRepository].
 */
class SplViewModel(application: Application) : AndroidViewModel(application) {

    init {
        SplStateRepository.initialize(application.applicationContext)
    }

    val measurementState: StateFlow<SplMeasurementState> = SplStateRepository.measurementState
    val settings: StateFlow<SplSettings> = SplStateRepository.settings

    fun startMonitoring() {
        val context = getApplication<Application>()
        val intent = Intent(context, SplMeterService::class.java).apply {
            action = SplMeterService.ACTION_START_MONITORING
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun pauseMonitoring() {
        val context = getApplication<Application>()
        val intent = Intent(context, SplMeterService::class.java).apply {
            action = NoiseAlertManager.ACTION_STOP_MONITORING
        }
        context.startService(intent)
    }

    fun toggleMonitoring() {
        if (measurementState.value.isMeasuring) {
            pauseMonitoring()
        } else {
            startMonitoring()
        }
    }

    fun resetStatistics() {
        SplStateRepository.resetStatistics()
    }

    fun setWeightingMode(mode: WeightingMode) {
        SplStateRepository.updateWeightingMode(mode)
    }

    fun setCalibrationOffset(offsetDb: Double) {
        SplStateRepository.updateCalibrationOffset(offsetDb)
    }

    fun saveAlertSettings(
        enabled: Boolean,
        thresholdDb: Double,
        vibrationEnabled: Boolean,
        notificationEnabled: Boolean,
    ) {
        SplStateRepository.updateAlertSettings(
            enabled = enabled,
            thresholdDb = thresholdDb,
            vibrationEnabled = vibrationEnabled,
            notificationEnabled = notificationEnabled,
        )
    }

    fun clearError() {
        SplStateRepository.setMeasuring(
            measuring = measurementState.value.isMeasuring,
            errorMessage = null,
        )
    }
}
