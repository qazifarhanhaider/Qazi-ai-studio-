package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AiModelProfile
import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.ExecutionLogItem
import com.example.domain.model.LaserBeamIntensity
import com.example.domain.model.UserSettings
import com.example.ui.theme.CyberViolet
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    sessionState: AutoTradeSessionState,
    isServiceRunning: Boolean,
    executionLogs: List<ExecutionLogItem>,
    onSelectModel: (AiModelProfile) -> Unit,
    onToggleSecondaryVerification: (Boolean) -> Unit,
    onToggleAutoFinalVerify: (Boolean) -> Unit,
    onConfirmRealMoney: (Boolean) -> Unit,
    onToggleSignalNotifications: (Boolean) -> Unit,
    onToggleSignalSound: (Boolean) -> Unit,
    onToggleScanningAnimation: (Boolean) -> Unit,
    onSelectLaserIntensity: (LaserBeamIntensity) -> Unit,
    onToggleLaserParticles: (Boolean) -> Unit,
    onSetAutoTradeEnabled: (Boolean) -> Unit,
    onSetMaxTradeAmount: (Double) -> Unit,
    onSetDailyLossLimit: (Double) -> Unit,
    onSetMinAutoTradeSignalStrength: (Int) -> Unit,
    onStartNewAutoTradeSession: () -> Unit,
    onStartCaptureFlow: () -> Unit,
    onStopCapture: () -> Unit,
    onEmergencyStop: () -> Unit,
    onBack: () -> Unit
) {
    var showAutoTradeWarning by remember { mutableStateOf(false) }
    var showRealMoneyDialog by remember { mutableStateOf(false) }
    val dateFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    if (showAutoTradeWarning) {
        AlertDialog(
            onDismissRequest = { showAutoTradeWarning = false },
            containerColor = GlassSurfaceElevated,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = SignalWaitAmber)
                    Text("Enable Auto Trade?", color = TextPrimary)
                }
            },
            text = {
                Text(
                    "Auto Trade uses fixed $${String.format(Locale.US, "%.2f", settings.maxTradeAmountUsd)} sizing (no Martingale) and halts automatically if cumulative session net loss reaches $${String.format(Locale.US, "%.2f", settings.dailyLossLimitUsd)}. " +
                        "In DEMO MODE, trades settle locally against price data. In REAL MONEY MODE without an authorized broker API, manual confirmation is always required.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetAutoTradeEnabled(true)
                        showAutoTradeWarning = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SignalWaitAmber, contentColor = PureBlack)
                ) {
                    Text("Enable Auto Trade", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAutoTradeWarning = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    if (showRealMoneyDialog) {
        AlertDialog(
            onDismissRequest = { showRealMoneyDialog = false },
            containerColor = GlassSurfaceElevated,
            title = { Text("Confirm Real Money Mode?", color = SignalWaitAmber) },
            text = {
                Text(
                    "Real money trading carries capital loss risk. Without an official broker API connection, automatic execution remains disabled and requires manual confirmation in your broker app.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onConfirmRealMoney(true)
                        showRealMoneyDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SignalWaitAmber, contentColor = PureBlack)
                ) {
                    Text("Confirm Real Money Mode", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRealMoneyDialog = false }) {
                    Text("Keep Demo Mode", color = TextSecondary)
                }
            }
        )
    }

    Scaffold(
        containerColor = PureBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("AI, Auto Trade & Laser Settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = PureBlack,
                    titleContentColor = TextPrimary,
                    navigationIconContentColor = TextPrimary
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Button(
                    onClick = onEmergencyStop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("settings_emergency_stop_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = SignalSellRed, contentColor = TextPrimary),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("EMERGENCY STOP (HALT CAPTURE & AUTO TRADE)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }

                // Auto Trade & Session Risk Management Card
                val pnlPrefix = if (sessionState.cumulativeSessionPnlUsd >= 0) "+" else "-"
                val pnlText = "$pnlPrefix$${String.format(Locale.US, "%.2f", abs(sessionState.cumulativeSessionPnlUsd))}"

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GlassSurface,
                    border = BorderStroke(
                        1.dp,
                        if (sessionState.sessionLossLimitReached) SignalSellRed
                        else if (settings.autoTradeEnabled) SignalBuyGreen.copy(alpha = 0.65f)
                        else GlassBorder
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("AUTO TRADE & RISK MANAGEMENT", style = MaterialTheme.typography.labelSmall, color = SignalWaitAmber)

                        if (sessionState.sessionLossLimitReached) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = SignalSellRed.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, SignalSellRed)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("SESSION LOSS LIMIT REACHED", color = SignalSellRed, fontWeight = FontWeight.ExtraBold)
                                    Text("Cumulative loss reached $${String.format(Locale.US, "%.2f", settings.dailyLossLimitUsd)}. Start a new session manually to resume.", color = TextPrimary, fontSize = 12.sp)
                                    Button(
                                        onClick = onStartNewAutoTradeSession,
                                        modifier = Modifier.fillMaxWidth().height(48.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = PureBlack)
                                    ) {
                                        Text("START NEW SESSION", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        Text(
                            text = "Session P/L: $pnlText • Trades: ${sessionState.tradesExecuted} • Consec Losses: ${sessionState.consecutiveLosses}/${settings.maxConsecutiveLosses}",
                            style = MaterialTheme.typography.labelMedium,
                            color = NeonCyan,
                            fontFamily = JetBrainsMonoFamily
                        )

                        SettingToggleRow(
                            title = "Auto Trade: ${if (settings.autoTradeEnabled) "ON" else "OFF"}",
                            subtitle = if (settings.isDemoMode) {
                                "DEMO MODE active — simulated trade execution & expiry tracking."
                            } else {
                                "REAL MONEY MODE — requires explicit confirmation / authorized broker API."
                            },
                            checked = settings.autoTradeEnabled,
                            onCheckedChange = { wantOn ->
                                if (sessionState.sessionLossLimitReached) return@SettingToggleRow
                                if (wantOn) showAutoTradeWarning = true else onSetAutoTradeEnabled(false)
                            }
                        )

                        HorizontalDivider(color = GlassBorder)
                        Text("Trade Amount (Fixed USD — No Martingale)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(1.0, 2.0, 5.0, 10.0, 25.0).forEach { amt ->
                                FilterChip(
                                    selected = abs(settings.maxTradeAmountUsd - amt) < 0.01,
                                    onClick = { onSetMaxTradeAmount(amt) },
                                    label = { Text("$${amt.toInt()}", fontFamily = JetBrainsMonoFamily) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = NeonCyan.copy(alpha = 0.2f),
                                        selectedLabelColor = NeonCyan
                                    )
                                )
                            }
                        }

                        Text("Max Total Session Loss Limit (Cumulative)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(1.0, 2.0, 3.0).forEach { lim ->
                                FilterChip(
                                    selected = abs(settings.dailyLossLimitUsd - lim) < 0.01,
                                    onClick = { onSetDailyLossLimit(lim) },
                                    label = { Text("$${lim.toInt()}", fontFamily = JetBrainsMonoFamily) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SignalSellRed.copy(alpha = 0.2f),
                                        selectedLabelColor = SignalSellRed
                                    )
                                )
                            }
                        }

                        Text("Minimum Auto Trade Signal Strength (Default 65/100)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(65, 70, 75, 80).forEach { score ->
                                FilterChip(
                                    selected = settings.minAutoTradeSignalStrength == score,
                                    onClick = { onSetMinAutoTradeSignalStrength(score) },
                                    label = { Text("$score/100", fontFamily = JetBrainsMonoFamily) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = CyberViolet.copy(alpha = 0.2f),
                                        selectedLabelColor = CyberViolet
                                    )
                                )
                            }
                        }

                        SettingToggleRow(
                            title = "Demo Trading Mode (Safe Default)",
                            subtitle = "Turn OFF only after explicit confirmation for Real Money mode.",
                            checked = settings.isDemoMode,
                            onCheckedChange = { wantDemo ->
                                if (wantDemo) {
                                    onConfirmRealMoney(false)
                                } else {
                                    showRealMoneyDialog = true
                                }
                            }
                        )
                    }
                }

                // Scanning Animation & Notification Settings
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GlassSurface,
                    border = BorderStroke(1.dp, GlassBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("SCANNING LASER & NOTIFICATIONS", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                        SettingToggleRow(
                            title = "Colorful Laser Scanning Overlay",
                            subtitle = "Displays multi-beam blue, cyan, purple & green neon lasers over active charts.",
                            checked = settings.scanningAnimationEnabled,
                            onCheckedChange = onToggleScanningAnimation
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LaserBeamIntensity.entries.forEach { mode ->
                                FilterChip(
                                    selected = settings.laserBeamIntensity == mode,
                                    onClick = { onSelectLaserIntensity(mode) },
                                    label = { Text(mode.label, fontSize = 12.sp) }
                                )
                            }
                        }
                        SettingToggleRow(
                            title = "Laser Light Particles & Reflections",
                            subtitle = "Animated glowing particles along sweeping horizontal laser beams.",
                            checked = settings.laserParticlesEnabled,
                            onCheckedChange = onToggleLaserParticles
                        )
                        HorizontalDivider(color = GlassBorder)
                        SettingToggleRow(
                            title = "Signal Notifications",
                            subtitle = "Posts an instant Android notification when analysis produces a signal.",
                            checked = settings.signalNotificationsEnabled,
                            onCheckedChange = onToggleSignalNotifications
                        )
                        SettingToggleRow(
                            title = "Signal Completion Sound",
                            subtitle = "Plays a short alert chime when UP or DOWN signal analysis completes.",
                            checked = settings.signalSoundEnabled,
                            onCheckedChange = onToggleSignalSound
                        )
                    }
                }

                // Screen Capture Control
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GlassSurface,
                    border = BorderStroke(1.dp, GlassBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("SCREEN CAPTURE CONTROL", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                        Text(
                            text = if (isServiceRunning) {
                                "MediaProjection Capture: ACTIVE (Floating Orb Visible)"
                            } else {
                                "MediaProjection Capture: STOPPED"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isServiceRunning) SignalBuyGreen else TextSecondary
                        )
                        if (isServiceRunning) {
                            OutlinedButton(
                                onClick = onStopCapture,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                border = BorderStroke(1.dp, SignalSellRed),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalSellRed)
                            ) {
                                Text("STOP SCREEN CAPTURE SESSION")
                            }
                        } else {
                            Button(
                                onClick = onStartCaptureFlow,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = PureBlack)
                            ) {
                                Text("CONFIGURE & START CAPTURE", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // AI Model & Analysis Verification Settings
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GlassSurface,
                    border = BorderStroke(1.dp, GlassBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("CONFIGURABLE VISION AI MODEL", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                        Text(
                            "Secured via Firebase AI Logic & App Check (no API key in APK). Failover to Gemini 3.5 Flash-Lite.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                        HorizontalDivider(color = GlassBorder)
                        AiModelProfile.entries.forEach { profile ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectModel(profile) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = settings.primaryModel == profile,
                                    onClick = { onSelectModel(profile) },
                                    colors = RadioButtonDefaults.colors(selectedColor = NeonCyan)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(profile.displayName, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    Text(profile.subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                        HorizontalDivider(color = GlassBorder)
                        SettingToggleRow(
                            title = "Secondary Model Verification",
                            subtitle = "Cross-checks primary bias; downgrades conflicts to WAIT.",
                            checked = settings.secondaryVerificationEnabled,
                            onCheckedChange = onToggleSecondaryVerification
                        )
                        SettingToggleRow(
                            title = "2-Second Candle Closure Monitor",
                            subtitle = "Re-evaluates chart data when ~2s remain on candle timer.",
                            checked = settings.autoFinalVerifyAtTwoSeconds,
                            onCheckedChange = onToggleAutoFinalVerify
                        )
                    }
                }

                if (executionLogs.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = GlassSurface,
                        border = BorderStroke(1.dp, GlassBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("AUTO TRADE SAFETY & EXECUTION LOG", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                            executionLogs.take(8).forEach { log ->
                                Text(
                                    text = "[${dateFmt.format(Date(log.timestampMillis))}] ${log.status} • ${log.assetName} (${log.signalDirection}) — ${log.reason}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SignalWaitAmber.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, SignalWaitAmber.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("FINANCIAL & AUTOMATION NOTICE", style = MaterialTheme.typography.labelLarge, color = SignalWaitAmber)
                        Text(
                            text = "AI Trading Vision provides technical chart analysis and verified Demo Mode cycles. It never simulates blind coordinate taps, never bypasses auth or CAPTCHA protections, never executes unconfirmed directional bias, and always requires an authorized broker API or manual confirmation for Real Money trades.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary, fontSize = 12.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PureBlack,
                checkedTrackColor = NeonCyan
            )
        )
    }
}
