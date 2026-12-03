package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PriceCheck
import androidx.compose.material.icons.filled.Timeline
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.analysis.AccuracyBucket
import com.example.domain.analysis.SignalPerformanceTracker
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    signals: List<TradingSignalResult>,
    onMarkOutcome: (Long, String) -> Unit,
    onEvaluatePrice: (Long, Double) -> Unit,
    onOpenDetail: (Long) -> Unit,
    onClearAll: () -> Unit,
    onBack: () -> Unit
) {
    val summary = remember(signals) { SignalPerformanceTracker.summarize(signals) }
    val winRateText = if (summary.evaluatedCount >= 5 && summary.overallAccuracyPercent != null) {
        "${summary.overallAccuracyPercent}% (${summary.wins}/${summary.evaluatedCount})"
    } else if (summary.evaluatedCount > 0 && summary.overallAccuracyPercent != null) {
        "${summary.overallAccuracyPercent}% (${summary.wins}/${summary.evaluatedCount} • sample <5)"
    } else {
        "Unvalidated (0 evaluated)"
    }

    var evaluatingSignal by remember { mutableStateOf<TradingSignalResult?>(null) }
    var exitPriceInput by remember { mutableStateOf("") }

    evaluatingSignal?.let { target ->
        val entryVal = target.entryPrice ?: target.ocrDetectedPrice?.toDoubleOrNull()
        AlertDialog(
            onDismissRequest = { evaluatingSignal = null },
            containerColor = GlassSurfaceElevated,
            title = {
                Text("Evaluate Against Market Price", color = TextPrimary)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${target.assetName} (${target.detectedExpiryLabel}) • ${target.signalStrengthLabel}",
                        style = MaterialTheme.typography.labelLarge,
                        color = NeonCyan
                    )
                    Text(
                        text = if (entryVal != null) {
                            "Recorded entry price: $entryVal"
                        } else {
                            "No entry price was captured from OCR; mark WIN/LOSS manually instead."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    if (entryVal != null) {
                        OutlinedTextField(
                            value = exitPriceInput,
                            onValueChange = { exitPriceInput = it },
                            label = { Text("Subsequent Market Price") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                val parsed = exitPriceInput.toDoubleOrNull()
                Button(
                    enabled = entryVal != null && parsed != null && parsed > 0.0,
                    onClick = {
                        if (parsed != null) {
                            onEvaluatePrice(target.id, parsed)
                            evaluatingSignal = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = PureBlack)
                ) {
                    Text("Save Outcome", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { evaluatingSignal = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    val dateFormatter = remember { SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        containerColor = PureBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Signal Performance & History", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("history_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (signals.isNotEmpty()) {
                        IconButton(onClick = onClearAll, modifier = Modifier.testTag("history_clear_button")) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "Clear history", tint = SignalSellRed)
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
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 600.dp)) {
                // Overall Tracker Card
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = GlassSurfaceElevated,
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("TOTAL LOGGED", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Text("${summary.totalSignals} Signals", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("OBSERVED ACCURACY", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                            Text(winRateText, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                if (signals.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timeline,
                                contentDescription = null,
                                tint = NeonCyan.copy(alpha = 0.7f),
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = "No Signals Logged Yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Run a scan from the Floating AI Orb or Demo Chart Lab to store signal score, indicators, and verify accuracy by asset and expiry.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (summary.byAsset.isNotEmpty()) {
                            item(key = "perf_asset") {
                                AccuracyBreakdownCard("Accuracy by Asset", summary.byAsset)
                            }
                        }
                        if (summary.byExpiry.isNotEmpty()) {
                            item(key = "perf_expiry") {
                                AccuracyBreakdownCard("Accuracy by Expiry Duration", summary.byExpiry)
                            }
                        }

                        items(signals, key = { it.id }) { item ->
                            val sigColor = when (item.direction) {
                                SignalDirection.BUY_UP -> SignalBuyGreen
                                SignalDirection.SELL_DOWN -> SignalSellRed
                                SignalDirection.WAIT -> SignalWaitAmber
                                SignalDirection.NO_TRADE -> SignalNeutralGray
                            }
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = GlassSurface,
                                border = BorderStroke(1.dp, sigColor.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenDetail(item.id) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${item.assetName} • ${item.timeframe?.code ?: item.detectedTimeframeLabel} • Exp: ${item.detectedExpiryLabel}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = sigColor.copy(alpha = 0.18f)
                                        ) {
                                            Text(
                                                text = item.signalStrengthLabel.uppercase(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = sigColor,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${dateFormatter.format(Date(item.timestampMillis))} • Score ${item.signalScore}/100 • ${item.candleQualityTier.label} (${item.recognizedCandleCount.takeIf { it > 0 } ?: item.technicalSnapshot.candleCount}c)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        fontFamily = JetBrainsMonoFamily
                                    )
                                    Text(
                                        text = item.indicatorAgreementSummary.takeIf { it.isNotBlank() && it != "Unavailable" }
                                            ?: "${item.marketTrend} • ${item.candlestickPattern}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                    if (item.entryPrice != null) {
                                        val exitNote = item.evaluatedExitPrice?.let { " -> Exit: $it" } ?: ""
                                        Text(
                                            text = "Entry Price: ${item.entryPrice}$exitNote",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NeonCyan,
                                            fontFamily = JetBrainsMonoFamily
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Outcome:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                        listOf("WIN", "LOSS", "PENDING").forEach { tag ->
                                            val active = item.backtestOutcome == tag
                                            val tagColor = when (tag) {
                                                "WIN" -> SignalBuyGreen
                                                "LOSS" -> SignalSellRed
                                                else -> SignalWaitAmber
                                            }
                                            FilterChip(
                                                selected = active,
                                                onClick = { onMarkOutcome(item.id, tag) },
                                                label = { Text(tag, fontSize = 10.sp) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = tagColor.copy(alpha = 0.22f),
                                                    selectedLabelColor = tagColor,
                                                    containerColor = PureBlack,
                                                    labelColor = TextMuted
                                                )
                                            )
                                        }
                                    }
                                    if (item.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN)) {
                                        OutlinedButton(
                                            onClick = {
                                                exitPriceInput = item.evaluatedExitPrice?.toString()
                                                    ?: item.entryPrice?.toString()
                                                    ?: ""
                                                evaluatingSignal = item
                                            },
                                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f)),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                                            shape = RoundedCornerShape(10.dp)
                                        ) {
                                            Icon(Icons.Default.PriceCheck, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.size(6.dp))
                                            Text("Verify Against Subsequent Price", fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccuracyBreakdownCard(title: String, buckets: List<AccuracyBucket>) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = GlassSurface,
        border = BorderStroke(1.dp, GlassBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = NeonCyan)
            HorizontalDivider(color = GlassBorder)
            buckets.take(6).forEach { bucket ->
                val accText = if (bucket.accuracyPercent != null) {
                    "${bucket.accuracyPercent}% (${bucket.wins}/${bucket.evaluatedCount}) • ${bucket.totalSignals} logged"
                } else {
                    "Pending (${bucket.totalSignals} logged)"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(bucket.key, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, fontWeight = FontWeight.Medium)
                    Text(accText, style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = JetBrainsMonoFamily)
                }
            }
        }
    }
}
