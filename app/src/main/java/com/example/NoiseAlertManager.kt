package com.example

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Manages notification channels, ongoing foreground monitor notifications,
 * high-priority threshold alerts, API-safe haptic vibration, and alert cooldown throttling.
 */
class NoiseAlertManager(private val context: Context) {

    companion object {
        const val CHANNEL_MONITOR_ID = "spl_monitor_ongoing"
        const val CHANNEL_ALERT_ID = "spl_threshold_alerts"
        const val NOTIFICATION_MONITOR_ID = 1001
        const val NOTIFICATION_ALERT_ID = 1002
        const val ALERT_COOLDOWN_MS = 10_000L

        const val ACTION_STOP_MONITORING = "com.example.action.STOP_SPL_MONITORING"
    }

    private val notificationManager: NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Volatile
    private var lastAlertElapsedMs: Long = -ALERT_COOLDOWN_MS

    init {
        createNotificationChannels()
    }

    fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val monitorChannel = NotificationChannel(
                CHANNEL_MONITOR_ID,
                context.getString(R.string.notif_channel_monitor_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.notif_channel_monitor_desc)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            }

            val alertChannel = NotificationChannel(
                CHANNEL_ALERT_ID,
                context.getString(R.string.notif_channel_alert_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notif_channel_alert_desc)
                setShowBadge(true)
                enableLights(true)
                enableVibration(true)
            }

            notificationManager.createNotificationChannel(monitorChannel)
            notificationManager.createNotificationChannel(alertChannel)
        }
    }

    fun buildOngoingNotification(
        currentDb: Double,
        weightingMode: WeightingMode,
        quality: SplQuality,
        hasSamples: Boolean,
    ): Notification {
        val openAppPendingIntent = createOpenAppPendingIntent()
        val stopPendingIntent = createStopServicePendingIntent()

        val title = if (hasSamples) {
            String.format(Locale.US, "%.1f %s · %s", currentDb, weightingMode.unitLabel, quality.label)
        } else {
            "Listening (${weightingMode.unitLabel})…"
        }

        val contentText = if (hasSamples) {
            quality.description
        } else {
            "Monitoring ambient sound pressure level"
        }

        return NotificationCompat.Builder(context, CHANNEL_MONITOR_ID)
            .setSmallIcon(R.drawable.ic_stat_spl)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openAppPendingIntent)
            .addAction(
                android.R.drawable.ic_media_pause,
                context.getString(R.string.action_stop_monitoring),
                stopPendingIntent,
            )
            .build()
    }

    fun updateOngoingNotification(
        currentDb: Double,
        weightingMode: WeightingMode,
        quality: SplQuality,
        hasSamples: Boolean,
    ) {
        if (!canPostNotifications()) return
        val notification = buildOngoingNotification(
            currentDb = currentDb,
            weightingMode = weightingMode,
            quality = quality,
            hasSamples = hasSamples,
        )
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_MONITOR_ID, notification)
        } catch (_: SecurityException) {
            // Ignored gracefully if notification permission was revoked while running.
        }
    }

    /**
     * Evaluates threshold alert rules with a minimum 10-second cooldown between triggers.
     * Returns true if an alert fired.
     */
    fun maybeTriggerThresholdAlert(
        currentDb: Double,
        weightingMode: WeightingMode,
        settings: SplSettings,
    ): Boolean {
        if (!settings.alertEnabled) return false
        if (currentDb < settings.alertThresholdDb) return false

        val nowElapsed = SystemClock.elapsedRealtime()
        if (nowElapsed - lastAlertElapsedMs < ALERT_COOLDOWN_MS) {
            return false
        }
        lastAlertElapsedMs = nowElapsed

        if (settings.vibrationEnabled) {
            triggerAlertVibration()
        }
        if (settings.notificationEnabled) {
            postThresholdAlertNotification(
                currentDb = currentDb,
                thresholdDb = settings.alertThresholdDb,
                weightingMode = weightingMode,
            )
        }
        return true
    }

    fun resetCooldown() {
        lastAlertElapsedMs = -ALERT_COOLDOWN_MS
    }

    fun cancelAlertNotification() {
        notificationManager.cancel(NOTIFICATION_ALERT_ID)
    }

    private fun postThresholdAlertNotification(
        currentDb: Double,
        thresholdDb: Double,
        weightingMode: WeightingMode,
    ) {
        if (!canPostNotifications()) return

        val body = String.format(
            Locale.US,
            "Reached %.1f %s (threshold: %.0f dB). Protect your hearing.",
            currentDb,
            weightingMode.unitLabel,
            thresholdDb,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ALERT_ID)
            .setSmallIcon(R.drawable.ic_stat_spl)
            .setContentTitle(context.getString(R.string.notif_alert_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(createOpenAppPendingIntent())
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ALERT_ID, notification)
        } catch (_: SecurityException) {
            // Gracefully skip if POST_NOTIFICATIONS is denied on Android 13+.
        }
    }

    @Suppress("DEPRECATION")
    private fun triggerAlertVibration() {
        val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }

        if (!vibrator.hasVibrator()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(
                VibrationEffect.createOneShot(
                    380L,
                    VibrationEffect.DEFAULT_AMPLITUDE,
                )
            )
        } else {
            vibrator.vibrate(380L)
        }
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    private fun createOpenAppPendingIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun createStopServicePendingIntent(): PendingIntent {
        val intent = Intent(context, SplMeterService::class.java).apply {
            action = ACTION_STOP_MONITORING
        }
        return PendingIntent.getService(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
