package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.theme.CyberViolet
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.GlassSurfaceElevated
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalBuyGreen
import com.example.ui.theme.SignalSellRed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.PermissionStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionSetupScreen(
    permissionStatus: PermissionStatus,
    onRefreshPermissions: () -> Unit,
    onMediaProjectionGranted: (resultCode: Int, data: Intent) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var consentDeniedMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val overlayLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshPermissions()
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshPermissions()
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            consentDeniedMessage = null
            onMediaProjectionGranted(result.resultCode, result.data!!)
        } else {
            consentDeniedMessage = "Screen capture consent was declined. Grant MediaProjection to launch the floating chart scanner."
        }
    }

    Scaffold(
        containerColor = PureBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Permission Setup", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("permissions_back_button")) {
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
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Privacy & Consent Disclosure Card
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = GlassSurfaceElevated,
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.4f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Security, contentDescription = null, tint = NeonCyan)
                            Text(
                                text = stringResource(R.string.consent_screen_capture_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = NeonCyan
                            )
                        }
                        Text(
                            text = stringResource(R.string.consent_screen_capture_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                }

                // 1. Display Over Other Apps
                PermissionStepCard(
                    step = "STEP 1",
                    title = "Display Over Other Apps",
                    description = "Required to keep the draggable glowing AI logo visible above Chrome and trading apps.",
                    icon = Icons.Default.Layers,
                    isGranted = permissionStatus.overlayGranted,
                    buttonLabel = if (permissionStatus.overlayGranted) "Granted" else "Allow Overlay",
                    testTag = "grant_overlay_button",
                    onAction = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        overlayLauncher.launch(intent)
                    }
                )

                // 2. Notification Permission (Android 13+)
                PermissionStepCard(
                    step = "STEP 2",
                    title = "Foreground & Signal Notifications",
                    description = "Displays an active persistent indicator and quick STOP SCANNING control while screen capture runs.",
                    icon = Icons.Default.Notifications,
                    isGranted = permissionStatus.notificationGranted,
                    buttonLabel = if (permissionStatus.notificationGranted) "Granted" else "Allow Notifications",
                    testTag = "grant_notifications_button",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            onRefreshPermissions()
                        }
                    }
                )

                // 3. MediaProjection Screen Capture Consent
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = GlassSurface,
                    border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.Cast, contentDescription = null, tint = ElectricBlue)
                            Column(modifier = Modifier.weight(1f)) {
                                Text("STEP 3", style = MaterialTheme.typography.labelSmall, color = ElectricBlue)
                                Text(
                                    "Screen Capture & Launch Floating AI",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                        Text(
                            text = "Opens Android's official MediaProjection consent dialog. Once approved, the app minimizes and displays your floating AI orb.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )

                        if (!consentDeniedMessage.isNullOrBlank()) {
                            Text(
                                text = consentDeniedMessage!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SignalSellRed
                            )
                        }

                        val readyForProjection = permissionStatus.overlayGranted && permissionStatus.notificationGranted
                        Button(
                            onClick = {
                                val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent())
                            },
                            enabled = readyForProjection,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("launch_mediaprojection_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = NeonCyan,
                                contentColor = PureBlack
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = if (readyForProjection) {
                                    "GRANT CAPTURE & LAUNCH FLOATING AI"
                                } else {
                                    "COMPLETE STEPS 1 & 2 FIRST"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Least-privilege Accessibility & Platform Interaction note
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = GlassSurface.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, GlassBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Platform Automation & Safety Policy",
                            style = MaterialTheme.typography.labelLarge,
                            color = CyberViolet
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "AI Trading Vision uses MediaProjection + Overlay only. It never requests Accessibility tap hijacking, never taps blind screen coordinates, never bypasses CAPTCHA/login security, and falls back to manual trade confirmation whenever a broker platform does not authorize automated execution.",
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
private fun PermissionStepCard(
    step: String,
    title: String,
    description: String,
    icon: ImageVector,
    isGranted: Boolean,
    buttonLabel: String,
    testTag: String,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = GlassSurface,
        border = BorderStroke(
            1.dp,
            if (isGranted) SignalBuyGreen.copy(alpha = 0.45f) else GlassBorder
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isGranted) SignalBuyGreen else NeonCyan
                    )
                    Column {
                        Text(
                            text = step,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isGranted) SignalBuyGreen else NeonCyan
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }
                }
                if (isGranted) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Granted",
                        tint = SignalBuyGreen,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            if (!isGranted) {
                OutlinedButton(
                    onClick = onAction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(testTag),
                    border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(buttonLabel, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
