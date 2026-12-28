package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.SoundMeterEngine
import com.example.SplQuality
import com.example.SplStateRepository
import com.example.WeightingMode
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.SlateElevated
import com.example.ui.theme.SplBad
import com.example.ui.theme.SplBadContainer
import com.example.ui.theme.SplElevated
import com.example.ui.theme.SplElevatedContainer
import com.example.ui.theme.SplGood
import com.example.ui.theme.SplGoodContainer
import com.example.ui.theme.SplModerate
import com.example.ui.theme.SplModerateContainer
import com.example.ui.theme.SplStandby
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

fun qualityColor(quality: SplQuality, hasSamples: Boolean): Color {
    if (!hasSamples) return SplStandby
    return when (quality) {
        SplQuality.GOOD -> SplGood
        SplQuality.MODERATE -> SplModerate
        SplQuality.ELEVATED -> SplElevated
        SplQuality.BAD -> SplBad
    }
}

fun qualityContainerColor(quality: SplQuality, hasSamples: Boolean): Color {
    if (!hasSamples) return SlateElevated
    return when (quality) {
        SplQuality.GOOD -> SplGoodContainer
        SplQuality.MODERATE -> SplModerateContainer
        SplQuality.ELEVATED -> SplElevatedContainer
        SplQuality.BAD -> SplBadContainer
    }
}

/**
 * Circular arc SPL gauge with smooth color transitions, degree ticks, threshold marker tick,
 * peak-hold marker dot, and centered tabular dB readout.
 */
