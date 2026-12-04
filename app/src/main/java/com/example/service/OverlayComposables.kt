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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HourglassTop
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.LaserBeamIntensity
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalBuyGreen
import com.example.ui.theme.SignalNeutralGray
import com.example.ui.theme.SignalSellRed
import com.example.ui.theme.SignalWaitAmber
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TradingVisionTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

/**
 * Full-chart transparent holographic laser scanner rendered directly above the active chart
 * without intercepting touches or modifying the underlying trading application.
 */
@Composable
fun ChartLaserScanningOverlay(
    progress: AnalysisProgress,
    beamIntensity: LaserBeamIntensity,
    particlesEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    TradingVisionTheme {
        val infinite = rememberInfiniteTransition(label = "chart_laser_overlay")
        // Continuous top-to-bottom sweep across the chart area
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

                // 1. Transparent holographic scanning veil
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

                // 2. Glowing chart boundary edges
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

                // 3. Animated diagonal holographic light reflections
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

                // 4. Multiple thick horizontal neon laser beams (Blue, Cyan, Purple, Green) sweeping top -> bottom
                val beams = listOf(
                    Triple(0f, ElectricBlue, 7.dp.toPx()),
                    Triple(0.055f, NeonCyan, 9.dp.toPx()),
                    Triple(0.11f, CyberViolet, 7.dp.toPx()),
                    Triple(0.165f, SignalBuyGreen, 8.dp.toPx())
                )

                beams.forEach { (offsetFraction, beamColor, coreThickness) ->
                    val frac = (primarySweep + offsetFraction) % 1.0f
                    val y = chartTop + frac * chartH

                    // Wide neon halo glow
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

                    // Thick bright horizontal laser beam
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

                    // Glowing edge anchors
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

                    // Light particles trailing the active beam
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

            // Live stage telemetry chip pinned cleanly at top edge without hiding the chart candles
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
    errorMessage: String?,
    settings: UserSettings,
    onScanNow: () -> Unit,
    onCancelScan: () -> Unit,
    onTogglePause: () -> Unit,
    onMinimize: () -> Unit,
    onStopService: () -> Unit,
    onViewDetails: (Long) -> Unit,
    onDismissResultOk: () -> Unit,
    onManualCorrection: (asset: String?, timeframe: ChartTimeframe?, expiry: String?) -> Unit = { _, _, _ -> },
    onSetPanelFocusable: (Boolean) -> Unit = {}
) {
    TradingVisionTheme {
        Surface(
            modifier = Modifier
                .widthIn(min = 310.dp, max = 360.dp)
                .padding(8.dp),
            shape = RoundedCornerShape(24.dp),
            color = PureBlack.copy(alpha = 0.90f),
            border = BorderStroke(
                width = 1.2.dp,
                brush = Brush.linearGradient(listOf(NeonCyan.copy(alpha = 0.7f), CyberViolet.copy(alpha = 0.7f)))
            ),
            shadowElevation = 18.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header Row (Zero manual asset/timeframe selectors)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "AI TRADING VISION",
                            style = MaterialTheme.typography.labelLarge,
                            color = NeonCyan
                        )
                        Text(
                            text = if (settings.isDemoMode) {
                                "AUTO-DETECT • DEMO MODE"
                            } else {
                                "AUTO-DETECT • LIVE VISION"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontSize = 9.sp
                        )
                    }
                    Row {
                        IconButton(
                            onClick = onTogglePause,
                            modifier = Modifier.size(40.dp).testTag("overlay_pause_button")
                        ) {
                            Icon(
                                imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (isPaused) "Resume analysis" else "Pause analysis",
                                tint = TextPrimary
                            )
                        }
                        IconButton(
                            onClick = onMinimize,
                            modifier = Modifier.size(40.dp).testTag("overlay_minimize_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Minimize,
                                contentDescription = "Minimize to floating logo",
                                tint = TextPrimary
                            )
                        }
                        IconButton(
                            onClick = onStopService,
                            modifier = Modifier.size(40.dp).testTag("overlay_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close floating assistant",
                                tint = SignalSellRed
                            )
                        }
                    }
                }

                // Compact live progress HUD while chart laser beams are running over the screen
                if (isScanning) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = GlassSurfaceElevated,
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.55f))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("SCANNING ACTIVE CHART", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                                Text("${(progress.stage.progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = SignalBuyGreen)
                            }
                            LinearProgressIndicator(
                                progress = { progress.stage.progress.coerceIn(0.06f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = NeonCyan,
                                trackColor = GlassSurface
                            )
                            Text(progress.detail, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            OutlinedButton(
                                onClick = onCancelScan,
                                modifier = Modifier.fillMaxWidth().height(40.dp).testTag("overlay_cancel_scan_button"),
                                border = BorderStroke(1.dp, SignalWaitAmber),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalWaitAmber),
                                shape = RoundedCornerShape(10.dp)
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
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("SCAN INTERRUPTED", style = MaterialTheme.typography.labelLarge, color = SignalSellRed)
                            Text(errorMessage, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                            OutlinedButton(
                                onClick = onScanNow,
                                enabled = !isPaused,
                                modifier = Modifier.fillMaxWidth().height(42.dp).testTag("overlay_retry_scan_button"),
                                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.7f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("RETRY SCAN", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // New Result Interface
                if (latestResult != null && !isScanning) {
                    FloatingSignalResultCard(
                        result = latestResult,
                        onOk = onDismissResultOk,
                        onViewDetails = { onViewDetails(latestResult.id) },
                        onScanAgain = onScanNow,
                        onManualCorrection = onManualCorrection,
                        onSetPanelFocusable = onSetPanelFocusable
                    )
                } else if (!isScanning) {
                    Button(
                        onClick = onScanNow,
                        enabled = !isPaused,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("overlay_scan_now_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = PureBlack
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Analytics, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isPaused) "PAUSED — RESUME TO SCAN" else "SCAN VISIBLE CHART",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                OutlinedButton(
                    onClick = onStopService,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .testTag("overlay_stop_scanning_button"),
                    border = BorderStroke(1.dp, SignalSellRed.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalSellRed),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("STOP SCANNING", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FloatingSignalResultCard(
    result: TradingSignalResult,
    onOk: () -> Unit,
    onViewDetails: () -> Unit,
    onScanAgain: () -> Unit,
    onManualCorrection: (asset: String?, timeframe: ChartTimeframe?, expiry: String?) -> Unit = { _, _, _ -> },
    onSetPanelFocusable: (Boolean) -> Unit = {}
) {
    val signalColor = when (result.direction) {
        SignalDirection.BUY_UP -> SignalBuyGreen
        SignalDirection.SELL_DOWN -> SignalSellRed
        SignalDirection.WAIT -> SignalWaitAmber
        SignalDirection.NO_TRADE -> SignalNeutralGray
    }
    val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val recCount = if (result.recognizedCandleCount > 0) result.recognizedCandleCount else result.technicalSnapshot.candleCount

    val missingAsset = result.assetNeedsVerification || result.assetName.contains("UNKNOWN", true)
    val missingTf = result.timeframeNeedsVerification || result.detectedTimeframeLabel.contains("UNKNOWN", true)
    val missingExpiry = result.expiryNeedsVerification || result.detectedExpiryLabel.contains("UNKNOWN", true)
    val hasMissingMeta = missingAsset || missingTf || missingExpiry

    var showManualEditor by remember(result.id, result.timestampMillis) { mutableStateOf(hasMissingMeta) }
    var showCustomAssetInput by remember(result.id) { mutableStateOf(false) }
    var customAssetDraft by remember(result.id) { mutableStateOf("") }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = GlassSurface.copy(alpha = 0.96f),
        border = BorderStroke(1.5.dp, signalColor.copy(alpha = 0.85f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "AI SIGNAL GENERATED",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonCyan,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = GlassSurfaceElevated,
                        border = BorderStroke(1.dp, if (showManualEditor) NeonCyan else GlassBorder),
                        modifier = Modifier
                            .clickable {
                                val next = !showManualEditor
                                showManualEditor = next
                                if (!next) {
                                    showCustomAssetInput = false
                                    onSetPanelFocusable(false)
                                }
                            }
                            .testTag("toggle_manual_correction_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit chart labels manually",
                                tint = NeonCyan,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = if (showManualEditor) "Hide Edit" else "Edit",
                                style = MaterialTheme.typography.labelSmall,
                                color = NeonCyan,
                                fontSize = 10.sp
                            )
                        }
                    }
                    Text(
                        text = timeFormatter.format(Date(result.timestampMillis)),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 10.sp
                    )
                }
            }

            // Read-only automatically detected chart identity FIRST
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GlassSurfaceElevated,
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    SignalMetricRow("Detected Asset", result.assetName)
                    SignalMetricRow("Chart Timeframe", result.detectedTimeframeLabel)
                    SignalMetricRow("Trade Expiry", result.detectedExpiryLabel)
                    val missingMeta = listOfNotNull(
                        if (missingAsset) "asset pair" else null,
                        if (missingTf) "chart timeframe" else null,
                        if (missingExpiry) "trade expiry" else null
                    )
                    if (missingMeta.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Icon(Icons.Default.WarningAmber, contentDescription = "Manual verification required", tint = SignalWaitAmber, modifier = Modifier.size(14.dp))
                            Text(
                                text = "Unreadable ${missingMeta.joinToString(", ")} — confirm below",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalWaitAmber,
                                fontSize = 10.sp
                            )
                        }
                    }
                }
            }

            // Fallback-only Manual Correction (one-tap chips re-evaluate signal immediately)
            if (showManualEditor) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = PureBlack.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.45f)),
                    modifier = Modifier.testTag("manual_correction_card")
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Manual Confirm / Override (Auto-detect stays primary):",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonCyan,
                            fontSize = 10.sp
                        )

                        Text("Chart Timeframe:", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 10.sp)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val quickTimeframes = listOf(
                                ChartTimeframe.S15,
                                ChartTimeframe.S30,
                                ChartTimeframe.M1,
                                ChartTimeframe.M5,
                                ChartTimeframe.M15,
                                ChartTimeframe.H1
                            )
                            quickTimeframes.forEach { tf ->
                                val selected = result.timeframe == tf
                                ManualChoiceChip(
                                    label = tf.code,
                                    selected = selected,
                                    onClick = { onManualCorrection(null, tf, null) },
                                    tag = "manual_tf_${tf.code}"
                                )
                            }
                        }

                        Text("Trade Expiry:", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 10.sp)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("30s", "00:01:00", "2m", "3m", "5m").forEach { exp ->
                                val selected = result.detectedExpiryLabel.equals(exp, ignoreCase = true)
                                ManualChoiceChip(
                                    label = exp,
                                    selected = selected,
                                    onClick = { onManualCorrection(null, null, exp) },
                                    tag = "manual_expiry_$exp"
                                )
                            }
                        }

                        if (missingAsset || showCustomAssetInput || !missingTf) {
                            Text("Currency Pair:", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 10.sp)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("GBP/NZD", "EUR/USD", "USD/JPY", "GBP/USD", "AUD/CAD", "USD/INR (OTC)").forEach { pair ->
                                    val selected = result.assetName.equals(pair, ignoreCase = true)
                                    ManualChoiceChip(
                                        label = pair,
                                        selected = selected,
                                        onClick = {
                                            showCustomAssetInput = false
                                            onSetPanelFocusable(false)
                                            onManualCorrection(pair, null, null)
                                        },
                                        tag = "manual_asset_${pair.replace("/", "_").replace(" ", "_")}"
                                    )
                                }
                                ManualChoiceChip(
                                    label = if (showCustomAssetInput) "Close Custom" else "Custom Pair",
                                    selected = showCustomAssetInput,
                                    onClick = {
                                        val next = !showCustomAssetInput
                                        showCustomAssetInput = next
                                        onSetPanelFocusable(next)
                                    },
                                    tag = "manual_asset_custom_toggle"
                                )
                            }
                        }

                        if (showCustomAssetInput) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = customAssetDraft,
                                    onValueChange = { customAssetDraft = it.uppercase().take(18) },
                                    placeholder = { Text("e.g. CHF/JPY", fontSize = 11.sp, color = TextMuted) },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = TextPrimary,
                                        unfocusedTextColor = TextPrimary,
                                        focusedBorderColor = NeonCyan,
                                        unfocusedBorderColor = GlassBorder
                                    ),
                                    modifier = Modifier.weight(1f).testTag("manual_custom_asset_input")
                                )
                                Button(
                                    onClick = {
                                        if (customAssetDraft.isNotBlank()) {
                                            onManualCorrection(customAssetDraft.trim(), null, null)
                                            showCustomAssetInput = false
                                            onSetPanelFocusable(false)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = PureBlack),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.height(44.dp).testTag("manual_custom_asset_apply")
                                ) {
                                    Text("SET", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // PREMIUM LARGE ANIMATED HERO SIGNAL DISPLAY (Bright neon green UP / red DOWN / yellow WAIT / gray NO TRADE)
            HeroSignalDisplayBanner(
                direction = result.direction,
                strengthLabel = result.signalStrengthLabel,
                signalScore = result.signalScore,
                signalColor = signalColor
            )

            // Structured WHY UP / WHY DOWN / WHY WAIT / WHY NO TRADE breakdown directly below Hero card
            val whyTitle = result.whyDecisionTitle.ifBlank { "WHY ${result.direction.actionTitle}?" }
            val decisionNote = result.shortDecisionReason.ifBlank { result.explanation }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = signalColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, signalColor.copy(alpha = 0.48f))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = whyTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = signalColor,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                    if (decisionNote.isNotBlank()) {
                        Text(
                            text = decisionNote,
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            fontSize = 11.sp
                        )
                    }
                    if (result.strongestSupportingEvidence.isNotBlank()) {
                        Text(
                            text = "Strongest Evidence: ${result.strongestSupportingEvidence}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalBuyGreen,
                            fontSize = 10.sp
                        )
                    }
                    if (result.biggestRisk.isNotBlank()) {
                        Text(
                            text = "Biggest Risk: ${result.biggestRisk}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalWaitAmber,
                            fontSize = 10.sp
                        )
                    }
                    if (result.indicatorTelemetryLine.isNotBlank()) {
                        Text(
                            text = result.indicatorTelemetryLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonCyan.copy(alpha = 0.90f),
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp
                        )
                    }
                }
            }

            // Transparent Weighted Score & Quality Check Summary
            val passedChecks = result.qualityChecks.count { it.passed }
            val totalChecks = result.qualityChecks.size
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = GlassSurfaceElevated.copy(alpha = 0.78f),
                border = BorderStroke(1.dp, GlassBorder)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    SignalMetricRow(
                        "Signal Score",
                        "${result.signalScore}/100 (Heuristic Confluence)"
                    )
                    SignalMetricRow(
                        "Score Split",
                        "Bull ${result.bullishScore} • Bear ${result.bearishScore} • Neutral ${result.neutralConflictScore}"
                    )
                    SignalMetricRow(
                        "Missing Penalty",
                        if (result.missingIndicatorPenalty > 0) "-${result.missingIndicatorPenalty} (${result.missingIndicatorNote})" else "0 (None)"
                    )
                    SignalMetricRow(
                        "S/R Risk",
                        result.supportResistanceRisk.takeIf { it != "Unavailable" } ?: result.supportResistanceSummary
                    )
                    SignalMetricRow(
                        "Data Quality",
                        "${result.candleQualityTier.label} ($recCount unique candles)"
                    )
                    if (totalChecks > 0) {
                        SignalMetricRow(
                            "Quality Checks",
                            "$passedChecks/$totalChecks verified"
                        )
                    }
                    if (result.mainReasons.isNotEmpty()) {
                        SignalMetricRow(
                            "Main Reasons",
                            result.mainReasons.joinToString(" • ")
                        )
                    }
                }
            }

            HorizontalDivider(color = GlassBorder)
            Text("Technical Telemetry:", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
            SignalMetricRow("Market Direction", result.marketTrend)
            SignalMetricRow("EMA", result.emaSummary)
            SignalMetricRow("RSI", result.rsiSummary)
            SignalMetricRow("MACD", result.macdSummary)
            SignalMetricRow("Support & Res", result.supportResistanceSummary)
            SignalMetricRow("Pattern", result.candlestickPattern)
            SignalMetricRow("Volatility", result.volatilitySummary)

            if (result.modelUsed.startsWith("Local")) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SignalWaitAmber.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, SignalWaitAmber.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = "Local OHLC Mode • ${result.secondaryVerificationStatus}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SignalWaitAmber,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Button(
                    onClick = onOk,
                    modifier = Modifier.weight(1f).height(46.dp).testTag("result_ok_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = signalColor, contentColor = PureBlack),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("OK", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = onViewDetails,
                    modifier = Modifier.weight(1.4f).height(46.dp).testTag("result_view_details_button"),
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("VIEW ANALYSIS", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            OutlinedButton(
                onClick = onScanAgain,
                modifier = Modifier.fillMaxWidth().height(44.dp).testTag("result_scan_again_button"),
                border = BorderStroke(1.dp, CyberViolet.copy(alpha = 0.65f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("SCAN AGAIN", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }

            Text(
                text = "Analysis score measures indicator alignment only — not a guaranteed winning probability.",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                fontSize = 9.sp
            )
        }
    }
}

@Composable
private fun ManualChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) NeonCyan.copy(alpha = 0.24f) else GlassSurfaceElevated,
        border = BorderStroke(1.dp, if (selected) NeonCyan else GlassBorder),
        modifier = Modifier
            .clickable { onClick() }
            .testTag(tag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) NeonCyan else TextPrimary,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun HeroSignalDisplayBanner(
    direction: SignalDirection,
    strengthLabel: String,
    signalScore: Int,
    signalColor: Color
) {
    val infinite = rememberInfiniteTransition(label = "hero_signal_anim")
    val pulseScale by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(
            animation = tween(820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_pulse_scale"
    )
    val glowAlpha by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hero_glow_alpha"
    )
    val particlePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "hero_particle_phase"
    )
    val particleSeeds = remember {
        listOf(0.08f, 0.18f, 0.29f, 0.42f, 0.56f, 0.69f, 0.81f, 0.92f)
    }

    val heroIcon = when (direction) {
        SignalDirection.BUY_UP -> Icons.Default.ArrowUpward
        SignalDirection.SELL_DOWN -> Icons.Default.ArrowDownward
        SignalDirection.WAIT -> Icons.Default.HourglassTop
        SignalDirection.NO_TRADE -> Icons.Default.WarningAmber
    }

    val heroSubLabel = when (direction) {
        SignalDirection.BUY_UP -> "BULLISH CONFLUENCE • SCORE $signalScore/100"
        SignalDirection.SELL_DOWN -> "BEARISH CONFLUENCE • SCORE $signalScore/100"
        SignalDirection.WAIT -> "WAITING FOR CLEAN EDGE • SCORE $signalScore/100"
        SignalDirection.NO_TRADE -> "CRITICAL DATA MISSING • DO NOT TRADE"
    }

    val bannerBg = when (direction) {
        SignalDirection.BUY_UP -> Color(0xFF062819)
        SignalDirection.SELL_DOWN -> Color(0xFF2B0914)
        SignalDirection.WAIT -> Color(0xFF251B04)
        SignalDirection.NO_TRADE -> Color(0xFF141821)
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = bannerBg,
        border = BorderStroke(2.2.dp, signalColor.copy(alpha = glowAlpha)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hero_signal_banner")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(118.dp),
            contentAlignment = Alignment.Center
        ) {
            // Neon radial aura + animated particles (green rising, red falling, amber shimmer)
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            signalColor.copy(alpha = 0.42f * glowAlpha),
                            signalColor.copy(alpha = 0.14f * glowAlpha),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.5f, h * 0.5f),
                        radius = w * 0.66f
                    )
                )

                if (direction == SignalDirection.BUY_UP || direction == SignalDirection.SELL_DOWN || direction == SignalDirection.WAIT) {
                    val isUp = direction == SignalDirection.BUY_UP
                    val isWait = direction == SignalDirection.WAIT
                    particleSeeds.forEachIndexed { idx, xRatio ->
                        val localPhase = (particlePhase + idx * 0.13f) % 1f
                        val py = when {
                            isWait -> h * 0.5f + sin(localPhase * 6.28f + idx) * (h * 0.28f)
                            isUp -> h * (1f - localPhase)
                            else -> h * localPhase
                        }
                        val px = w * xRatio + sin(localPhase * 6.28f + idx) * 8.dp.toPx()
                        val alpha = (1f - kotlin.math.abs(localPhase - 0.5f) * 2f).coerceIn(0.18f, 0.95f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(signalColor.copy(alpha = alpha * 0.92f), Color.Transparent),
                                center = Offset(px, py),
                                radius = 10.dp.toPx()
                            ),
                            radius = 10.dp.toPx(),
                            center = Offset(px, py)
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = alpha),
                            radius = 2.dp.toPx(),
                            center = Offset(px, py)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = signalColor.copy(alpha = 0.30f),
                    border = BorderStroke(2.dp, signalColor.copy(alpha = glowAlpha)),
                    modifier = Modifier
                        .size(68.dp)
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = heroIcon,
                            contentDescription = strengthLabel,
                            tint = if (direction == SignalDirection.NO_TRADE) signalColor else Color.White,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                }

                Spacer(Modifier.width(14.dp))

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = strengthLabel.uppercase(),
                        color = signalColor,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.4.sp
                    )
                    Text(
                        text = heroSubLabel,
                        color = TextPrimary.copy(alpha = 0.88f),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 9.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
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
