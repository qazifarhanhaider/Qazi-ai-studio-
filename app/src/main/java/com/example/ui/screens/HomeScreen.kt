package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoGraph
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.UserSettings
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalBuyGreen
import com.example.ui.theme.SignalSellRed
import com.example.ui.theme.SignalWaitAmber
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.cos
import kotlin.math.sin

private data class ParticleSeed(
    val xRatio: Float,
    val yRatio: Float,
    val radiusDp: Float,
    val speedFactor: Float,
    val phase: Float,
    val color: Color
)

@Composable
fun HomeScreen(
    settings: UserSettings,
    isServiceRunning: Boolean,
    signalCount: Int,
    onStartAiClick: () -> Unit,
    onStopAiClick: () -> Unit,
    onOpenDemoLab: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    val particles = remember {
        listOf(
            ParticleSeed(0.14f, 0.18f, 2.5f, 1.0f, 0.2f, NeonCyan),
            ParticleSeed(0.84f, 0.22f, 2.0f, 1.3f, 1.1f, CyberViolet),
            ParticleSeed(0.28f, 0.42f, 1.8f, 0.8f, 2.4f, ElectricBlue),
            ParticleSeed(0.76f, 0.56f, 2.6f, 1.1f, 3.0f, NeonCyan),
            ParticleSeed(0.18f, 0.72f, 2.2f, 1.4f, 0.8f, CyberViolet),
            ParticleSeed(0.88f, 0.78f, 1.7f, 0.9f, 4.1f, ElectricBlue),
            ParticleSeed(0.52f, 0.14f, 2.1f, 1.2f, 2.0f, NeonCyan),
            ParticleSeed(0.45f, 0.84f, 2.4f, 1.0f, 5.2f, CyberViolet),
            ParticleSeed(0.65f, 0.31f, 1.6f, 1.5f, 1.6f, NeonCyan),
            ParticleSeed(0.35f, 0.63f, 2.0f, 0.7f, 3.8f, ElectricBlue)
        )
    }

    val infinite = rememberInfiniteTransition(label = "home_ambient")
    val particlePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "particle_phase"
    )
    val haloRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(7500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "halo_rotation"
    )
    val glowPulse by infinite.animateFloat(
        initialValue = 0.6f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_pulse"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PureBlack)
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_chart_hero_bg_1796295502751),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .align(Alignment.BottomCenter)
                .alpha(0.32f)
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            particles.forEach { p ->
                val dx = cos(particlePhase * p.speedFactor + p.phase) * 18.dp.toPx()
                val dy = sin(particlePhase * p.speedFactor + p.phase) * 24.dp.toPx()
                val cx = size.width * p.xRatio + dx
                val cy = size.height * p.yRatio + dy
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(p.color.copy(alpha = 0.75f * glowPulse), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = (p.radiusDp * 5f).dp.toPx()
                    ),
                    radius = (p.radiusDp * 5f).dp.toPx(),
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = p.color.copy(alpha = 0.9f),
                    radius = p.radiusDp.dp.toPx(),
                    center = Offset(cx, cy)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(450)) + slideInVertically(spring(stiffness = Spring.StiffnessLow)) { -20 }
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = GlassSurface.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = if (settings.isDemoMode) SignalWaitAmber else SignalBuyGreen,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (settings.isDemoMode) {
                                    "DEMO ANALYSIS • AUTO-DETECT • NOT FINANCIAL ADVICE"
                                } else {
                                    "LIVE CHART VISION • AUTO TRADE: ${if (settings.autoTradeEnabled) "GATED" else "OFF"}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(650)) + slideInVertically(spring(dampingRatio = 0.75f)) { 30 }
                ) {
                    Box(
                        modifier = Modifier.size(148.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val r = size.minDimension / 2f - 8.dp.toPx()

                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        NeonCyan.copy(alpha = 0.25f * glowPulse),
                                        ElectricBlue.copy(alpha = 0.14f * glowPulse),
                                        CyberViolet.copy(alpha = 0.08f * glowPulse),
                                        Color.Transparent
                                    ),
                                    center = center,
                                    radius = r + 14.dp.toPx()
                                ),
                                radius = r + 14.dp.toPx(),
                                center = center
                            )

                            rotate(haloRotation, pivot = center) {
                                drawCircle(
                                    brush = Brush.sweepGradient(
                                        colors = listOf(
                                            NeonCyan,
                                            ElectricBlue,
                                            CyberViolet,
                                            Color.Transparent,
                                            NeonCyan
                                        ),
                                        center = center
                                    ),
                                    radius = r,
                                    center = center,
                                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                                )
                            }

                            rotate(-haloRotation * 0.6f, pivot = center) {
                                drawCircle(
                                    brush = Brush.sweepGradient(
                                        colors = listOf(
                                            CyberViolet.copy(alpha = 0.85f),
                                            Color.Transparent,
                                            NeonCyan.copy(alpha = 0.7f),
                                            Color.Transparent
                                        ),
                                        center = center
                                    ),
                                    radius = r - 11.dp.toPx(),
                                    center = center,
                                    style = Stroke(width = 1.6.dp.toPx())
                                )
                            }
                        }

                        Image(
                            painter = painterResource(id = R.drawable.app_icon_vision_1796295502258),
                            contentDescription = "AI Trading Vision central emblem",
                            modifier = Modifier
                                .size(92.dp)
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    }
                }

                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(750))
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "AI TRADING VISION",
                            style = MaterialTheme.typography.displayLarge,
                            color = TextPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Automatic pair, timeframe & expiry vision with holographic laser scanning and multimodal Gemini analysis.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        )
                    }
                }

                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(850)) + slideInVertically(spring(dampingRatio = 0.8f)) { 36 }
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = GlassSurface.copy(alpha = 0.78f),
                        border = BorderStroke(
                            1.2.dp,
                            Brush.linearGradient(
                                listOf(
                                    NeonCyan.copy(alpha = 0.6f * glowPulse),
                                    CyberViolet.copy(alpha = 0.6f * glowPulse)
                                )
                            )
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isServiceRunning) "OVERLAY ACTIVE" else "FLOATING ASSISTANT",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isServiceRunning) SignalBuyGreen else NeonCyan
                                )
                                Text(
                                    text = "AUTO-DETECT • AUTO TRADE: ${if (settings.autoTradeEnabled) "ON (GATED)" else "OFF"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary
                                )
                            }

                            if (!isServiceRunning) {
                                Button(
                                    onClick = onStartAiClick,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .testTag("start_ai_button"),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = NeonCyan,
                                        contentColor = PureBlack
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "START AI",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onStopAiClick,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .testTag("stop_scanning_home_button"),
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.5.dp, SignalSellRed),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalSellRed)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Stop,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "STOP SCANNING",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Text(
                                text = "Model: ${settings.primaryModel.displayName} • Laser FX: ${if (settings.scanningAnimationEnabled) "ON" else "OFF"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                fontSize = 10.sp
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(950))
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassActionTile(
                            title = "Demo Chart Lab",
                            subtitle = "Test colorful laser scanning & automatic asset/timeframe/expiry recognition",
                            icon = Icons.Default.AutoGraph,
                            accent = NeonCyan,
                            testTag = "open_demo_lab_card",
                            onClick = onOpenDemoLab
                        )
                        GlassActionTile(
                            title = "Signal History & Backtesting ($signalCount)",
                            subtitle = "Review auto-detected signals, Win/Loss outcomes & validated confidence",
                            icon = Icons.Default.History,
                            accent = ElectricBlue,
                            testTag = "open_history_card",
                            onClick = onOpenHistory
                        )
                        GlassActionTile(
                            title = "AI, Auto Trade & Laser Settings",
                            subtitle = "Configure Auto Trade safety limits, laser beams, models & Emergency STOP",
                            icon = Icons.Default.Settings,
                            accent = CyberViolet,
                            testTag = "open_settings_card",
                            onClick = onOpenSettings
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun GlassActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = GlassSurfaceElevated.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = 0.16f),
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }
}
