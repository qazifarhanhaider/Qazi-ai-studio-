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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.AiModelProfile
import com.example.domain.model.LaserBeamIntensity
import com.example.domain.model.UserSettings
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalBuyGreen
import com.example.ui.theme.SignalSellRed
import com.example.ui.theme.SignalWaitAmber
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: UserSettings,
    isServiceRunning: Boolean,
    onSelectModel: (AiModelProfile) -> Unit,
    onToggleSecondaryVerification: (Boolean) -> Unit,
    onToggleSignalNotifications: (Boolean) -> Unit,
    onToggleSignalSound: (Boolean) -> Unit,
    onToggleScanningAnimation: (Boolean) -> Unit,
    onSelectLaserIntensity: (LaserBeamIntensity) -> Unit,
    onToggleLaserParticles: (Boolean) -> Unit,
    onStartCaptureFlow: () -> Unit,
    onStopCapture: () -> Unit,
    onEmergencyStop: () -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        containerColor = PureBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("AI, Laser & Capture Settings", style = MaterialTheme.typography.titleLarge) },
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
                    Text("STOP SCREEN CAPTURE & OVERLAY", fontWeight = FontWeight.Bold, fontSize = 13.sp)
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
                            subtitle = "Posts an instant Android notification when analysis confirms UP or DOWN.",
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
                                "MediaProjection Capture: ACTIVE (Floating AI Logo Visible)"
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
                            subtitle = "Cross-checks primary directional analysis and suppresses conflicting signals.",
                            checked = settings.secondaryVerificationEnabled,
                            onCheckedChange = onToggleSecondaryVerification
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SignalWaitAmber.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, SignalWaitAmber.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("ANALYSIS-ONLY & FINANCIAL NOTICE", style = MaterialTheme.typography.labelLarge, color = SignalWaitAmber)
                        Text(
                            text = "AI Trading Vision operates strictly in Analysis-Only Mode. It never clicks BUY or SELL, never automates broker orders, and never fabricates UP or DOWN signals when chart data is inconclusive.",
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
