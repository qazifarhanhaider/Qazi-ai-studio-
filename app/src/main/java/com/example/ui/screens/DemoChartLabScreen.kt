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
import androidx.compose.material3.OutlinedButton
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
import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.PendingDemoTrade
import com.example.domain.model.SignalDirection
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.service.AutoTradeSettingsDialog
import com.example.service.ChartLaserScanningOverlay
import com.example.service.FloatingAutoTradeStatusCard
import com.example.service.FloatingSignalResultCard
import com.example.service.TechnicalErrorIndicatorCard
import com.example.ui.components.DemoChartBitmapGenerator
import com.example.ui.components.DemoScenario
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SignalBuyGreen
import com.example.ui.theme.SignalSellRed
import com.example.ui.theme.SignalWaitAmber
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.DemoScanUiState
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DemoChartLabScreen(
    settings: UserSettings,
    sessionState: AutoTradeSessionState,
    pendingDemoTrade: PendingDemoTrade?,
    manualConfirmPrompt: AutoTradeDecision.ManualConfirmationRequired?,
    statusNote: String?,
    scanState: DemoScanUiState,
    onRunScan: (android.graphics.Bitmap) -> Unit,
    onResetScan: () -> Unit,
    onUpdateTradeAmount: (Double) -> Unit,
    onUpdateLossLimit: (Double) -> Unit,
    onToggleAutoTrade: (Boolean) -> Unit,
    onConfirmRealMoney: (Boolean) -> Unit,
    onUpdateMinSignalStrength: (Int) -> Unit,
    onStartNewAutoTradeSession: () -> Unit,
    onStopAutoTrade: () -> Unit,
    onSettleDemoTrade: (Double) -> Unit,
    onConfirmManualRealTrade: (AutoTradeDecision.ManualConfirmationRequired) -> Unit,
    onDismissManualRealTrade: () -> Unit,
    onOpenSignalDetail: (Long) -> Unit,
    onBack: () -> Unit
) {
    var selectedScenario by remember { mutableStateOf(DemoScenario.USD_JPY_BULLISH) }
    var showAutoTradeModal by remember { mutableStateOf(false) }
    var countdown by remember(selectedScenario) {
        mutableIntStateOf(selectedScenario.embeddedTimeframe.seconds.coerceAtMost(59))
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

    val currentDiagnosticResult = (scanState as? DemoScanUiState.Success)?.result
    val enrichedSession = sessionState.copy(
        currentAsset = currentDiagnosticResult?.assetName ?: selectedScenario.embeddedAsset,
        currentTimeframe = currentDiagnosticResult?.timeframe?.code ?: selectedScenario.embeddedTimeframe.code,
        currentExpiry = currentDiagnosticResult?.detectedExpiryLabel ?: selectedScenario.embeddedExpiry ?: "00:01:00",
        nextSignalStatus = statusNote ?: sessionState.nextSignalStatus
    )

    // Continuous Repeated Auto-Trade Cycle in Demo Chart Lab:
    // Auto-settles active demo trade when its expiry arrives and immediately launches the next fresh scan cycle.
    var hadPendingTrade by remember { mutableStateOf(false) }
    LaunchedEffect(pendingDemoTrade, settings.autoTradeEnabled, sessionState.sessionLossLimitReached) {
        if (pendingDemoTrade != null) {
            hadPendingTrade = true
            if (settings.autoTradeEnabled && !sessionState.sessionLossLimitReached) {
                while (System.currentTimeMillis() < pendingDemoTrade.settleAtMillis) {
                    delay(500L)
                }
                val livePrice = candles.lastOrNull()?.close ?: pendingDemoTrade.entryPrice
                onSettleDemoTrade(livePrice)
            }
        } else if (hadPendingTrade) {
            hadPendingTrade = false
            val canRepeat = settings.autoTradeEnabled &&
                !sessionState.sessionLossLimitReached &&
                sessionState.consecutiveLosses < settings.maxConsecutiveLosses &&
                sessionState.tradesExecuted < settings.maxTradesPerSession
            if (canRepeat) {
                delay(650L)
                val nextBitmap = DemoChartBitmapGenerator.renderChartBitmap(
                    candles = candles,
                    asset = selectedScenario.embeddedAsset,
                    timeframe = selectedScenario.embeddedTimeframe,
                    expiryLabel = selectedScenario.embeddedExpiry,
                    countdownSeconds = countdown,
                    payoutPercent = selectedScenario.embeddedPayoutPercent
                )
                onRunScan(nextBitmap)
            }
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
                    if (currentDiagnosticResult != null && currentDiagnosticResult.id > 0L) {
                        IconButton(
                            onClick = { onOpenSignalDetail(currentDiagnosticResult.id) },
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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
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

                if (scanState is DemoScanUiState.Idle) {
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
                        Text("SCAN CHART", fontWeight = FontWeight.Bold)
                    }
                }

                if (showAutoTradeModal) {
                    AutoTradeSettingsDialog(
                        settings = settings,
                        sessionState = enrichedSession,
                        onUpdateTradeAmount = onUpdateTradeAmount,
                        onUpdateLossLimit = onUpdateLossLimit,
                        onToggleAutoTrade = onToggleAutoTrade,
                        onConfirmRealMoney = onConfirmRealMoney,
                        onUpdateMinSignalStrength = onUpdateMinSignalStrength,
                        onStartNewSession = onStartNewAutoTradeSession,
                        onEmergencyStop = onStopAutoTrade,
                        onDismiss = { showAutoTradeModal = false }
                    )
                } else {
                    if (settings.autoTradeEnabled ||
                        sessionState.sessionLossLimitReached ||
                        pendingDemoTrade != null ||
                        sessionState.latestExecution != null
                    ) {
                        FloatingAutoTradeStatusCard(
                            settings = settings,
                            sessionState = enrichedSession,
                            pendingDemoTrade = pendingDemoTrade,
                            onStartNewSession = onStartNewAutoTradeSession,
                            onStopAutoTrade = onStopAutoTrade
                        )
                    }

                    if (pendingDemoTrade != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val winPrice = if (pendingDemoTrade.direction == SignalDirection.BUY_UP) {
                                        pendingDemoTrade.entryPrice + 0.05
                                    } else {
                                        pendingDemoTrade.entryPrice - 0.05
                                    }
                                    onSettleDemoTrade(winPrice)
                                },
                                modifier = Modifier.weight(1f).height(48.dp),
                                border = BorderStroke(1.dp, SignalBuyGreen),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalBuyGreen),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("SETTLE DEMO WIN", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    val lossPrice = if (pendingDemoTrade.direction == SignalDirection.BUY_UP) {
                                        pendingDemoTrade.entryPrice - 0.05
                                    } else {
                                        pendingDemoTrade.entryPrice + 0.05
                                    }
                                    onSettleDemoTrade(lossPrice)
                                },
                                modifier = Modifier.weight(1f).height(48.dp),
                                border = BorderStroke(1.dp, SignalSellRed),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = SignalSellRed),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("SETTLE DEMO LOSS", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (manualConfirmPrompt != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = SignalWaitAmber.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, SignalWaitAmber)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("MANUAL REAL TRADE CONFIRMATION", color = SignalWaitAmber, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Text(manualConfirmPrompt.reason, color = TextPrimary, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { onConfirmManualRealTrade(manualConfirmPrompt) },
                                        modifier = Modifier.weight(1f).height(48.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = SignalWaitAmber, contentColor = PureBlack)
                                    ) { Text("LOG CONFIRMED", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                    OutlinedButton(
                                        onClick = onDismissManualRealTrade,
                                        modifier = Modifier.weight(1f).height(48.dp)
                                    ) { Text("DISMISS", fontSize = 11.sp) }
                                }
                            }
                        }
                    }

                    when (scanState) {
                        is DemoScanUiState.Idle -> Unit
                        is DemoScanUiState.Scanning -> {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = GlassSurface,
                                border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.4f))
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(scanState.progress.stage.label, color = NeonCyan, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                        is DemoScanUiState.Error -> {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = SignalSellRed.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, SignalSellRed.copy(alpha = 0.5f))
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text("ANALYSIS ERROR", style = MaterialTheme.typography.labelLarge, color = SignalSellRed)
                                    Spacer(Modifier.height(4.dp))
                                    Text(scanState.message, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                                }
                            }
                        }
                        is DemoScanUiState.Success -> {
                            val biasDir = scanState.result.dominantBiasDirection
                            if (biasDir == SignalDirection.BUY_UP || biasDir == SignalDirection.SELL_DOWN) {
                                FloatingSignalResultCard(
                                    result = scanState.result,
                                    onTryAgain = { triggerDemoScan() },
                                    onOpenAutoTrade = { showAutoTradeModal = true }
                                )
                            } else {
                                TechnicalErrorIndicatorCard(
                                    errorText = scanState.result.shortDecisionReason.ifBlank {
                                        "Chart data unreadable or insufficient candles — try a valid chart."
                                    },
                                    onTryAgain = { triggerDemoScan() },
                                    onOpenAutoTrade = { showAutoTradeModal = true }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
