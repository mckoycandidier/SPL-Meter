package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.AlertSettingsDialog
import com.example.ui.components.BadToGoodBar
import com.example.ui.components.CalibrationDialog
import com.example.ui.components.DecibelHistoryChart
import com.example.ui.components.SplArcGauge
import com.example.ui.components.qualityColor
import com.example.ui.components.qualityContainerColor
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SplBad
import com.example.ui.theme.SplBadContainer
import com.example.ui.theme.SplElevated
import com.example.ui.theme.SplMeterTheme
import com.example.ui.theme.TealAccent
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SplStateRepository.initialize(applicationContext)
        setContent {
            SplMeterTheme {
                SplMeterScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplMeterScreen(
    viewModel: SplViewModel = viewModel(),
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val lifecycleOwner = LocalLifecycleOwner.current

    val state by viewModel.measurementState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var micPermissionDeniedOnce by remember { mutableStateOf(false) }
    var micPermanentlyDenied by remember { mutableStateOf(false) }

    var hasNotifPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }
    var notifPromptDismissed by remember { mutableStateOf(false) }

    var showAlertDialog by remember { mutableStateOf(false) }
    var showCalibrationDialog by remember { mutableStateOf(false) }

    // Refresh permission flags whenever user returns from system Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val micGranted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                hasMicPermission = micGranted
                if (micGranted) {
                    micPermanentlyDenied = false
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    hasNotifPermission = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMicPermission = granted
        if (granted) {
            micPermissionDeniedOnce = false
            micPermanentlyDenied = false
            // Prompt for notifications on Android 13+ on first start if not yet granted
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            viewModel.startMonitoring()
        } else {
            micPermissionDeniedOnce = true
            val canShowRationale = activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.RECORD_AUDIO,
            )
            micPermanentlyDenied = !canShowRationale
        }
    }

    fun onStartPauseClicked() {
        if (state.isMeasuring) {
            viewModel.pauseMonitoring()
        } else if (hasMicPermission) {
            viewModel.startMonitoring()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = ObsidianBg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ObsidianBg,
                    titleContentColor = InkPrimary,
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        LiveStatusPill(
                            isMeasuring = state.isMeasuring,
                            isAlerting = state.isThresholdExceeded,
                        )
                    }
                },
                actions = {
                    // Alert Settings Bell IconButton
                    IconButton(
                        onClick = { showAlertDialog = true },
                        modifier = Modifier.testTag("open_alerts_button"),
                    ) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            Icon(
                                imageVector = if (settings.alertEnabled) {
                                    Icons.Outlined.NotificationsActive
                                } else {
                                    Icons.Outlined.NotificationsOff
                                },
                                contentDescription = stringResource(R.string.action_alerts),
                                tint = when {
                                    state.isThresholdExceeded -> SplBad
                                    settings.alertEnabled -> TealAccent
                                    else -> InkSecondary
                                },
                            )
                            if (settings.alertEnabled) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (state.isThresholdExceeded) SplBad else TealAccent),
                                )
                            }
                        }
                    }

                    // Calibration IconButton
                    IconButton(
                        onClick = { showCalibrationDialog = true },
                        modifier = Modifier.testTag("open_calibration_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = stringResource(R.string.action_calibration),
                            tint = if (settings.calibrationOffsetDb != 0.0) TealAccent else InkPrimary,
                        )
                    }
                },
            )
        },
        bottomBar = {
            ControlBar(
                isMeasuring = state.isMeasuring,
                hasSamples = state.hasSamples,
                onStartPause = ::onStartPauseClicked,
                onReset = { viewModel.resetStatistics() },
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val isWide = maxWidth >= 720.dp
            val scrollState = rememberScrollState()

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val contentModifier = Modifier.widthIn(max = if (isWide) 1040.dp else 600.dp)

                // Pulsing red warning badge when live reading exceeds alert threshold
                AnimatedVisibility(
                    visible = state.isThresholdExceeded,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                    modifier = contentModifier,
                ) {
                    ThresholdExceededBanner(
                        currentDb = state.currentDb,
                        thresholdDb = settings.alertThresholdDb,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }

                // Inline microphone permission rationale card if denied
                AnimatedVisibility(
                    visible = !hasMicPermission,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                    modifier = contentModifier,
                ) {
                    MicPermissionCard(
                        permanentlyDenied = micPermanentlyDenied,
                        wasDeniedOnce = micPermissionDeniedOnce,
                        onRequestPermission = {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        onOpenSettings = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                            context.startActivity(intent)
                        },
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }

                // Optional notification permission banner for Android 13+ background alerts
                AnimatedVisibility(
                    visible = hasMicPermission &&
                        !hasNotifPermission &&
                        !notifPromptDismissed &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                    modifier = contentModifier,
                ) {
                    NotificationPermissionStrip(
                        onEnable = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onDismiss = { notifPromptDismissed = true },
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }

                // Surface unexpected AudioRecord or FGS error messages clearly
                AnimatedVisibility(
                    visible = state.errorMessage != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                    modifier = contentModifier,
                ) {
                    ErrorBanner(
                        message = state.errorMessage.orEmpty(),
                        onDismiss = { viewModel.clearError() },
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }

                if (isWide) {
                    // Canonical two-column studio instrument layout for tablets / foldables
                    Row(
                        modifier = contentModifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            PrimaryMeterCard(
                                state = state,
                                settings = settings,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            WeightingModeSelector(
                                selectedMode = settings.weightingMode,
                                onSelectMode = { viewModel.setWeightingMode(it) },
                            )
                            StatsDashboardRow(
                                state = state,
                                weightingMode = settings.weightingMode,
                            )
                            DecibelHistoryChart(
                                history = state.history,
                                quality = state.quality,
                                alertEnabled = settings.alertEnabled,
                                alertThresholdDb = settings.alertThresholdDb,
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = contentModifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        PrimaryMeterCard(
                            state = state,
                            settings = settings,
                        )
                        WeightingModeSelector(
                            selectedMode = settings.weightingMode,
                            onSelectMode = { viewModel.setWeightingMode(it) },
                        )
                        StatsDashboardRow(
                            state = state,
                            weightingMode = settings.weightingMode,
                        )
                        DecibelHistoryChart(
                            history = state.history,
                            quality = state.quality,
                            alertEnabled = settings.alertEnabled,
                            alertThresholdDb = settings.alertThresholdDb,
                        )
                    }
                }
            }
        }
    }

    if (showAlertDialog) {
        AlertSettingsDialog(
            initialSettings = settings,
            onDismiss = { showAlertDialog = false },
            onSave = { enabled, threshold, vibration, notification ->
                viewModel.saveAlertSettings(
                    enabled = enabled,
                    thresholdDb = threshold,
                    vibrationEnabled = vibration,
                    notificationEnabled = notification,
                )
                showAlertDialog = false
                if (enabled && notification && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
        )
    }

    if (showCalibrationDialog) {
        CalibrationDialog(
            initialOffsetDb = settings.calibrationOffsetDb,
            currentReadingDb = state.currentDb,
            hasSamples = state.hasSamples,
            onDismiss = { showCalibrationDialog = false },
            onSave = { offsetDb ->
                viewModel.setCalibrationOffset(offsetDb)
                showCalibrationDialog = false
            },
        )
    }
}

@Composable
private fun PrimaryMeterCard(
    state: SplMeasurementState,
    settings: SplSettings,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SplArcGauge(
            currentDb = state.currentDb,
            peakDb = state.peakDb,
            hasSamples = state.hasSamples,
            quality = state.quality,
            weightingMode = settings.weightingMode,
            calibrationOffsetDb = settings.calibrationOffsetDb,
            alertEnabled = settings.alertEnabled,
            alertThresholdDb = settings.alertThresholdDb,
            modifier = Modifier.widthIn(max = 310.dp),
        )

        Spacer(modifier = Modifier.height(6.dp))

        BadToGoodBar(
            currentDb = state.currentDb,
            hasSamples = state.hasSamples,
            alertEnabled = settings.alertEnabled,
            alertThresholdDb = settings.alertThresholdDb,
        )

        Spacer(modifier = Modifier.height(14.dp))

        QualityStatusBanner(
            quality = state.quality,
            hasSamples = state.hasSamples,
            isMeasuring = state.isMeasuring,
        )
    }
}

@Composable
private fun QualityStatusBanner(
    quality: SplQuality,
    hasSamples: Boolean,
    isMeasuring: Boolean,
) {
    val accent = qualityColor(quality, hasSamples)
    val container = qualityContainerColor(quality, hasSamples)
    val title = if (hasSamples) quality.label else stringResource(R.string.status_standby_title)
    val description = when {
        hasSamples -> quality.description
        isMeasuring -> "Capturing live microphone audio…"
        else -> stringResource(R.string.status_standby_desc)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(container)
            .border(1.dp, accent.copy(alpha = 0.36f), MaterialTheme.shapes.medium)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = accent,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                ),
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall.copy(color = InkPrimary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LiveStatusPill(
    isMeasuring: Boolean,
    isAlerting: Boolean,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "live_dot")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.32f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "live_dot_alpha",
    )

    val dotColor = when {
        isAlerting -> SplBad
        isMeasuring -> TealAccent
        else -> InkMuted
    }
    val label = when {
        isAlerting -> "ALERT"
        isMeasuring -> "LIVE"
        else -> "IDLE"
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(SlateElevated)
            .border(1.dp, dotColor.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .alpha(if (isMeasuring) dotAlpha else 1f)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                color = if (isMeasuring) dotColor else InkSecondary,
                fontWeight = FontWeight.SemiBold,
            ),
        )
    }
}

@Composable
private fun ThresholdExceededBanner(
    currentDb: Double,
    thresholdDb: Double,
    modifier: Modifier = Modifier,
) {
    val infiniteTransition = rememberInfiniteTransition(label = "alert_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.62f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 520),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "alert_pulse_alpha",
    )

    val delta = (currentDb - thresholdDb).coerceAtLeast(0.0)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .alpha(pulseAlpha)
            .clip(MaterialTheme.shapes.medium)
            .background(SplBadContainer)
            .border(1.dp, SplBad.copy(alpha = 0.8f), MaterialTheme.shapes.medium)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("threshold_warning_badge"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.WarningAmber,
            contentDescription = null,
            tint = SplBad,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = String.format(
                Locale.US,
                "%s · +%.1f dB over %.0f dB",
                stringResource(R.string.threshold_exceeded_badge),
                delta,
                thresholdDb,
            ),
            style = MaterialTheme.typography.labelMedium.copy(
                color = SplBad,
                fontWeight = FontWeight.Bold,
            ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeightingModeSelector(
    selectedMode: WeightingMode,
    onSelectMode: (WeightingMode) -> Unit,
) {
    val helperText = when (selectedMode) {
        WeightingMode.DBA -> stringResource(R.string.weighting_dba_helper)
        WeightingMode.DBC -> stringResource(R.string.weighting_dbc_helper)
        WeightingMode.DBZ -> stringResource(R.string.weighting_dbz_helper)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("weighting_mode_row"),
        ) {
            WeightingMode.entries.forEachIndexed { index, mode ->
                val isSelected = selectedMode == mode
                SegmentedButton(
                    selected = isSelected,
                    onClick = { onSelectMode(mode) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = WeightingMode.entries.size,
                    ),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = TealAccent.copy(alpha = 0.2f),
                        activeContentColor = TealAccent,
                        activeBorderColor = TealAccent.copy(alpha = 0.65f),
                        inactiveContainerColor = ObsidianBg,
                        inactiveContentColor = InkSecondary,
                        inactiveBorderColor = HairlineBorder,
                    ),
                    label = {
                        Text(
                            text = mode.shortLabel,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            ),
                        )
                    },
                    modifier = Modifier.testTag("weighting_${mode.name.lowercase(Locale.US)}_button"),
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = helperText,
            style = MaterialTheme.typography.bodySmall.copy(color = InkSecondary),
        )
    }
}

@Composable
private fun StatsDashboardRow(
    state: SplMeasurementState,
    weightingMode: WeightingMode,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatTile(
            label = "MIN",
            value = if (state.hasSamples) state.minDb else null,
            accentColor = qualityColor(SplQuality.GOOD, state.hasSamples),
            modifier = Modifier.weight(1f),
        )
        StatTile(
            label = "AVG",
            value = if (state.hasSamples) state.avgDb else null,
            accentColor = TealAccent,
            modifier = Modifier.weight(1f),
        )
        StatTile(
            label = "MAX",
            value = if (state.hasSamples) state.maxDb else null,
            accentColor = SplElevated,
            modifier = Modifier.weight(1f),
        )
        StatTile(
            label = "PEAK",
            subtitle = if (weightingMode == WeightingMode.DBC) "dBC" else null,
            value = if (state.hasSamples) state.peakDb else null,
            accentColor = SplBad,
            highlighted = true,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun StatTile(
    label: String,
    value: Double?,
    accentColor: Color,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    highlighted: Boolean = false,
) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .background(if (highlighted) SlateElevated else MaterialTheme.colorScheme.surfaceVariant)
            .border(
                width = 1.dp,
                color = if (highlighted && value != null) accentColor.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline,
                shape = MaterialTheme.shapes.medium,
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = if (highlighted) accentColor else InkMuted,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.9.sp,
                ),
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.width(3.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(color = InkMuted),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (value != null) String.format(Locale.US, "%.1f", value) else "--.-",
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = if (value != null) InkPrimary else InkMuted,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun ControlBar(
    isMeasuring: Boolean,
    hasSamples: Boolean,
    onStartPause: () -> Unit,
    onReset: () -> Unit,
) {
    Surface(
        color = ObsidianBg,
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(HairlineBorder.copy(alpha = 0.7f)),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .align(Alignment.CenterHorizontally)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onStartPause,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 20.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isMeasuring) SplBadContainer else TealAccent,
                        contentColor = if (isMeasuring) SplBad else ObsidianBg,
                    ),
                    modifier = Modifier
                        .weight(1.45f)
                        .testTag("start_pause_button"),
                ) {
                    Icon(
                        imageVector = if (isMeasuring) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isMeasuring) {
                            stringResource(R.string.action_pause)
                        } else {
                            stringResource(R.string.action_start)
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }

                FilledTonalButton(
                    onClick = onReset,
                    enabled = hasSamples || isMeasuring,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 18.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = SlateElevated,
                        contentColor = InkPrimary,
                        disabledContainerColor = SlateElevated.copy(alpha = 0.45f),
                        disabledContentColor = InkMuted,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reset_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_reset),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun MicPermissionCard(
    permanentlyDenied: Boolean,
    wasDeniedOnce: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(SlateElevated)
            .border(1.dp, TealAccent.copy(alpha = 0.45f), MaterialTheme.shapes.medium)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Mic,
                contentDescription = null,
                tint = TealAccent,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.permission_mic_title),
                style = MaterialTheme.typography.titleMedium.copy(color = InkPrimary),
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(
                if (permanentlyDenied && wasDeniedOnce) {
                    R.string.permission_mic_denied_permanent
                } else {
                    R.string.permission_mic_rationale
                }
            ),
            style = MaterialTheme.typography.bodySmall.copy(color = InkSecondary),
        )
        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = if (permanentlyDenied && wasDeniedOnce) onOpenSettings else onRequestPermission,
            colors = ButtonDefaults.buttonColors(containerColor = TealAccent, contentColor = ObsidianBg),
            modifier = Modifier.testTag("grant_mic_permission_button"),
        ) {
            Text(
                text = stringResource(
                    if (permanentlyDenied && wasDeniedOnce) {
                        R.string.action_open_settings
                    } else {
                        R.string.action_grant_permission
                    }
                ),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun NotificationPermissionStrip(
    onEnable: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, HairlineBorder, MaterialTheme.shapes.medium)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.permission_notif_rationale),
            style = MaterialTheme.typography.bodySmall.copy(color = InkSecondary),
            modifier = Modifier.weight(1f),
        )
        TextButton(
            onClick = onEnable,
            modifier = Modifier.testTag("enable_notifications_button"),
        ) {
            Text(stringResource(R.string.action_enable_notifications))
        }
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Dismiss notification prompt",
                tint = InkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(SplBadContainer)
            .border(1.dp, SplBad.copy(alpha = 0.55f), MaterialTheme.shapes.medium)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.WarningAmber,
            contentDescription = null,
            tint = SplBad,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall.copy(color = InkPrimary),
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Dismiss error message",
                tint = InkSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
