package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.SignalDirection
import com.example.domain.model.UserSettings
import com.example.service.ChartLaserScanningOverlay
import com.example.service.FloatingSignalResultCard
import com.example.service.NonBlockingErrorPill
import com.example.ui.components.DemoChartBitmapGenerator
import com.example.ui.components.DemoScenario
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PureBlack
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.DemoScanUiState
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DemoChartLabScreen(
    settings: UserSettings,
    scanState: DemoScanUiState,
    onRunScan: (android.graphics.Bitmap) -> Unit,
    onResetScan: () -> Unit,
    onOpenSignalDetail: (Long) -> Unit,
    onBack: () -> Unit
) {
    var selectedScenario by remember { mutableStateOf(DemoScenario.USD_JPY_BULLISH) }
    var lastDiagnosticSignalId by remember { mutableStateOf<Long?>(null) }
    var countdown by remember(selectedScenario) {
        mutableIntStateOf(selectedScenario.embeddedTimeframe.seconds.coerceAtMost(59))
    }

    LaunchedEffect(scanState) {
        if (scanState is DemoScanUiState.Success && scanState.result.id > 0L) {
            lastDiagnosticSignalId = scanState.result.id
        }
    }

    LaunchedEffect(selectedScenario) {
        while (true) {
            delay(1000L)
            countdown = if (countdown <= 1) {
                selectedScenario.embeddedTimeframe.seconds.coerceAtMost(59)
            } else {
                countdown - 1
            }
        }
    }

    val candles = remember(selectedScenario) {
        DemoChartBitmapGenerator.generateSeries(selectedScenario, count = 42)
    }

    val previewBitmap = remember(candles, selectedScenario, countdown) {
        DemoChartBitmapGenerator.renderChartBitmap(
            candles = candles,
            asset = selectedScenario.embeddedAsset,
            timeframe = selectedScenario.embeddedTimeframe,
            expiryLabel = selectedScenario.embeddedExpiry,
            countdownSeconds = countdown,
            payoutPercent = selectedScenario.embeddedPayoutPercent
        )
    }

    DisposableEffect(previewBitmap) {
        onDispose {
            if (!previewBitmap.isRecycled) previewBitmap.recycle()
        }
    }

    // 2-second auto-collapse for validated signals & clean auto-dismiss for inconclusive results
    val successResult = (scanState as? DemoScanUiState.Success)?.result
    val isValidatedSuccess = successResult != null &&
        successResult.isConfirmedEntrySetup &&
        (successResult.direction == SignalDirection.BUY_UP || successResult.direction == SignalDirection.SELL_DOWN)

    LaunchedEffect(successResult?.scanId, successResult?.timestampMillis, isValidatedSuccess) {
        if (successResult != null) {
            delay(if (isValidatedSuccess) 2_000L else 2_400L)
            onResetScan()
        }
    }

    Scaffold(
        containerColor = PureBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Demo Chart Lab", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("demo_lab_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    val diagId = lastDiagnosticSignalId
                    if (diagId != null && diagId > 0L) {
                        IconButton(
                            onClick = { onOpenSignalDetail(diagId) },
                            modifier = Modifier.testTag("demo_lab_view_details_icon")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Insights,
                                contentDescription = "View technical details",
                                tint = TextSecondary
                            )
                        }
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DemoScenario.entries.forEach { scenario ->
                        val selected = scenario == selectedScenario
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedScenario = scenario
                                onResetScan()
                            },
                            label = { Text(scenario.label, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = NeonCyan.copy(alpha = 0.2f),
                                selectedLabelColor = NeonCyan,
                                containerColor = GlassSurface,
                                labelColor = TextSecondary
                            )
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GlassSurface,
                    border = BorderStroke(1.dp, GlassBorder)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp)
                            .clip(RoundedCornerShape(18.dp))
                    ) {
                        Image(
                            bitmap = previewBitmap.asImageBitmap(),
                            contentDescription = "Interactive candlestick chart preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (scanState is DemoScanUiState.Scanning && settings.scanningAnimationEnabled) {
                            ChartLaserScanningOverlay(
                                progress = scanState.progress,
                                beamIntensity = settings.laserBeamIntensity,
                                particlesEnabled = settings.laserParticlesEnabled
                            )
                        }
                    }
                }

                val isScanning = scanState is DemoScanUiState.Scanning
                fun triggerDemoScan() {
                    val copy = DemoChartBitmapGenerator.renderChartBitmap(
                        candles = candles,
                        asset = selectedScenario.embeddedAsset,
                        timeframe = selectedScenario.embeddedTimeframe,
                        expiryLabel = selectedScenario.embeddedExpiry,
                        countdownSeconds = countdown,
                        payoutPercent = selectedScenario.embeddedPayoutPercent
                    )
                    onRunScan(copy)
                }

                if (!isValidatedSuccess) {
                    Button(
                        onClick = { triggerDemoScan() },
                        enabled = !isScanning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("demo_lab_scan_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NeonCyan,
                            contentColor = PureBlack
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Analytics, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isScanning) "ANALYZING..." else "SCAN CHART",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                when (scanState) {
                    is DemoScanUiState.Idle -> Unit
                    is DemoScanUiState.Scanning -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = GlassSurface,
                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(scanState.progress.stage.label, color = NeonCyan, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                    is DemoScanUiState.Error -> {
                        NonBlockingErrorPill(message = scanState.message)
                    }
                    is DemoScanUiState.Success -> {
                        if (isValidatedSuccess) {
                            FloatingSignalResultCard(
                                result = successResult,
                                onViewAnalysis = {
                                    if (successResult.id > 0L) onOpenSignalDetail(successResult.id)
                                }
                            )
                        } else {
                            NonBlockingErrorPill(
                                message = scanState.result.shortDecisionReason.ifBlank {
                                    "No clean setup — sideways, S/R conflict, or insufficient candles"
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
