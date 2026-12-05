package com.example.service

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.AnalysisProgress
import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.LaserBeamIntensity
import com.example.domain.model.OverlayScanState
import com.example.domain.model.PendingDemoTrade
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalBuyGreen
import com.example.ui.theme.SignalSellRed
import com.example.ui.theme.SignalWaitAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TradingVisionTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun FloatingOrbLogo(
    isScanning: Boolean,
    isPaused: Boolean,
    countdownLabel: String?,
    onDrag: (dx: Float, dy: Float) -> Unit,
    onTap: () -> Unit
) {
    TradingVisionTheme {
        val transition = rememberInfiniteTransition(label = "orb_anim")
        val rotation by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isScanning) 1200 else 4200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_rotation"
        )
        val pulse by transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isScanning) 600 else 1500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orb_pulse"
        )

        val orbDesc = stringResource(R.string.overlay_logo_cd)
        Box(
            modifier = Modifier
                .size(68.dp)
                .semantics { contentDescription = orbDesc }
                .testTag("floating_ai_logo")
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x, dragAmount.y)
                    }
                }
                .clickable { onTap() },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f - 4.dp.toPx()
                val center = Offset(size.width / 2f, size.height / 2f)

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            NeonCyan.copy(alpha = 0.30f * pulse),
                            CyberViolet.copy(alpha = 0.16f * pulse),
                            Color.Transparent
                        ),
                        center = center,
                        radius = radius + 6.dp.toPx()
                    ),
                    radius = radius + 6.dp.toPx(),
                    center = center
                )

                drawCircle(
                    color = PureBlack.copy(alpha = 0.84f),
                    radius = radius - 3.dp.toPx(),
                    center = center
                )

                rotate(degrees = rotation, pivot = center) {
                    drawCircle(
                        brush = Brush.sweepGradient(
                            colors = listOf(
                                NeonCyan,
                                ElectricBlue,
                                CyberViolet,
                                if (isScanning) SignalBuyGreen else NeonCyan
                            ),
                            center = center
                        ),
                        radius = radius - 2.dp.toPx(),
                        center = center,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            (if (isPaused) SignalWaitAmber else NeonCyan).copy(alpha = 0.9f * pulse),
                            ElectricBlue.copy(alpha = 0.38f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = 16.dp.toPx()
                    ),
                    radius = 14.dp.toPx(),
                    center = center
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (isPaused) "II" else "AI",
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = JetBrainsMonoFamily
                )
                if (!countdownLabel.isNullOrBlank()) {
                    Text(
                        text = countdownLabel,
                        color = NeonCyan,
                        fontSize = 8.sp,
                        fontFamily = JetBrainsMonoFamily
                    )
                }
            }
        }
    }
}

