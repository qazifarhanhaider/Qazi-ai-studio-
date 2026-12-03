package com.example.domain.analysis

import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DetectedCandle
import com.example.domain.model.SignalDirection
import kotlin.math.roundToInt

data class BacktestSeriesSpec(
    val assetPair: String,
    val timeframe: ChartTimeframe,
    val expiryLabel: String,
    val expiryCandlesAhead: Int,
    val marketCondition: String,
    val candles: List<DetectedCandle>
)

data class BacktestSampleRecord(
    val assetPair: String,
    val timeframe: ChartTimeframe,
    val expiryLabel: String,
    val marketCondition: String,
    val isOutOfSample: Boolean,
    val signal: SignalDirection,
    val strengthLabel: String,
    val signalScore: Int,
    val entryPrice: Double,
    val exitPrice: Double,
    val outcome: String, // "WIN", "LOSS", "DRAW", "WAIT"
    val netPayoutUnits: Double
)

data class BacktestSegmentStats(
    val label: String,
    val totalBarsEvaluated: Int,
    val directionalTrades: Int,
    val waitOrNoTradeCount: Int,
    val wins: Int,
    val losses: Int,
    val draws: Int,
    val winRatePercent: Double?,
    val netPayoutUnits: Double,
    val expectancyPerTrade: Double?,
    val payoutRatioUsed: Double,
    val breakEvenWinRatePercent: Double
)

data class BacktestSuiteReport(
    val inSample: BacktestSegmentStats,
    val outOfSample: BacktestSegmentStats,
    val byAsset: List<BacktestSegmentStats>,
    val byTimeframe: List<BacktestSegmentStats>,
    val byExpiry: List<BacktestSegmentStats>,
    val byCondition: List<BacktestSegmentStats>,
    val records: List<BacktestSampleRecord>
)

object BacktestValidator {

    fun evaluateSuite(
        seriesList: List<BacktestSeriesSpec>,
        payoutRatio: Double = 0.82,
        warmupBars: Int = 36
    ): BacktestSuiteReport {
        val allRecords = mutableListOf<BacktestSampleRecord>()
        val cleanPayout = payoutRatio.coerceIn(0.50, 0.98)

        for (spec in seriesList) {
            val candles = spec.candles
            val horizon = spec.expiryCandlesAhead.coerceAtLeast(1)
            val maxEntryIndex = candles.size - horizon - 1
            if (maxEntryIndex < warmupBars) continue

            val splitIndex = warmupBars + ((maxEntryIndex - warmupBars + 1) / 2)

            for (i in warmupBars..maxEntryIndex) {
                val window = candles.subList(0, i + 1)
                val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(window)
                val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(window)
                val pattern = TechnicalAnalysisEngine.detectCandlePattern(window)
                val mtf = TechnicalAnalysisEngine.evaluateMultiTimeframes(window, spec.timeframe)

                val synthesis = TechnicalAnalysisEngine.synthesizeLocalSignal(
                    candles = window,
                    technical = tech,
                    priceAction = pa,
                    detectedPattern = pattern,
                    multiTimeframes = mtf,
                    countdownIsFinalTwoSeconds = false,
                    assetVerified = true,
                    timeframeVerified = true,
                    isDataStale = false
                )

                val entryPrice = window.last().close
                val exitPrice = candles[i + horizon].close

                val (outcome, netPayout) = when (synthesis.direction) {
                    SignalDirection.BUY_UP -> when {
                        exitPrice > entryPrice -> "WIN" to cleanPayout
                        exitPrice < entryPrice -> "LOSS" to -1.0
                        else -> "DRAW" to 0.0
                    }
                    SignalDirection.SELL_DOWN -> when {
                        exitPrice < entryPrice -> "WIN" to cleanPayout
                        exitPrice > entryPrice -> "LOSS" to -1.0
                        else -> "DRAW" to 0.0
                    }
                    SignalDirection.WAIT, SignalDirection.NO_TRADE -> "WAIT" to 0.0
                }

                allRecords.add(
                    BacktestSampleRecord(
                        assetPair = spec.assetPair,
                        timeframe = spec.timeframe,
                        expiryLabel = spec.expiryLabel,
                        marketCondition = spec.marketCondition,
                        isOutOfSample = i >= splitIndex,
                        signal = synthesis.direction,
                        strengthLabel = synthesis.signalStrengthLabel,
                        signalScore = synthesis.signalScore,
                        entryPrice = entryPrice,
                        exitPrice = exitPrice,
                        outcome = outcome,
                        netPayoutUnits = netPayout
                    )
                )
            }
        }

        val inSampleStats = summarizeBucket("In-Sample", allRecords.filter { !it.isOutOfSample }, cleanPayout)
        val outOfSampleStats = summarizeBucket("Out-of-Sample", allRecords.filter { it.isOutOfSample }, cleanPayout)
        val oosOnly = allRecords.filter { it.isOutOfSample }.ifEmpty { allRecords }

        return BacktestSuiteReport(
            inSample = inSampleStats,
            outOfSample = outOfSampleStats,
            byAsset = oosOnly.groupBy { it.assetPair }.map { (k, v) -> summarizeBucket(k, v, cleanPayout) },
            byTimeframe = oosOnly.groupBy { it.timeframe.code }.map { (k, v) -> summarizeBucket(k, v, cleanPayout) },
            byExpiry = oosOnly.groupBy { it.expiryLabel }.map { (k, v) -> summarizeBucket(k, v, cleanPayout) },
            byCondition = oosOnly.groupBy { it.marketCondition }.map { (k, v) -> summarizeBucket(k, v, cleanPayout) },
            records = allRecords
        )
    }

    private fun summarizeBucket(
        label: String,
        records: List<BacktestSampleRecord>,
        payoutRatio: Double
    ): BacktestSegmentStats {
        val wins = records.count { it.outcome == "WIN" }
        val losses = records.count { it.outcome == "LOSS" }
        val draws = records.count { it.outcome == "DRAW" }
        val directional = wins + losses
        val waits = records.count { it.outcome == "WAIT" }
        val winRate = if (directional > 0) ((wins * 1000.0 / directional).roundToInt() / 10.0) else null
        val netUnits = records.sumOf { it.netPayoutUnits }
        val expectancy = if (directional > 0) netUnits / directional else null
        val breakEvenPct = ((1.0 / (1.0 + payoutRatio)) * 1000.0).roundToInt() / 10.0

        return BacktestSegmentStats(
            label = label,
            totalBarsEvaluated = records.size,
            directionalTrades = directional,
            waitOrNoTradeCount = waits,
            wins = wins,
            losses = losses,
            draws = draws,
            winRatePercent = winRate,
            netPayoutUnits = (netUnits * 100.0).roundToInt() / 100.0,
            expectancyPerTrade = expectancy?.let { (it * 1000.0).roundToInt() / 1000.0 },
            payoutRatioUsed = payoutRatio,
            breakEvenWinRatePercent = breakEvenPct
        )
    }
}
