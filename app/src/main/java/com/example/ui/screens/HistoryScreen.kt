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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Timeline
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    onOpenDetail: (Long) -> Unit,
    onClearAll: () -> Unit,
    onBack: () -> Unit
) {
    val evaluated = signals.filter { it.backtestOutcome == "WIN" || it.backtestOutcome == "LOSS" }
    val wins = evaluated.count { it.backtestOutcome == "WIN" }
    val winRateText = if (evaluated.size >= 5) {
        "${((wins.toDouble() / evaluated.size) * 100).toInt()}% (${wins}/${evaluated.size})"
    } else {
        "Needs >=5 rated (${evaluated.size}/5)"
    }

    val dateFormatter = remember { SimpleDateFormat("MMM dd, HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        containerColor = PureBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Signal History & Backtest", style = MaterialTheme.typography.titleLarge) },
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
                // Backtest Summary Card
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
                            Text("${signals.size} Signals", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("VALIDATED WIN RATE", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                            Text(winRateText, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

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
                                text = "Run a scan from the Floating AI Orb or Demo Chart Lab to store verified analysis logs for backtesting.",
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
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${item.assetName} • ${item.timeframe?.code ?: item.detectedTimeframeLabel}",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = sigColor.copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = item.direction.actionTitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = sigColor,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${dateFormatter.format(Date(item.timestampMillis))} • ${item.dataQuality}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        fontFamily = JetBrainsMonoFamily
                                    )
                                    Text(
                                        text = "${item.marketTrend} • ${item.candlestickPattern}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                    // Backtest outcome tagging
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Backtest:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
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
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
