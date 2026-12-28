package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.SoundMeterEngine
import com.example.SplSettings
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SplBad
import com.example.ui.theme.TealAccent
import java.util.Locale
import kotlin.math.round

/**
 * Modal dialog allowing users to configure continuous noise threshold alerts
 * evaluated directly inside [com.example.SplMeterService] (even with screen off).
 */
@Composable
fun AlertSettingsDialog(
    initialSettings: SplSettings,
    onDismiss: () -> Unit,
    onSave: (enabled: Boolean, thresholdDb: Double, vibration: Boolean, notification: Boolean) -> Unit,
) {
    var enabled by remember(initialSettings) { mutableStateOf(initialSettings.alertEnabled) }
    var thresholdDb by remember(initialSettings) { mutableDoubleStateOf(initialSettings.alertThresholdDb) }
    var vibrationEnabled by remember(initialSettings) { mutableStateOf(initialSettings.vibrationEnabled) }
    var notificationEnabled by remember(initialSettings) { mutableStateOf(initialSettings.notificationEnabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        icon = {
            Icon(
                imageVector = Icons.Outlined.NotificationsActive,
                contentDescription = null,
                tint = if (enabled) SplBad else InkSecondary,
            )
        },
        title = {
            Text(
                text = stringResource(R.string.action_alerts),
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Master Noise Alerts toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SlateElevated)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Noise Alerts",
                            style = MaterialTheme.typography.titleMedium.copy(color = InkPrimary),
                        )
                        Text(
                            text = "Monitor threshold in background",
                            style = MaterialTheme.typography.bodySmall.copy(color = InkSecondary),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                        modifier = Modifier.testTag("alert_master_switch"),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Threshold Slider (70 - 120 dB)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Threshold Limit",
                        style = MaterialTheme.typography.titleSmall.copy(
                            color = if (enabled) InkPrimary else InkMuted,
                        ),
                    )
                    Text(
                        text = String.format(Locale.US, "%.0f dB", thresholdDb),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = if (enabled) SplBad else InkMuted,
                        ),
                    )
                }

                Slider(
                    value = thresholdDb.toFloat(),
                    onValueChange = { thresholdDb = round(it).toDouble() },
                    valueRange = SplSettings.MIN_ALERT_THRESHOLD_DB.toFloat()..SplSettings.MAX_ALERT_THRESHOLD_DB.toFloat(),
                    steps = 49,
                    enabled = enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = SplBad,
                        activeTrackColor = SplBad,
                        inactiveTrackColor = HairlineBorder,
                    ),
                    modifier = Modifier.testTag("alert_threshold_slider"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("70 dB", style = MaterialTheme.typography.labelSmall.copy(color = InkMuted))
                    Text("90 dB default", style = MaterialTheme.typography.labelSmall.copy(color = InkMuted))
                    Text("120 dB", style = MaterialTheme.typography.labelSmall.copy(color = InkMuted))
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Vibration toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Vibration,
                            contentDescription = null,
                            tint = if (enabled) InkSecondary else InkMuted,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Vibration Alert",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = if (enabled) InkPrimary else InkMuted,
                            ),
                        )
                    }
                    Switch(
                        checked = vibrationEnabled,
                        onCheckedChange = { vibrationEnabled = it },
                        enabled = enabled,
                        modifier = Modifier.testTag("alert_vibration_switch"),
                    )
                }

                // Local Notification toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsActive,
                            contentDescription = null,
                            tint = if (enabled) InkSecondary else InkMuted,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Local Notification",
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = if (enabled) InkPrimary else InkMuted,
                            ),
                        )
                    }
                    Switch(
                        checked = notificationEnabled,
                        onCheckedChange = { notificationEnabled = it },
                        enabled = enabled,
                        modifier = Modifier.testTag("alert_notification_switch"),
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Alerts use a 10-second cooldown to prevent repeated buzzing during sustained loud noise.",
                    style = MaterialTheme.typography.bodySmall.copy(color = InkMuted),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("alert_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(enabled, thresholdDb, vibrationEnabled, notificationEnabled) },
                colors = ButtonDefaults.buttonColors(containerColor = TealAccent),
                modifier = Modifier.testTag("alert_save_button"),
            ) {
                Text(stringResource(R.string.action_done))
            }
        },
    )
}

/**
 * Modal dialog allowing users to calibrate readings (-20.0 dB to +20.0 dB) against
 * an external reference SPL meter.
 */
@Composable
fun CalibrationDialog(
    initialOffsetDb: Double,
    currentReadingDb: Double,
    hasSamples: Boolean,
    onDismiss: () -> Unit,
    onSave: (offsetDb: Double) -> Unit,
) {
    var offsetDb by remember(initialOffsetDb) { mutableDoubleStateOf(initialOffsetDb) }
    val previewReading = (currentReadingDb - initialOffsetDb + offsetDb)
        .coerceIn(SoundMeterEngine.MIN_DB, SoundMeterEngine.MAX_DB)
    val sign = if (offsetDb > 0.0) "+" else ""

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = null,
                tint = TealAccent,
            )
        },
        title = {
            Text(
                text = stringResource(R.string.action_calibration),
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Adjust offset to match a trusted reference SPL meter (baseline: 94 dB SPL at 0 dBFS).",
                    style = MaterialTheme.typography.bodySmall.copy(color = InkSecondary),
                )
                Spacer(modifier = Modifier.height(16.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(SlateElevated)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
                        .padding(vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = String.format(Locale.US, "%s%.1f dB", sign, offsetDb),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = TealAccent,
                        ),
                    )
                    if (hasSamples) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = String.format(Locale.US, "Adjusted preview: %.1f dB", previewReading),
                            style = MaterialTheme.typography.labelSmall.copy(color = InkSecondary),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Slider(
                    value = offsetDb.toFloat(),
                    onValueChange = { raw ->
                        // Snap cleanly to 0.5 dB steps for precise hardware calibration
                        offsetDb = (round(raw * 2f) / 2.0)
                    },
                    valueRange = SplSettings.MIN_CALIBRATION_DB.toFloat()..SplSettings.MAX_CALIBRATION_DB.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = TealAccent,
                        activeTrackColor = TealAccent,
                        inactiveTrackColor = HairlineBorder,
                    ),
                    modifier = Modifier.testTag("calibration_slider"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("-20.0 dB", style = MaterialTheme.typography.labelSmall.copy(color = InkMuted))
                    Text("0.0 dB", style = MaterialTheme.typography.labelSmall.copy(color = InkMuted))
                    Text("+20.0 dB", style = MaterialTheme.typography.labelSmall.copy(color = InkMuted))
                }

                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = { offsetDb = 0.0 },
                    enabled = offsetDb != 0.0,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .testTag("calibration_reset_button"),
                ) {
                    Text(stringResource(R.string.action_reset_zero))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("calibration_cancel_button"),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(offsetDb) },
                colors = ButtonDefaults.buttonColors(containerColor = TealAccent),
                modifier = Modifier.testTag("calibration_save_button"),
            ) {
                Text(stringResource(R.string.action_done))
            }
        },
    )
}