@Composable
fun ChartLaserScanningOverlay(
    progress: AnalysisProgress,
    beamIntensity: LaserBeamIntensity,
    particlesEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    TradingVisionTheme {
        val infinite = rememberInfiniteTransition(label = "chart_laser_overlay")
        val primarySweep by infinite.animateFloat(
            initialValue = 0.04f,
            targetValue = 0.96f,
            animationSpec = infiniteRepeatable(
                animation = tween(1750, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "primary_sweep"
        )
        val reflectionPhase by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "reflection_phase"
        )
        val edgeGlow by infinite.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "edge_glow"
        )

        val alphaScale = if (beamIntensity == LaserBeamIntensity.HIGH) 1.0f else 0.72f
        val particleSeeds = remember {
            listOf(0.10f, 0.21f, 0.34f, 0.48f, 0.59f, 0.71f, 0.83f, 0.92f)
        }

        Box(modifier = modifier.fillMaxSize()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val chartTop = h * 0.07f
                val chartBottom = h * 0.91f
                val chartH = (chartBottom - chartTop).coerceAtLeast(1f)

                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            ElectricBlue.copy(alpha = 0.06f * alphaScale),
                            NeonCyan.copy(alpha = 0.03f * alphaScale),
                            CyberViolet.copy(alpha = 0.07f * alphaScale)
                        ),
                        startY = chartTop,
                        endY = chartBottom
                    ),
                    topLeft = Offset(0f, chartTop),
                    size = Size(w, chartH)
                )

                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(
                            NeonCyan.copy(alpha = 0.75f * edgeGlow * alphaScale),
                            CyberViolet.copy(alpha = 0.75f * edgeGlow * alphaScale),
                            SignalBuyGreen.copy(alpha = 0.7f * edgeGlow * alphaScale)
                        )
                    ),
                    topLeft = Offset(8.dp.toPx(), chartTop),
                    size = Size((w - 16.dp.toPx()).coerceAtLeast(1f), chartH),
                    cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                    style = Stroke(width = 2.5.dp.toPx())
                )

                val reflX = (reflectionPhase * w * 1.6f) - w * 0.3f
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            NeonCyan.copy(alpha = 0.22f * alphaScale),
                            CyberViolet.copy(alpha = 0.20f * alphaScale),
                            Color.Transparent
                        ),
                        start = Offset(reflX - 90f, chartTop),
                        end = Offset(reflX + 90f, chartBottom)
                    ),
                    start = Offset(reflX - 40f, chartTop),
                    end = Offset(reflX + 120f, chartBottom),
                    strokeWidth = 56.dp.toPx()
                )

                val beams = listOf(
                    Triple(0f, ElectricBlue, 7.dp.toPx()),
                    Triple(0.055f, NeonCyan, 9.dp.toPx()),
                    Triple(0.11f, CyberViolet, 7.dp.toPx()),
                    Triple(0.165f, SignalBuyGreen, 8.dp.toPx())
                )

                beams.forEach { (offsetFraction, beamColor, coreThickness) ->
                    val frac = (primarySweep + offsetFraction) % 1.0f
                    val y = chartTop + frac * chartH

                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                beamColor.copy(alpha = 0.36f * alphaScale),
                                beamColor.copy(alpha = 0.62f * alphaScale),
                                beamColor.copy(alpha = 0.36f * alphaScale),
                                Color.Transparent
                            ),
                            startY = y - 28.dp.toPx(),
                            endY = y + 28.dp.toPx()
                        ),
                        topLeft = Offset(8.dp.toPx(), y - 28.dp.toPx()),
                        size = Size((w - 16.dp.toPx()).coerceAtLeast(1f), 56.dp.toPx())
                    )

                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                beamColor.copy(alpha = 0.95f),
                                Color.White.copy(alpha = 0.95f),
                                beamColor.copy(alpha = 0.95f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(8.dp.toPx(), y),
                        end = Offset(w - 8.dp.toPx(), y),
                        strokeWidth = coreThickness,
                        cap = StrokeCap.Round
                    )

                    drawCircle(
                        color = beamColor.copy(alpha = 0.9f),
                        radius = 6.dp.toPx(),
                        center = Offset(12.dp.toPx(), y)
                    )
                    drawCircle(
                        color = beamColor.copy(alpha = 0.9f),
                        radius = 6.dp.toPx(),
                        center = Offset(w - 12.dp.toPx(), y)
                    )

                    if (particlesEnabled) {
                        particleSeeds.forEachIndexed { idx, xSeed ->
                            val px = w * xSeed + sin(reflectionPhase * 6.28f + idx) * 14.dp.toPx()
                            val py = y + cos(reflectionPhase * 6.28f + idx * 1.7f) * 18.dp.toPx()
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(beamColor.copy(alpha = 0.9f), Color.Transparent),
                                    center = Offset(px, py),
                                    radius = 9.dp.toPx()
                                ),
                                radius = 9.dp.toPx(),
                                center = Offset(px, py)
                            )
                            drawCircle(
                                color = Color.White,
                                radius = 2.dp.toPx(),
                                center = Offset(px, py)
                            )
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = PureBlack.copy(alpha = 0.86f),
                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.7f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 42.dp, start = 16.dp, end = 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "${(progress.stage.progress * 100).toInt()}%",
                        color = SignalBuyGreen,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    Text(
                        text = progress.stage.label,
                        color = TextPrimary,
                        style = MaterialTheme.typography.labelLarge,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Compact, non-blocking toast pill displayed briefly over the chart when a scan cannot
 * confirm a validated UP or DOWN setup. Never blocks interaction and never displays a giant WAIT panel.
 */
@Composable
fun NonBlockingErrorPill(
    message: String,
    modifier: Modifier = Modifier
) {
    TradingVisionTheme {
        Surface(
            shape = RoundedCornerShape(50),
            color = PureBlack.copy(alpha = 0.92f),
            border = BorderStroke(1.2.dp, SignalSellRed.copy(alpha = 0.75f)),
            shadowElevation = 10.dp,
            modifier = modifier
                .widthIn(max = 320.dp)
                .testTag("non_blocking_error_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = "Analysis error",
                    tint = SignalSellRed,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = message,
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Strictly Analysis-Only floating overlay panel:
 * - Shows smooth scanning progress during SCANNING / ANALYZING
 * - Shows ONLY clean UP or DOWN result card (arrow + UP/DOWN + confidence % + timestamp + discreet VIEW ANALYSIS)
 * - Auto-collapses after exact 2,000 ms (bound strictly to scanId) back to the floating AI logo
 */
@Composable
fun FloatingAnalysisPanel(
    progress: AnalysisProgress,
    isScanning: Boolean,
    isPaused: Boolean,
    latestResult: TradingSignalResult?,
    latestDiagnosticResult: TradingSignalResult?,
    isBackgroundMonitoring: Boolean = false,
    monitoringMessage: String? = null,
    pendingDemoTrade: PendingDemoTrade? = null,
    manualConfirmPrompt: AutoTradeDecision.ManualConfirmationRequired? = null,
    errorMessage: String?,
    settings: UserSettings = UserSettings(),
    sessionState: AutoTradeSessionState = AutoTradeSessionState(),
    overlayState: OverlayScanState = OverlayScanState.IDLE,
    autoCollapseMillis: Long = 2_000L,
    onAutoCollapse: (Long) -> Unit = {},
    onTryAgain: () -> Unit = {},
    onCancelScan: () -> Unit = {},
    onTogglePause: () -> Unit = {},
    onMinimize: () -> Unit = {},
    onStopService: () -> Unit = {},
    onViewDetails: (Long) -> Unit = {},
    onUpdateTradeAmount: (Double) -> Unit = {},
    onUpdateLossLimit: (Double) -> Unit = {},
    onToggleAutoTrade: (Boolean) -> Unit = {},
    onConfirmRealMoney: (Boolean) -> Unit = {},
    onUpdateMinSignalStrength: (Int) -> Unit = {},
    onStartNewAutoTradeSession: () -> Unit = {},
    onEmergencyStopAutoTrade: () -> Unit = {},
    onConfirmManualRealTrade: (AutoTradeDecision.ManualConfirmationRequired) -> Unit = {},
    onDismissManualRealTrade: () -> Unit = {},
    onSetPanelFocusable: (Boolean) -> Unit = {}
) {
    val validatedSignal = latestResult?.takeIf {
        it.isConfirmedEntrySetup &&
            (it.direction == SignalDirection.BUY_UP || it.direction == SignalDirection.SELL_DOWN)
    }

    // Lifecycle-aware, scanId-bound 2-second auto-collapse timer
    LaunchedEffect(validatedSignal?.scanId, validatedSignal?.timestampMillis, autoCollapseMillis) {
        if (!isScanning && validatedSignal != null && autoCollapseMillis > 0L) {
            delay(autoCollapseMillis)
            onAutoCollapse(validatedSignal.scanId)
        }
    }

    val isCollapsing = overlayState == OverlayScanState.COLLAPSING
    val collapseAlpha by animateFloatAsState(
        targetValue = if (isCollapsing) 0f else 1f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "panel_collapse_alpha"
    )
    val collapseScale by animateFloatAsState(
        targetValue = if (isCollapsing) 0.88f else 1f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "panel_collapse_scale"
    )

    TradingVisionTheme {
        Surface(
            modifier = Modifier
                .widthIn(min = 296.dp, max = 356.dp)
                .padding(8.dp)
                .graphicsLayer {
                    alpha = collapseAlpha
                    scaleX = collapseScale
                    scaleY = collapseScale
                },
            shape = RoundedCornerShape(26.dp),
            color = PureBlack.copy(alpha = 0.94f),
            border = BorderStroke(
                width = 1.4.dp,
                brush = Brush.linearGradient(listOf(NeonCyan.copy(alpha = 0.75f), CyberViolet.copy(alpha = 0.75f)))
            ),
            shadowElevation = 20.dp
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isScanning) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = GlassSurfaceElevated,
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.55f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "ANALYZING CHART...",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = NeonCyan
                                )
                                Text(
                                    text = "${(progress.stage.progress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = SignalBuyGreen
                                )
                            }
                            LinearProgressIndicator(
                                progress = { progress.stage.progress.coerceIn(0.08f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = NeonCyan,
                                trackColor = GlassSurface
                            )
                            OutlinedButton(
                                onClick = onCancelScan,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("overlay_cancel_scan_button"),
                                border = BorderStroke(1.dp, SignalWaitAmber),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalWaitAmber),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("CANCEL", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }
                        }
                    }
                } else if (validatedSignal != null) {
                    FloatingSignalResultCard(
                        result = validatedSignal,
                        onViewAnalysis = {
                            val targetId = validatedSignal.id.takeIf { it > 0L }
                                ?: latestDiagnosticResult?.id
                                ?: 0L
                            if (targetId > 0L) onViewDetails(targetId)
                        }
                    )
                } else {
                    val errText = errorMessage?.takeIf { it.isNotBlank() }
                        ?: latestDiagnosticResult?.shortDecisionReason?.takeIf { it.isNotBlank() }
                        ?: if (isPaused) "Analysis paused" else "Unable to confirm setup — tap AI logo to retry"
                    TechnicalErrorIndicatorCard(
                        errorText = errText,
                        onDismiss = onMinimize
                    )
                }
            }
        }
    }
}