@Composable
fun SplArcGauge(
    currentDb: Double,
    peakDb: Double,
    hasSamples: Boolean,
    quality: SplQuality,
    weightingMode: WeightingMode,
    calibrationOffsetDb: Double,
    alertEnabled: Boolean,
    alertThresholdDb: Double,
    modifier: Modifier = Modifier,
) {
    val maxDb = SoundMeterEngine.MAX_DB.toFloat()
    val targetFraction = if (hasSamples) (currentDb.toFloat() / maxDb).coerceIn(0f, 1f) else 0f
    val peakFraction = if (hasSamples) (peakDb.toFloat() / maxDb).coerceIn(0f, 1f) else 0f
    val thresholdFraction = (alertThresholdDb.toFloat() / maxDb).coerceIn(0f, 1f)

    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "gauge_fraction",
    )
    val animatedPeakFraction by animateFloatAsState(
        targetValue = peakFraction,
        animationSpec = tween(durationMillis = 160),
        label = "gauge_peak_fraction",
    )
    val activeColor by animateColorAsState(
        targetValue = qualityColor(quality, hasSamples),
        animationSpec = tween(durationMillis = 260),
        label = "gauge_color",
    )

    val textMeasurer = rememberTextMeasurer()
    val tickLabelStyle = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontSize = 10.sp,
        color = InkMuted,
    )

    val readoutText = if (hasSamples) {
        String.format(Locale.US, "%.1f", currentDb)
    } else {
        "--.-"
    }

    val accessibilityLabel = if (hasSamples) {
        "Current sound level $readoutText ${weightingMode.splLabel}, ${quality.label}"
    } else {
        "Sound level meter on standby"
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1.12f)
            .semantics { contentDescription = accessibilityLabel },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            val startAngleDeg = 145f
            val totalSweepDeg = 250f
            val strokePx = size.minDimension * 0.088f
            val outerInset = strokePx * 0.95f
            val arcDiameter = size.minDimension - outerInset * 2f
            val arcTopLeft = Offset(
                x = (size.width - arcDiameter) / 2f,
                y = (size.height - arcDiameter) / 2f + size.minDimension * 0.03f,
            )
            val arcSize = Size(arcDiameter, arcDiameter)
            val center = Offset(arcTopLeft.x + arcDiameter / 2f, arcTopLeft.y + arcDiameter / 2f)
            val arcRadius = arcDiameter / 2f

            // Subtle ambient radial glow matching live SPL state
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(activeColor.copy(alpha = if (hasSamples) 0.16f else 0.06f), Color.Transparent),
                    center = center,
                    radius = arcRadius * 1.15f,
                ),
                radius = arcRadius * 1.15f,
                center = center,
            )

            // Faint inner instrument ring
            drawCircle(
                color = HairlineBorder.copy(alpha = 0.45f),
                radius = arcRadius - strokePx * 0.85f,
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )

            // Background arc track
            drawArc(
                color = SlateElevated,
                startAngle = startAngleDeg,
                sweepAngle = totalSweepDeg,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )

            // Subtle rainbow reference guide along inner edge of the track
            drawArc(
                brush = Brush.sweepGradient(
                    0.0f to SplGood.copy(alpha = 0.35f),
                    0.35f to SplModerate.copy(alpha = 0.35f),
                    0.62f to SplElevated.copy(alpha = 0.35f),
                    0.85f to SplBad.copy(alpha = 0.40f),
                    1.0f to SplGood.copy(alpha = 0.35f),
                    center = center,
                ),
                startAngle = startAngleDeg,
                sweepAngle = totalSweepDeg,
                useCenter = false,
                topLeft = Offset(
                    arcTopLeft.x + strokePx * 0.62f,
                    arcTopLeft.y + strokePx * 0.62f,
                ),
                size = Size(
                    arcDiameter - strokePx * 1.24f,
                    arcDiameter - strokePx * 1.24f,
                ),
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
            )

            // Active filled gauge arc
            if (animatedFraction > 0.004f) {
                val activeSweep = totalSweepDeg * animatedFraction
                drawArc(
                    color = activeColor,
                    startAngle = startAngleDeg,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )

                // Live indicator head dot
                val headAngleRad = ((startAngleDeg + activeSweep) * PI / 180.0)
                val headPos = Offset(
                    x = center.x + (arcRadius * cos(headAngleRad)).toFloat(),
                    y = center.y + (arcRadius * sin(headAngleRad)).toFloat(),
                )
                drawCircle(
                    color = Color.White,
                    radius = strokePx * 0.24f,
                    center = headPos,
                )
            }

            // Degree scale ticks around outer rim
            val majorTicks = listOf(0, 20, 40, 60, 80, 100, 120, 140)
            for (step in 0..14) {
                val dbValue = step * 10
                val isMajor = dbValue in majorTicks
                val frac = dbValue / maxDb
                val angleRad = ((startAngleDeg + totalSweepDeg * frac) * PI / 180.0)
                val innerR = arcRadius + strokePx * 0.66f
                val outerR = innerR + if (isMajor) 8.dp.toPx() else 4.dp.toPx()
                val startPt = Offset(
                    center.x + (innerR * cos(angleRad)).toFloat(),
                    center.y + (innerR * sin(angleRad)).toFloat(),
                )
                val endPt = Offset(
                    center.x + (outerR * cos(angleRad)).toFloat(),
                    center.y + (outerR * sin(angleRad)).toFloat(),
                )
                drawLine(
                    color = if (isMajor) InkSecondary.copy(alpha = 0.65f) else HairlineBorder,
                    start = startPt,
                    end = endPt,
                    strokeWidth = if (isMajor) 1.5.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                if (isMajor && (dbValue == 0 || dbValue == 60 || dbValue == 90 || dbValue == 120 || dbValue == 140)) {
                    val labelLayout = textMeasurer.measure(dbValue.toString(), tickLabelStyle)
                    val labelR = outerR + 10.dp.toPx()
                    val lx = center.x + (labelR * cos(angleRad)).toFloat() - labelLayout.size.width / 2f
                    val ly = center.y + (labelR * sin(angleRad)).toFloat() - labelLayout.size.height / 2f
                    drawText(labelLayout, topLeft = Offset(lx, ly))
                }
            }

            // Peak-hold marker dot along arc
            if (hasSamples && animatedPeakFraction > 0.01f) {
                val peakAngleRad = ((startAngleDeg + totalSweepDeg * animatedPeakFraction) * PI / 180.0)
                val peakPos = Offset(
                    x = center.x + (arcRadius * cos(peakAngleRad)).toFloat(),
                    y = center.y + (arcRadius * sin(peakAngleRad)).toFloat(),
                )
                drawCircle(
                    color = InkPrimary.copy(alpha = 0.9f),
                    radius = 3.5.dp.toPx(),
                    center = peakPos,
                )
            }

            // Alert threshold marker tick crossing the gauge arc
            val thresholdAngleRad = ((startAngleDeg + totalSweepDeg * thresholdFraction) * PI / 180.0)
            val tickInnerR = arcRadius - strokePx * 0.72f
            val tickOuterR = arcRadius + strokePx * 0.72f
            val tStart = Offset(
                center.x + (tickInnerR * cos(thresholdAngleRad)).toFloat(),
                center.y + (tickInnerR * sin(thresholdAngleRad)).toFloat(),
            )
            val tEnd = Offset(
                center.x + (tickOuterR * cos(thresholdAngleRad)).toFloat(),
                center.y + (tickOuterR * sin(thresholdAngleRad)).toFloat(),
            )
            drawLine(
                color = if (alertEnabled) Color.White else InkMuted.copy(alpha = 0.5f),
                start = tStart,
                end = tEnd,
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = if (alertEnabled) SplBad else InkMuted.copy(alpha = 0.6f),
                radius = 4.dp.toPx(),
                center = tEnd,
            )
        }

        // Center numerical readout + dynamic unit pill
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 14.dp),
        ) {
            Text(
                text = readoutText,
                style = MaterialTheme.typography.displayLarge.copy(
                    color = if (hasSamples) InkPrimary else InkMuted,
                    fontSize = 54.sp,
                ),
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(activeColor.copy(alpha = 0.16f))
                    .border(
                        width = 1.dp,
                        color = activeColor.copy(alpha = 0.42f),
                        shape = RoundedCornerShape(50),
                    )
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            ) {
                Text(
                    text = weightingMode.splLabel,
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = activeColor,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.1.sp,
                    ),
                )
            }
            if (calibrationOffsetDb != 0.0) {
                Spacer(modifier = Modifier.height(6.dp))
                val sign = if (calibrationOffsetDb > 0) "+" else ""
                Text(
                    text = String.format(Locale.US, "CAL %s%.1f dB", sign, calibrationOffsetDb),
                    style = MaterialTheme.typography.labelSmall.copy(color = InkSecondary),
                )
            }
        }
    }
}

