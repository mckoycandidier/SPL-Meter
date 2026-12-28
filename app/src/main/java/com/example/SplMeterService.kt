package com.example

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground Service keeping real-time SPL monitoring and threshold alerts alive even when
 * the user switches apps or turns off the screen.
 *
 * Audio capture and coroutine jobs are released ONLY when explicitly stopped via
 * [NoiseAlertManager.ACTION_STOP_MONITORING], [stopMonitoring], or service destruction—never
 * when the Activity pauses.
 */
class SplMeterService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): SplMeterService = this@SplMeterService
    }

    companion object {
        const val ACTION_START_MONITORING = "com.example.action.START_SPL_MONITORING"
        private const val NOTIFICATION_UPDATE_INTERVAL_MS = 1_000L
        private const val HISTORY_SAMPLE_INTERVAL_MS = 220L
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var alertManager: NoiseAlertManager
    private lateinit var soundMeterEngine: SoundMeterEngine

    private var captureJob: Job? = null
    private var resetObserverJob: Job? = null
    private var lastNotificationUpdateMs: Long = 0L
    private var lastHistoryAppendMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        SplStateRepository.initialize(applicationContext)
        alertManager = NoiseAlertManager(applicationContext)
        soundMeterEngine = SoundMeterEngine()

        // Forward Reset and Weighting Mode changes directly into the live DSP engine
        resetObserverJob = serviceScope.launch {
            var lastToken = SplStateRepository.filterResetToken.value
            SplStateRepository.filterResetToken.collect { token ->
                if (token != lastToken) {
                    lastToken = token
                    soundMeterEngine.requestFilterReset()
                    alertManager.resetCooldown()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            NoiseAlertManager.ACTION_STOP_MONITORING -> {
                stopMonitoring()
                return START_NOT_STICKY
            }
            ACTION_START_MONITORING, null -> {
                if (!hasRecordAudioPermission()) {
                    SplStateRepository.setMeasuring(
                        measuring = false,
                        errorMessage = "Microphone permission is required to start monitoring.",
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!promoteToForeground()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startCaptureIfNeeded()
            }
        }
        return START_STICKY
    }

    fun stopMonitoring() {
        captureJob?.cancel()
        captureJob = null
        soundMeterEngine.stop()
        alertManager.cancelAlertNotification()
        SplStateRepository.setMeasuring(measuring = false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun promoteToForeground(): Boolean {
        val settings = SplStateRepository.settings.value
        val state = SplStateRepository.measurementState.value
        val notification = alertManager.buildOngoingNotification(
            currentDb = state.currentDb,
            weightingMode = settings.weightingMode,
            quality = state.quality,
            hasSamples = state.hasSamples,
        )

        return try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                NoiseAlertManager.NOTIFICATION_MONITOR_ID,
                notification,
                fgsType,
            )
            true
        } catch (e: SecurityException) {
            SplStateRepository.setMeasuring(
                measuring = false,
                errorMessage = "Unable to start microphone service: ${e.message ?: "permission denied"}.",
            )
            false
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                SplStateRepository.setMeasuring(
                    measuring = false,
                    errorMessage = "Open the app to start continuous microphone monitoring.",
                )
            } else {
                SplStateRepository.setMeasuring(
                    measuring = false,
                    errorMessage = "Service error: ${e.message ?: "failed to start"}.",
                )
            }
            false
        }
    }

    private fun startCaptureIfNeeded() {
        if (captureJob?.isActive == true) return

        SplStateRepository.setMeasuring(measuring = true, errorMessage = null)
        lastNotificationUpdateMs = SystemClock.elapsedRealtime()
        lastHistoryAppendMs = 0L

        captureJob = serviceScope.launch {
            soundMeterEngine.captureLoop(
                weightingModeProvider = { SplStateRepository.settings.value.weightingMode },
                calibrationOffsetProvider = { SplStateRepository.settings.value.calibrationOffsetDb },
                onFrame = { frame ->
                    val nowMs = SystemClock.elapsedRealtime()
                    val appendHistory = (nowMs - lastHistoryAppendMs) >= HISTORY_SAMPLE_INTERVAL_MS
                    if (appendHistory) {
                        lastHistoryAppendMs = nowMs
                    }

                    SplStateRepository.onMeasurementReading(
                        smoothedDb = frame.smoothedDb,
                        rawDb = frame.rawDb,
                        bufferPeakDb = frame.peakDb,
                        appendToHistory = appendHistory,
                    )

                    val settings = SplStateRepository.settings.value
                    val alerted = alertManager.maybeTriggerThresholdAlert(
                        currentDb = frame.smoothedDb,
                        weightingMode = frame.weightingMode,
                        settings = settings,
                    )
                    if (alerted) {
                        SplStateRepository.recordAlertTriggered(System.currentTimeMillis())
                    }

                    if ((nowMs - lastNotificationUpdateMs) >= NOTIFICATION_UPDATE_INTERVAL_MS) {
                        lastNotificationUpdateMs = nowMs
                        alertManager.updateOngoingNotification(
                            currentDb = frame.smoothedDb,
                            weightingMode = frame.weightingMode,
                            quality = SplQuality.fromDecibels(frame.smoothedDb),
                            hasSamples = true,
                        )
                    }
                },
                onError = { message ->
                    SplStateRepository.setMeasuring(measuring = false, errorMessage = message)
                    ServiceCompat.stopForeground(this@SplMeterService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                },
            )
        }
    }

    private fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onDestroy() {
        captureJob?.cancel()
        captureJob = null
        resetObserverJob?.cancel()
        resetObserverJob = null
        soundMeterEngine.stop()
        SplStateRepository.setMeasuring(measuring = false)
        serviceScope.cancel()
        super.onDestroy()
    }
}
