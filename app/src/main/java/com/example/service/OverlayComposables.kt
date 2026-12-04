package com.example.service

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Minimize
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.domain.model.OrderExecutionState
import com.example.domain.model.PendingDemoTrade
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalBuyGreen
import com.example.ui.theme.SignalSellRed
import com.example.ui.theme.SignalWaitAmber
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TradingVisionTheme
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
                animation = tween(if (isScanning) 1400 else 4200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_rotation"
        )
        val pulse by transition.animateFloat(
            initialValue = 0.55f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isScanning) 650 else 1500, easing = FastOutSlowInEasing),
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

@Composable
fun FloatingAnalysisPanel(
    progress: AnalysisProgress,
    isScanning: Boolean,
    isPaused: Boolean,
    latestResult: TradingSignalResult?,
    latestDiagnosticResult: TradingSignalResult?,
    isBackgroundMonitoring: Boolean,
    monitoringMessage: String?,
    pendingDemoTrade: PendingDemoTrade?,
    manualConfirmPrompt: AutoTradeDecision.ManualConfirmationRequired?,
    errorMessage: String?,
    settings: UserSettings,
    sessionState: AutoTradeSessionState,
    onTryAgain: () -> Unit,
    onCancelScan: () -> Unit,
    onTogglePause: () -> Unit,
    onMinimize: () -> Unit,
    onStopService: () -> Unit,
    onViewDetails: (Long) -> Unit,
    onUpdateTradeAmount: (Double) -> Unit,
    onUpdateLossLimit: (Double) -> Unit,
    onToggleAutoTrade: (Boolean) -> Unit,
    onConfirmRealMoney: (Boolean) -> Unit,
    onUpdateMinSignalStrength: (Int) -> Unit,
    onStartNewAutoTradeSession: () -> Unit,
    onEmergencyStopAutoTrade: () -> Unit,
    onConfirmManualRealTrade: (AutoTradeDecision.ManualConfirmationRequired) -> Unit,
    onDismissManualRealTrade: () -> Unit,
    onSetPanelFocusable: (Boolean) -> Unit = {}
) {
    var showAutoTradeSettingsModal by remember { mutableStateOf(false) }

    TradingVisionTheme {
        Surface(
            modifier = Modifier
                .widthIn(min = 316.dp, max = 368.dp)
                .padding(8.dp),
            shape = RoundedCornerShape(26.dp),
            color = PureBlack.copy(alpha = 0.92f),
            border = BorderStroke(
                width = 1.4.dp,
                brush = Brush.linearGradient(listOf(NeonCyan.copy(alpha = 0.75f), CyberViolet.copy(alpha = 0.75f)))
            ),
            shadowElevation = 20.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Minimal futuristic top bar (with discreet hidden VIEW DETAILS icon when diagnostics exist)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "AI TRADING VISION",
                        style = MaterialTheme.typography.labelLarge,
                        color = NeonCyan,
                        fontWeight = FontWeight.Bold
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val diagTargetId = latestResult?.id ?: latestDiagnosticResult?.id
                        if (diagTargetId != null && diagTargetId > 0L) {
                            IconButton(
                                onClick = { onViewDetails(diagTargetId) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("result_view_details_icon")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Insights,
                                    contentDescription = "View technical details",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = onTogglePause,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("overlay_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (isPaused) "Resume analysis" else "Pause analysis",
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onMinimize,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("overlay_minimize_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Minimize,
                                contentDescription = "Minimize floating panel",
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = onStopService,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("overlay_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close floating assistant",
                                tint = SignalSellRed,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (showAutoTradeSettingsModal) {
                    AutoTradeSettingsDialog(
                        settings = settings,
                        sessionState = sessionState,
                        onUpdateTradeAmount = onUpdateTradeAmount,
                        onUpdateLossLimit = onUpdateLossLimit,
                        onToggleAutoTrade = onToggleAutoTrade,
                        onConfirmRealMoney = onConfirmRealMoney,
                        onUpdateMinSignalStrength = onUpdateMinSignalStrength,
                        onStartNewSession = onStartNewAutoTradeSession,
                        onEmergencyStop = onEmergencyStopAutoTrade,
                        onDismiss = {
                            showAutoTradeSettingsModal = false
                            onSetPanelFocusable(false)
                        }
                    )
                } else {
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
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("SCANNING CHART...", style = MaterialTheme.typography.labelLarge, color = NeonCyan)
                                    Text("${(progress.stage.progress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, color = SignalBuyGreen)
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
                                    Text("CANCEL SCAN", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                }
                            }
                        }
                    }

                    if (!errorMessage.isNullOrBlank() && !isScanning) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = SignalSellRed.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, SignalSellRed.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("SCAN INTERRUPTED", style = MaterialTheme.typography.labelLarge, color = SignalSellRed)
                                Text(errorMessage, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            }
                        }
                    }

                    // Active Auto Trade / Execution Verification / Session Loss Limit Status Card
                    if (settings.autoTradeEnabled ||
                        sessionState.sessionLossLimitReached ||
                        pendingDemoTrade != null ||
                        sessionState.latestExecution != null
                    ) {
                        FloatingAutoTradeStatusCard(
                            settings = settings,
                            sessionState = sessionState,
                            pendingDemoTrade = pendingDemoTrade,
                            onStartNewSession = onStartNewAutoTradeSession,
                            onStopAutoTrade = onEmergencyStopAutoTrade
                        )
                    }

                    if (manualConfirmPrompt != null) {
                        ManualRealTradeConfirmCard(
                            prompt = manualConfirmPrompt,
                            onConfirm = { onConfirmManualRealTrade(manualConfirmPrompt) },
                            onDismiss = onDismissManualRealTrade
                        )
                    }

                    // Main Clean Signal Area (ONLY UP / DOWN hero card OR silent monitoring state + ONLY TWO BUTTONS)
                    if (!isScanning) {
                        val validDirectional = latestResult?.takeIf {
                            it.direction == SignalDirection.BUY_UP || it.direction == SignalDirection.SELL_DOWN
                        }
                        if (validDirectional != null) {
                            FloatingSignalResultCard(
                                result = validDirectional,
                                onTryAgain = onTryAgain,
                                onOpenAutoTrade = {
                                    onSetPanelFocusable(true)
                                    showAutoTradeSettingsModal = true
                                }
                            )
                        } else {
                            SilentBackgroundMonitoringCard(
                                isPaused = isPaused,
                                isMonitoring = isBackgroundMonitoring || settings.autoTradeEnabled,
                                statusText = monitoringMessage,
                                onTryAgain = onTryAgain,
                                onOpenAutoTrade = {
                                    onSetPanelFocusable(true)
                                    showAutoTradeSettingsModal = true
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Clean, futuristic Hero Result Screen displaying ONLY:
 * - Animated neon green UP or neon red DOWN directional signal (zero technical clutter)
 * - Two primary bottom buttons: TRY AGAIN & AUTO TRADE
 */
@Composable
fun FloatingSignalResultCard(
    result: TradingSignalResult,
    onTryAgain: () -> Unit,
    onOpenAutoTrade: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUp = result.direction == SignalDirection.BUY_UP
    val signalColor = if (isUp) SignalBuyGreen else SignalSellRed

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("clean_main_signal_panel"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        HeroDirectionalSignalBanner(
            isUp = isUp,
            signalColor = signalColor
        )
        TwoMainActionButtons(
            accentColor = signalColor,
            onTryAgain = onTryAgain,
            onOpenAutoTrade = onOpenAutoTrade
        )
    }
}

@Composable
fun SilentBackgroundMonitoringCard(
    isPaused: Boolean,
    isMonitoring: Boolean,
    statusText: String?,
    onTryAgain: () -> Unit,
    onOpenAutoTrade: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "silent_monitor")
    val pulse by infinite.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1300, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "monitor_pulse"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("silent_monitoring_panel"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF0A121C),
            border = BorderStroke(1.6.dp, NeonCyan.copy(alpha = 0.55f * pulse)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                NeonCyan.copy(alpha = 0.24f * pulse),
                                ElectricBlue.copy(alpha = 0.08f * pulse),
                                Color.Transparent
                            ),
                            center = center,
                            radius = size.minDimension * 0.65f
                        ),
                        radius = size.minDimension * 0.65f,
                        center = center
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = NeonCyan.copy(alpha = 0.16f),
                        border = BorderStroke(1.5.dp, NeonCyan.copy(alpha = pulse)),
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.AutoMode,
                                contentDescription = "Background chart monitoring",
                                tint = NeonCyan,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Text(
                        text = when {
                            isPaused -> "MONITORING PAUSED"
                            isMonitoring -> "MONITORING CHART..."
                            else -> "READY TO SCAN"
                        },
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = statusText ?: "Scanning silently until a clean UP / DOWN setup appears.",
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp
                    )
                }
            }
        }

        TwoMainActionButtons(
            accentColor = NeonCyan,
            onTryAgain = onTryAgain,
            onOpenAutoTrade = onOpenAutoTrade
        )
    }
}

@Composable
private fun TwoMainActionButtons(
    accentColor: Color,
    onTryAgain: () -> Unit,
    onOpenAutoTrade: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("main_two_buttons_row"),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Button(
            onClick = onTryAgain,
            modifier = Modifier
                .weight(1f)
                .height(54.dp)
                .testTag("result_try_again_button"),
            colors = ButtonDefaults.buttonColors(
                containerColor = accentColor,
                contentColor = PureBlack
            ),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "TRY AGAIN",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        OutlinedButton(
            onClick = onOpenAutoTrade,
            modifier = Modifier
                .weight(1f)
                .height(54.dp)
                .testTag("result_auto_trade_button"),
            border = BorderStroke(1.5.dp, NeonCyan.copy(alpha = 0.85f)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = GlassSurfaceElevated,
                contentColor = NeonCyan
            ),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AutoMode,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "AUTO TRADE",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun HeroDirectionalSignalBanner(
    isUp: Boolean,
    signalColor: Color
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
                .height(210.dp),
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
                        center = Offset(w * 0.5f, h * 0.48f),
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = signalColor.copy(alpha = 0.28f),
                    border = BorderStroke(2.4.dp, signalColor.copy(alpha = glowAlpha)),
                    modifier = Modifier
                        .size(92.dp)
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
                            modifier = Modifier.size(62.dp)
                        )
                    }
                }

                Text(
                    text = heroText,
                    color = signalColor,
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 3.sp
                )
            }
        }
    }
}

@Composable
fun FloatingAutoTradeStatusCard(
    settings: UserSettings,
    sessionState: AutoTradeSessionState,
    pendingDemoTrade: PendingDemoTrade?,
    onStartNewSession: () -> Unit,
    onStopAutoTrade: () -> Unit,
    modifier: Modifier = Modifier
) {
    val exec = sessionState.activeExecution ?: sessionState.latestExecution
    val limitHit = sessionState.sessionLossLimitReached
    val isRejected = exec?.state == OrderExecutionState.EXECUTION_REJECTED
    val isUnverified = exec?.state == OrderExecutionState.RESULT_NOT_VERIFIED
    val borderColor = when {
        limitHit || isRejected -> SignalSellRed
        isUnverified -> SignalWaitAmber
        settings.isDemoMode -> SignalBuyGreen
        else -> SignalWaitAmber
    }
    val pnlPrefix = if (sessionState.cumulativeSessionPnlUsd >= 0) "+" else "-"
    val pnlFormatted = "$pnlPrefix$${String.format(Locale.US, "%.2f", abs(sessionState.cumulativeSessionPnlUsd))}"
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    val entryTimeText = exec?.confirmedEntryTimeMillis?.let { timeFormatter.format(Date(it)) }
        ?: pendingDemoTrade?.let { timeFormatter.format(Date(it.openedAtMillis)) }
        ?: "--"

    val tradePnlText = when {
        exec == null -> "--"
        exec.state == OrderExecutionState.RESULT_NOT_VERIFIED -> "$0.00 (RESULT NOT VERIFIED)"
        exec.verifiedPnlUsd != null -> {
            val prefix = if (exec.verifiedPnlUsd >= 0) "+" else "-"
            "$prefix$${String.format(Locale.US, "%.2f", abs(exec.verifiedPnlUsd))}"
        }
        exec.state == OrderExecutionState.EXECUTION_REJECTED -> "$0.00 (NOT EXECUTED)"
        else -> "Pending expiry"
    }

    val headerTitle = when {
        limitHit -> "SESSION LOSS LIMIT REACHED"
        exec?.state == OrderExecutionState.EXECUTION_REJECTED -> "ORDER NOT EXECUTED"
        exec?.state == OrderExecutionState.RESULT_NOT_VERIFIED -> "RESULT NOT VERIFIED"
        exec?.state == OrderExecutionState.TRADE_ACTIVE || exec?.state == OrderExecutionState.EXECUTION_CONFIRMED -> "TRADE PLACED"
        exec?.state == OrderExecutionState.TRADE_RESULT_CONFIRMED -> "TRADE RESULT CONFIRMED"
        settings.autoTradeEnabled -> "AUTO TRADING ACTIVE"
        else -> "EXECUTION STATUS"
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = GlassSurfaceElevated,
        border = BorderStroke(1.3.dp, borderColor.copy(alpha = 0.8f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("floating_auto_trade_status_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.labelLarge,
                    color = borderColor,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 11.sp
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = borderColor.copy(alpha = 0.18f),
                    border = BorderStroke(1.dp, borderColor.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = if (settings.isDemoMode) "DEMO MODE" else "REAL MODE",
                        style = MaterialTheme.typography.labelSmall,
                        color = borderColor,
                        fontWeight = FontWeight.Bold,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            SignalMetricRow("EXECUTION STATE", exec?.state?.label ?: "MONITORING")
            SignalMetricRow("EXECUTION STATUS", exec?.statusBanner ?: sessionState.nextSignalStatus)
            if (exec != null) {
                SignalMetricRow("ORDER ACTION", "${exec.mappedAction} • ${exec.assetName}")
                SignalMetricRow("ACTUAL TRADE AMOUNT", "$${String.format(Locale.US, "%.2f", exec.tradeAmountUsd)}")
                SignalMetricRow("CONFIRMED ENTRY TIME", entryTimeText)
                SignalMetricRow("CONFIRMED EXPIRY", exec.confirmedExpiryLabel)
                SignalMetricRow("ACTUAL TRADE P/L", tradePnlText)
                if (!exec.failureReason.isNullOrBlank()) {
                    SignalMetricRow("FAILURE REASON", exec.failureReason)
                }
            } else {
                SignalMetricRow("CURRENT ASSET", sessionState.currentAsset)
                SignalMetricRow("CURRENT TIMEFRAME", sessionState.currentTimeframe)
                SignalMetricRow("TRADE EXPIRY", sessionState.currentExpiry)
                SignalMetricRow("TRADE AMOUNT", "$${String.format(Locale.US, "%.2f", settings.maxTradeAmountUsd)}")
            }
            SignalMetricRow("SESSION LOSS LIMIT", "$${String.format(Locale.US, "%.2f", settings.dailyLossLimitUsd)}")
            SignalMetricRow("CUMULATIVE SESSION P/L", pnlFormatted)
            SignalMetricRow("TRADES / CONSEC LOSS", "${sessionState.tradesExecuted} • ${sessionState.consecutiveLosses}/${settings.maxConsecutiveLosses}")

            Spacer(Modifier.height(2.dp))
            if (limitHit) {
                Button(
                    onClick = onStartNewSession,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("status_start_new_session_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = PureBlack),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("START NEW SESSION", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            } else {
                Button(
                    onClick = onStopAutoTrade,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("status_stop_auto_trade_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = SignalSellRed, contentColor = TextPrimary),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("STOP AUTO TRADE", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoTradeSettingsDialog(
    settings: UserSettings,
    sessionState: AutoTradeSessionState,
    onUpdateTradeAmount: (Double) -> Unit,
    onUpdateLossLimit: (Double) -> Unit,
    onToggleAutoTrade: (Boolean) -> Unit,
    onConfirmRealMoney: (Boolean) -> Unit,
    onUpdateMinSignalStrength: (Int) -> Unit,
    onStartNewSession: () -> Unit,
    onEmergencyStop: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showRealMoneyConfirmStep by remember { mutableStateOf(false) }

    val pnlPrefix = if (sessionState.cumulativeSessionPnlUsd >= 0) "+" else "-"
    val pnlFormatted = "$pnlPrefix$${String.format(Locale.US, "%.2f", abs(sessionState.cumulativeSessionPnlUsd))}"

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = GlassSurface,
        border = BorderStroke(1.4.dp, NeonCyan.copy(alpha = 0.7f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("auto_trade_settings_dialog")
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
                    text = "AUTO TRADE SETTINGS",
                    style = MaterialTheme.typography.titleMedium,
                    color = NeonCyan,
                    fontWeight = FontWeight.ExtraBold
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("auto_trade_dialog_close")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close Auto Trade settings", tint = TextPrimary)
                }
            }

            if (sessionState.sessionLossLimitReached) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SignalSellRed.copy(alpha = 0.16f),
                    border = BorderStroke(1.2.dp, SignalSellRed)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "SESSION LOSS LIMIT REACHED",
                            color = SignalSellRed,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Cumulative session net loss reached $${String.format(Locale.US, "%.2f", settings.dailyLossLimitUsd)}. Auto Trade stays locked until you manually start a new session.",
                            color = TextPrimary,
                            fontSize = 11.sp
                        )
                        Button(
                            onClick = onStartNewSession,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("auto_trade_new_session_button"),
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = PureBlack),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("START NEW SESSION", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }

            // Status Readout Card
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GlassSurfaceElevated,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SignalMetricRow("AUTO TRADE", if (settings.autoTradeEnabled) "ON" else "OFF")
                    SignalMetricRow("TRADE AMOUNT", "$${String.format(Locale.US, "%.2f", settings.maxTradeAmountUsd)} (Fixed)")
                    SignalMetricRow("SESSION LOSS LIMIT", "$${String.format(Locale.US, "%.2f", settings.dailyLossLimitUsd)}")
                    SignalMetricRow("CUMULATIVE SESSION P/L", pnlFormatted)
                    SignalMetricRow("TRADES EXECUTED", "${sessionState.tradesExecuted}")
                    SignalMetricRow("CONSECUTIVE LOSSES", "${sessionState.consecutiveLosses} / ${settings.maxConsecutiveLosses}")
                }
            }

            Text("Trade Amount (Fixed — No Martingale)", style = MaterialTheme.typography.labelLarge, color = TextPrimary, fontSize = 12.sp)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(1.0, 2.0, 5.0, 10.0, 25.0).forEach { amt ->
                    SettingPillButton(
                        label = "$${amt.toInt()}",
                        selected = abs(settings.maxTradeAmountUsd - amt) < 0.01,
                        accent = NeonCyan,
                        tag = "trade_amount_${amt.toInt()}",
                        onClick = { onUpdateTradeAmount(amt) }
                    )
                }
            }

            Text("Max Total Session Loss Limit (Cumulative)", style = MaterialTheme.typography.labelLarge, color = TextPrimary, fontSize = 12.sp)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(1.0, 2.0, 3.0).forEach { lim ->
                    SettingPillButton(
                        label = "$${lim.toInt()}",
                        selected = abs(settings.dailyLossLimitUsd - lim) < 0.01,
                        accent = SignalSellRed,
                        tag = "loss_limit_${lim.toInt()}",
                        onClick = { onUpdateLossLimit(lim) }
                    )
                }
            }

            Text("Trading Mode", style = MaterialTheme.typography.labelLarge, color = TextPrimary, fontSize = 12.sp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingPillButton(
                    label = "DEMO MODE (SAFE)",
                    selected = settings.isDemoMode,
                    accent = SignalBuyGreen,
                    tag = "mode_demo_button",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showRealMoneyConfirmStep = false
                        onConfirmRealMoney(false)
                    }
                )
                SettingPillButton(
                    label = "REAL MONEY",
                    selected = !settings.isDemoMode && settings.realMoneyConfirmed,
                    accent = SignalWaitAmber,
                    tag = "mode_real_button",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (settings.isDemoMode || !settings.realMoneyConfirmed) {
                            showRealMoneyConfirmStep = true
                        }
                    }
                )
            }

            if (showRealMoneyConfirmStep) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SignalWaitAmber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, SignalWaitAmber)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = SignalWaitAmber, modifier = Modifier.size(16.dp))
                            Text("Confirm Real Money Mode", color = SignalWaitAmber, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Text(
                            text = "Real money trading carries capital loss risk. Without an official broker API connection, orders require manual confirmation and will never simulate taps or report false fills.",
                            color = TextPrimary,
                            fontSize = 11.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onConfirmRealMoney(true)
                                    showRealMoneyConfirmStep = false
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("confirm_real_money_button"),
                                colors = ButtonDefaults.buttonColors(containerColor = SignalWaitAmber, contentColor = PureBlack),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("CONFIRM REAL", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = { showRealMoneyConfirmStep = false },
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("KEEP DEMO", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            Text("Min Auto Trade Signal Strength (Default 65/100)", style = MaterialTheme.typography.labelLarge, color = TextPrimary, fontSize = 12.sp)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(65, 70, 75, 80).forEach { threshold ->
                    SettingPillButton(
                        label = "$threshold/100",
                        selected = settings.minAutoTradeSignalStrength == threshold,
                        accent = CyberViolet,
                        tag = "min_score_$threshold",
                        onClick = { onUpdateMinSignalStrength(threshold) }
                    )
                }
            }

            HorizontalDivider(color = GlassBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { onToggleAutoTrade(!settings.autoTradeEnabled) },
                    enabled = !sessionState.sessionLossLimitReached,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("auto_trade_toggle_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (settings.autoTradeEnabled) SignalWaitAmber else SignalBuyGreen,
                        contentColor = PureBlack
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = if (settings.autoTradeEnabled) "PAUSE AUTO TRADE" else "START AUTO TRADE",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                }
                OutlinedButton(
                    onClick = {
                        onEmergencyStop()
                        onDismiss()
                    },
                    modifier = Modifier
                        .height(50.dp)
                        .testTag("auto_trade_emergency_stop_button"),
                    border = BorderStroke(1.2.dp, SignalSellRed),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalSellRed),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("STOP", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ManualRealTradeConfirmCard(
    prompt: AutoTradeDecision.ManualConfirmationRequired,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SignalWaitAmber.copy(alpha = 0.14f),
        border = BorderStroke(1.2.dp, SignalWaitAmber),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("manual_real_trade_confirm_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "MANUAL EXECUTION CONFIRMATION",
                style = MaterialTheme.typography.labelLarge,
                color = SignalWaitAmber,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = prompt.reason,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                fontSize = 11.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = SignalWaitAmber, contentColor = PureBlack),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("LOG CONFIRMED", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("DISMISS", fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun SettingPillButton(
    label: String,
    selected: Boolean,
    accent: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accent.copy(alpha = 0.24f) else GlassSurfaceElevated,
        border = BorderStroke(1.2.dp, if (selected) accent else GlassBorder),
        modifier = modifier
            .height(48.dp)
            .clickable { onClick() }
            .testTag(tag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        ) {
            Text(
                text = label,
                color = if (selected) accent else TextPrimary,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                fontSize = 12.sp,
                fontFamily = JetBrainsMonoFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SignalMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            fontSize = 11.sp
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