/**
 * Linear Bad-to-Good gradient bar (Green -> Yellow -> Orange -> Red) with a moving
 * white current-level marker and a vertical alert threshold tick.
 */
@Composable
fun BadToGoodBar(
    currentDb: Double,
    hasSamples: Boolean,
    alertEnabled: Boolean,
    alertThresholdDb: Double,
    modifier: Modifier = Modifier,
) {
    val maxDb = SoundMeterEngine.MAX_DB.toFloat()
    val targetFraction = if (hasSamples) (currentDb.toFloat() / maxDb).coerceIn(0f, 1f) else 0f
    val thresholdFraction = (alertThresholdDb.toFloat() / maxDb).coerceIn(0f, 1f)

    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "linear_bar_fraction",
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "GOOD",
                style = MaterialTheme.typography.labelSmall.copy(color = SplGood, fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = if (alertEnabled) {
                    String.format(Locale.US, "ALERT %.0f dB", alertThresholdDb)
                } else {
                    "ALERTS OFF"
                },
                style = MaterialTheme.typography.labelSmall.copy(
                    color = if (alertEnabled) InkSecondary else InkMuted,
                ),
            )
            Text(
                text = "BAD",
                style = MaterialTheme.typography.labelSmall.copy(color = SplBad, fontWeight = FontWeight.SemiBold),
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp),
        ) {
            val barHeight = 10.dp.toPx()
            val barTop = (size.height - barHeight) / 2f
            val corner = androidx.compose.ui.geometry.CornerRadius(barHeight / 2f, barHeight / 2f)

            // Stop positions accurately aligned to 0, 55, 75, 90, 140 dB
            val gradientBrush = Brush.horizontalGradient(
                0.0f to SplGood,
                (55f / 140f) to SplGood,
                (65f / 140f) to SplModerate,
                (75f / 140f) to SplModerate,
                (85f / 140f) to SplElevated,
                (90f / 140f) to SplBad,
                1.0f to SplBad,
            )

            drawRoundRect(
                brush = gradientBrush,
                topLeft = Offset(0f, barTop),
                size = Size(size.width, barHeight),
                cornerRadius = corner,
            )

            // Threshold tick mark
            val thresholdX = size.width * thresholdFraction
            drawLine(
                color = if (alertEnabled) Color.White else InkMuted.copy(alpha = 0.55f),
                start = Offset(thresholdX, barTop - 4.dp.toPx()),
                end = Offset(thresholdX, barTop + barHeight + 4.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )

            // Moving white current-level marker
            if (hasSamples) {
                val markerX = (size.width * animatedFraction).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
                drawCircle(
                    color = Color.Black.copy(alpha = 0.45f),
                    radius = 8.dp.toPx(),
                    center = Offset(markerX, size.height / 2f),
                )
                drawCircle(
                    color = Color.White,
                    radius = 6.5.dp.toPx(),
                    center = Offset(markerX, size.height / 2f),
                )
                drawCircle(
                    color = qualityColor(SplQuality.fromDecibels(currentDb), hasSamples = true),
                    radius = 3.dp.toPx(),
                    center = Offset(markerX, size.height / 2f),
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("0", "55", "75", "90", "140").forEach { label ->
                Text(
                    text = if (label == "140") "140 dB" else label,
                    style = MaterialTheme.typography.labelSmall.copy(color = InkMuted),
                )
            }
        }
    }
}

/**
 * Real-time scrolling line chart displaying the last 60 SPL readings with a dashed
 * horizontal alert threshold reference line and state-matched line color.
 */
@Composable
fun DecibelHistoryChart(
    history: List<Float>,
    quality: SplQuality,
    alertEnabled: Boolean,
    alertThresholdDb: Double,
    modifier: Modifier = Modifier,
) {
    val lineColor by animateColorAsState(
        targetValue = qualityColor(quality, hasSamples = history.isNotEmpty()),
        animationSpec = tween(durationMillis = 250),
        label = "chart_line_color",
    )

    val textMeasurer = rememberTextMeasurer()
    val axisLabelStyle = TextStyle(
        fontFamily = JetBrainsMonoFontFamily,
        fontSize = 9.sp,
        color = InkMuted,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(lineColor),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Live History",
                    style = MaterialTheme.typography.titleSmall.copy(color = InkPrimary),
                )
            }
            Text(
                text = if (alertEnabled) {
                    String.format(Locale.US, "Limit %.0f dB  ·  %d/%d", alertThresholdDb, history.size, SplStateRepository.MAX_HISTORY_POINTS)
                } else {
                    "${history.size}/${SplStateRepository.MAX_HISTORY_POINTS} samples"
                },
                style = MaterialTheme.typography.labelSmall.copy(color = InkSecondary),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(138.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics {
                        contentDescription = "Live decibel history chart showing ${history.size} recent readings"
                    },
            ) {
                val labelColumnWidth = 28.dp.toPx()
                val plotWidth = (size.width - labelColumnWidth).coerceAtLeast(1f)
                val plotTop = 6.dp.toPx()
                val plotBottom = size.height - 6.dp.toPx()
                val plotHeight = (plotBottom - plotTop).coerceAtLeast(1f)
                val maxDb = SoundMeterEngine.MAX_DB.toFloat()

                fun dbToY(db: Float): Float {
                    val norm = (db / maxDb).coerceIn(0f, 1f)
                    return plotBottom - norm * plotHeight
                }

                // Horizontal reference grid lines
                val gridLevels = listOf(30f, 60f, 90f, 120f)
                for (level in gridLevels) {
                    val y = dbToY(level)
                    drawLine(
                        color = HairlineBorder.copy(alpha = 0.55f),
                        start = Offset(0f, y),
                        end = Offset(plotWidth, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                    val layout = textMeasurer.measure(level.toInt().toString(), axisLabelStyle)
                    drawText(
                        layout,
                        topLeft = Offset(plotWidth + 6.dp.toPx(), y - layout.size.height / 2f),
                    )
                }

                // Dashed alert threshold reference line
                val thresholdY = dbToY(alertThresholdDb.toFloat())
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                drawLine(
                    color = if (alertEnabled) SplBad.copy(alpha = 0.85f) else InkMuted.copy(alpha = 0.35f),
                    start = Offset(0f, thresholdY),
                    end = Offset(plotWidth, thresholdY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = dashEffect,
                )

                // Live SPL line & gradient area fill
                if (history.size >= 2) {
                    val stepX = plotWidth / (SplStateRepository.MAX_HISTORY_POINTS - 1).toFloat()
                    val startOffsetIndex = SplStateRepository.MAX_HISTORY_POINTS - history.size

                    val linePath = Path()
                    val fillPath = Path()

                    history.forEachIndexed { idx, value ->
                        val x = (startOffsetIndex + idx) * stepX
                        val y = dbToY(value)
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, plotBottom)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }

                    val lastX = (startOffsetIndex + history.lastIndex) * stepX
                    val lastY = dbToY(history.last())
                    fillPath.lineTo(lastX, plotBottom)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(lineColor.copy(alpha = 0.30f), Color.Transparent),
                            startY = plotTop,
                            endY = plotBottom,
                        ),
                    )
                    drawPath(
                        path = linePath,
                        color = lineColor,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                    )

                    // Glowing live sample dot
                    drawCircle(
                        color = lineColor.copy(alpha = 0.32f),
                        radius = 7.dp.toPx(),
                        center = Offset(lastX, lastY),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 3.2.dp.toPx(),
                        center = Offset(lastX, lastY),
                    )
                } else if (history.size == 1) {
                    val y = dbToY(history.first())
                    drawCircle(
                        color = lineColor,
                        radius = 4.dp.toPx(),
                        center = Offset(plotWidth, y),
                    )
                }
            }

            if (history.isEmpty()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(end = 28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GraphicEq,
                        contentDescription = null,
                        tint = InkMuted,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Press Start to record live trend",
                        style = MaterialTheme.typography.bodySmall.copy(color = InkMuted),
                    )
                }
            }
        }
    }
}