/**
 * Clean, futuristic Hero Result Screen displaying ONLY:
 * - Large animated UP (green) or DOWN (red) arrow
 * - Large UP or DOWN text
 * - Signal confidence percentage
 * - Small signal timestamp
 * - Discreet VIEW ANALYSIS link (for full diagnostics inside app)
 */
@Composable
fun FloatingSignalResultCard(
    result: TradingSignalResult,
    onViewAnalysis: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isUp = result.direction == SignalDirection.BUY_UP
    val signalColor = if (isUp) SignalBuyGreen else SignalSellRed
    val confidencePct = (result.confidencePercent.takeIf { it > 0 } ?: result.signalScore).coerceIn(0, 100)
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val timeLabel = remember(result.timestampMillis) {
        timeFormatter.format(Date(result.timestampMillis))
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("clean_main_signal_panel"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HeroDirectionalSignalBanner(
            isUp = isUp,
            signalColor = signalColor,
            confidencePercent = confidencePct,
            timestampText = timeLabel
        )

        if (result.id > 0L) {
            TextButton(
                onClick = onViewAnalysis,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("result_view_details_icon")
            ) {
                Icon(
                    imageVector = Icons.Default.Insights,
                    contentDescription = "View technical analysis",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "VIEW ANALYSIS",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }
}

/**
 * Compact Technical Error Indicator displayed when chart data is inconclusive, missing,
 * or corrupted. Never fabricates UP/DOWN and never shows a large WAIT card.
 */
@Composable
fun TechnicalErrorIndicatorCard(
    errorText: String,
    onDismiss: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SignalSellRed.copy(alpha = 0.10f),
        border = BorderStroke(1.2.dp, SignalSellRed.copy(alpha = 0.65f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("chart_error_indicator")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = "Chart analysis inconclusive",
                tint = SignalSellRed,
                modifier = Modifier.size(20.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "NO VALID SIGNAL",
                    color = SignalSellRed,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 11.sp
                )
                Text(
                    text = errorText,
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Dismiss notice",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun HeroDirectionalSignalBanner(
    isUp: Boolean,
    signalColor: Color,
    confidencePercent: Int,
    timestampText: String
) {
    val infinite = rememberInfiniteTransition(label = "hero_signal_anim")
    val pulseScale by infinite.animateFloat(
        initialValue = 0.93f,
        targetValue = 1.11f,
        animationSpec = infiniteRepeatable(
            animation = tween(780, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_pulse_scale"
    )
    val glowAlpha by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(920, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_glow_alpha"
    )
    val particlePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "hero_particle_phase"
    )
    val particleSeeds = remember {
        listOf(0.08f, 0.18f, 0.29f, 0.42f, 0.56f, 0.69f, 0.81f, 0.92f)
    }

    val topGradientColor = if (isUp) Color(0xFF0A472A) else Color(0xFF4A0D1D)
    val bottomGradientColor = if (isUp) Color(0xFF031A0F) else Color(0xFF1A040A)
    val heroText = if (isUp) "UP" else "DOWN"
    val heroIcon = if (isUp) Icons.Default.ArrowUpward else Icons.Default.ArrowDownward

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = bottomGradientColor,
        border = BorderStroke(2.6.dp, signalColor.copy(alpha = glowAlpha)),
        shadowElevation = 18.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hero_signal_banner")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(topGradientColor, bottomGradientColor)
                    )
                )

                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            signalColor.copy(alpha = 0.48f * glowAlpha),
                            signalColor.copy(alpha = 0.16f * glowAlpha),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.5f, h * 0.44f),
                        radius = w * 0.70f
                    )
                )

                particleSeeds.forEachIndexed { idx, xRatio ->
                    val localPhase = (particlePhase + idx * 0.13f) % 1f
                    val py = if (isUp) h * (1f - localPhase) else h * localPhase
                    val px = w * xRatio + sin(localPhase * 6.28f + idx) * 10.dp.toPx()
                    val alpha = (1f - abs(localPhase - 0.5f) * 2f).coerceIn(0.20f, 0.96f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(signalColor.copy(alpha = alpha * 0.95f), Color.Transparent),
                            center = Offset(px, py),
                            radius = 12.dp.toPx()
                        ),
                        radius = 12.dp.toPx(),
                        center = Offset(px, py)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = alpha),
                        radius = 2.4.dp.toPx(),
                        center = Offset(px, py)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = signalColor.copy(alpha = 0.28f),
                    border = BorderStroke(2.4.dp, signalColor.copy(alpha = glowAlpha)),
                    modifier = Modifier
                        .size(82.dp)
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = heroIcon,
                            contentDescription = "$heroText signal",
                            tint = Color.White,
                            modifier = Modifier.size(54.dp)
                        )
                    }
                }

                Text(
                    text = heroText,
                    color = signalColor,
                    fontSize = 46.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 3.sp
                )

                Text(
                    text = "$confidencePercent%",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = JetBrainsMonoFamily,
                    modifier = Modifier.testTag("signal_confidence_text")
                )

                Text(
                    text = timestampText,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMonoFamily,
                    modifier = Modifier.testTag("signal_timestamp_text")
                )
            }
        }
    }
}

