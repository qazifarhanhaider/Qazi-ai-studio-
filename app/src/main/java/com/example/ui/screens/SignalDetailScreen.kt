package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
fun SignalDetailScreen(
    signal: TradingSignalResult?,
    onBack: () -> Unit
) {
    val formatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        containerColor = PureBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Technical Breakdown", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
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
        if (signal == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Text("Signal record not found.", color = TextSecondary)
            }
            return@Scaffold
        }

        val sigColor = when (signal.direction) {
            SignalDirection.BUY_UP -> SignalBuyGreen
            SignalDirection.SELL_DOWN -> SignalSellRed
            SignalDirection.WAIT -> SignalWaitAmber
            SignalDirection.NO_TRADE -> SignalNeutralGray
        }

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
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = GlassSurfaceElevated,
                    border = BorderStroke(1.2.dp, sigColor.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "DETECTED: ${signal.assetName} (${signal.assetDetectionSource})",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (signal.assetNeedsVerification) SignalWaitAmber else NeonCyan
                        )
                        Text(
                            text = "FINAL RESULT: ${signal.direction.label}",
                            style = MaterialTheme.typography.headlineMedium,
                            color = sigColor,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Chart Timeframe: ${signal.detectedTimeframeLabel} • Expiry: ${signal.detectedExpiryLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary
                        )
                        Text(
                            text = "Analyzed: ${formatter.format(Date(signal.timestampMillis))} • Model: ${signal.modelUsed}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }
                }

                DetailSectionCard("Evidence & Market Assessment") {
                    Text(signal.explanation, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    DetailLine("Market Trend", signal.marketTrend)
                    DetailLine("Market Condition", signal.marketCondition)
                    DetailLine("Candlestick Pattern", signal.candlestickPattern)
                    DetailLine("Price Action", signal.priceActionSummary)
                    DetailLine("Support & Resistance", signal.supportResistanceSummary)
                    DetailLine("Momentum", signal.momentumSummary)
                    DetailLine("Volatility", signal.volatilitySummary)
                    DetailLine("Higher TF Confirm", signal.higherTimeframeSummary)
                    DetailLine("OCR Price Readout", signal.ocrDetectedPrice ?: "Unavailable")
                    DetailLine("Candle Countdown", signal.countdownAtScan ?: "Unavailable")
                    DetailLine("Secondary Verification", signal.secondaryVerificationStatus)
                    DetailLine("Data Quality", signal.dataQuality)
                    DetailLine(
                        "Historical Confidence",
                        if (signal.historicalConfidencePercent != null) {
                            "${signal.historicalConfidencePercent}% (${signal.historicalSampleCount} evaluated)"
                        } else {
                            "Unvalidated (${signal.historicalSampleCount}/5 backtested)"
                        }
                    )
                }

                DetailSectionCard("Technical Indicators (Strict OHLC)") {
                    val t = signal.technicalSnapshot
                    DetailLine("Candles Extracted", "${t.candleCount}")
                    DetailLine("EMA Status", t.emaStatus)
                    DetailLine("EMA 9 / 20", "${t.ema9?.let { String.format("%.5f", it) } ?: "Unavailable"} / ${t.ema20?.let { String.format("%.5f", it) } ?: "Unavailable"}")
                    DetailLine("EMA 50 / 200", "${t.ema50?.let { String.format("%.5f", it) } ?: "Unavailable"} / ${t.ema200?.let { String.format("%.5f", it) } ?: "Unavailable"}")
                    DetailLine("MA Crossover", t.maCrossover)
                    DetailLine("RSI (14)", t.rsiStatus)
                    DetailLine("MACD (12,26,9)", t.macdStatus)
                    DetailLine("Bollinger Bands (20,2)", t.bollingerStatus)
                    DetailLine("ATR (14)", t.atrStatus)
                    DetailLine("Stochastic RSI", t.stochRsiStatus)
                    DetailLine("Market Structure", t.structureSummary)
                }

                DetailSectionCard("Multi-Timeframe Agreement") {
                    if (signal.timeframeAgreement.isEmpty()) {
                        Text("Higher timeframe breakdown unavailable for unverified chart interval.", color = TextSecondary)
                    } else {
                        signal.timeframeAgreement.forEach { tf ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = tf.timeframe.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = NeonCyan,
                                    fontFamily = JetBrainsMonoFamily
                                )
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = tf.bias,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (tf.available) TextPrimary else TextMuted,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = tf.note,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                            HorizontalDivider(color = GlassBorder)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailSectionCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = GlassSurface,
        border = BorderStroke(1.dp, GlassBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, color = NeonCyan)
            HorizontalDivider(color = GlassBorder)
            content()
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, fontWeight = FontWeight.Medium)
    }
}
