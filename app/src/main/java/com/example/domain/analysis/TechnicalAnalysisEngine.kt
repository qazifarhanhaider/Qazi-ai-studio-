package com.example.domain.analysis

import com.example.domain.model.CandlePattern
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DetectedCandle
import com.example.domain.model.PriceActionSnapshot
import com.example.domain.model.ScoreComponent
import com.example.domain.model.SignalDirection
import com.example.domain.model.SignalQualityCheckItem
import com.example.domain.model.SupportResistanceAnalysis
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TimeframeReading
import com.example.domain.model.VolatilityAnalysis
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object TechnicalAnalysisEngine {

    fun computeEmaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.size < period || period <= 0) return emptyList()
        val k = 2.0 / (period + 1)
        val initialSma = values.take(period).average()
        val result = MutableList(values.size) { Double.NaN }
        result[period - 1] = initialSma
        var prev = initialSma
        for (i in period until values.size) {
            val current = values[i] * k + prev * (1.0 - k)
            result[i] = current
            prev = current
        }
        return result
    }

    fun computeEma(values: List<Double>, period: Int): Double? {
        val series = computeEmaSeries(values, period)
        return series.lastOrNull()?.takeIf { !it.isNaN() }
    }

    fun computeRsi14(closes: List<Double>): Double? {
        val period = 14
        if (closes.size <= period) return null
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0) gainSum += diff else lossSum += -diff
        }
        var avgGain = gainSum / period
        var avgLoss = lossSum / period
        for (i in (period + 1) until closes.size) {
            val diff = closes[i] - closes[i - 1]
            val gain = if (diff > 0) diff else 0.0
            val loss = if (diff < 0) -diff else 0.0
            avgGain = ((avgGain * (period - 1)) + gain) / period
            avgLoss = ((avgLoss * (period - 1)) + loss) / period
        }
        if (avgLoss == 0.0) return 100.0
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    fun computeMacd(closes: List<Double>): Triple<Double, Double, Double>? {
        if (closes.size < 35) return null
        val ema12 = computeEmaSeries(closes, 12)
        val ema26 = computeEmaSeries(closes, 26)
        val macdLineSeries = mutableListOf<Double>()
        for (i in closes.indices) {
            val fast = ema12[i]
            val slow = ema26[i]
            if (!fast.isNaN() && !slow.isNaN()) {
                macdLineSeries.add(fast - slow)
            }
        }
        if (macdLineSeries.size < 9) return null
        val signalSeries = computeEmaSeries(macdLineSeries, 9)
        val macd = macdLineSeries.last()
        val signal = signalSeries.lastOrNull()?.takeIf { !it.isNaN() } ?: return null
        return Triple(macd, signal, macd - signal)
    }

    fun computeBollingerBands(closes: List<Double>, period: Int = 20): Triple<Double, Double, Double>? {
        if (closes.size < period) return null
        val window = closes.takeLast(period)
        val mean = window.average()
        val variance = window.sumOf { (it - mean) * (it - mean) } / period
        val stdDev = sqrt(variance)
        return Triple(mean + 2.0 * stdDev, mean, mean - 2.0 * stdDev)
    }

    fun computeAtr14(candles: List<DetectedCandle>): Double? {
        val period = 14
        if (candles.size <= period) return null
        val trueRanges = mutableListOf<Double>()
        for (i in 1 until candles.size) {
            val cur = candles[i]
            val prevClose = candles[i - 1].close
            val tr = max(
                cur.high - cur.low,
                max(abs(cur.high - prevClose), abs(cur.low - prevClose))
            )
            trueRanges.add(tr)
        }
        if (trueRanges.size < period) return null
        var atr = trueRanges.take(period).average()
        for (i in period until trueRanges.size) {
            atr = ((atr * (period - 1)) + trueRanges[i]) / period
        }
        return atr
    }

    fun computeStochRsi(closes: List<Double>): Pair<Double, Double>? {
        val period = 14
        if (closes.size < period * 2 + 3) return null
        val rsiValues = mutableListOf<Double>()
        for (end in (period + 1)..closes.size) {
            computeRsi14(closes.subList(0, end))?.let { rsiValues.add(it) }
        }
        if (rsiValues.size < period + 3) return null
        val kSeries = mutableListOf<Double>()
        for (i in (period - 1) until rsiValues.size) {
            val window = rsiValues.subList(i - period + 1, i + 1)
            val minRsi = window.minOrNull() ?: 0.0
            val maxRsi = window.maxOrNull() ?: 100.0
            val range = maxRsi - minRsi
            val k = if (range <= 1e-6) 50.0 else ((rsiValues[i] - minRsi) / range) * 100.0
            kSeries.add(k)
        }
        if (kSeries.size < 3) return null
        val kLatest = kSeries.last()
        val dLatest = kSeries.takeLast(3).average()
        return kLatest to dLatest
    }

    fun detectCandlePattern(candles: List<DetectedCandle>): CandlePattern {
        if (candles.isEmpty()) return CandlePattern.NONE
        val latest = candles.last()
        val prev = candles.getOrNull(candles.size - 2)
        val prev2 = candles.getOrNull(candles.size - 3)

        val recentRanges = candles.takeLast(min(14, candles.size)).map { (it.high - it.low).coerceAtLeast(1e-6) }.sorted()
        val medianRange = if (recentRanges.isNotEmpty()) recentRanges[recentRanges.size / 2] else (latest.high - latest.low).coerceAtLeast(1e-6)
        val latestRange = (latest.high - latest.low).coerceAtLeast(1e-6)

        // 3-candle reversal patterns: Morning Star & Evening Star
        if (prev2 != null && prev != null) {
            val prev2Mid = (prev2.open + prev2.close) / 2.0
            val starSmallBody = prev.bodyRatio <= 0.36
            if (!prev2.isBullish && prev2.bodyRatio >= 0.38 && starSmallBody &&
                latest.isBullish && latest.bodyRatio >= 0.38 && latest.close >= prev2Mid
            ) {
                return CandlePattern.MORNING_STAR
            }
            if (prev2.isBullish && prev2.bodyRatio >= 0.38 && starSmallBody &&
                !latest.isBullish && latest.bodyRatio >= 0.38 && latest.close <= prev2Mid
            ) {
                return CandlePattern.EVENING_STAR
            }
        }

        // 2-candle Engulfing patterns
        if (prev != null) {
            val prevBodyLow = min(prev.open, prev.close)
            val prevBodyHigh = max(prev.open, prev.close)
            val curBodyLow = min(latest.open, latest.close)
            val curBodyHigh = max(latest.open, latest.close)
            if (!prev.isBullish && latest.isBullish && curBodyLow <= prevBodyLow && curBodyHigh >= prevBodyHigh && latest.bodyRatio > 0.35) {
                return CandlePattern.BULLISH_ENGULFING
            }
            if (prev.isBullish && !latest.isBullish && curBodyLow <= prevBodyLow && curBodyHigh >= prevBodyHigh && latest.bodyRatio > 0.35) {
                return CandlePattern.BEARISH_ENGULFING
            }
        }

        // Single-candle patterns
        if (latest.bodyRatio <= 0.12) {
            return CandlePattern.DOJI
        }
        if (latest.lowerWickRatio >= 0.58 && latest.upperWickRatio <= 0.15 && latest.bodyRatio <= 0.32) {
            return if (latest.closePositionRatio >= 0.65) CandlePattern.HAMMER else CandlePattern.PIN_BAR
        }
        if (latest.upperWickRatio >= 0.58 && latest.lowerWickRatio <= 0.15 && latest.bodyRatio <= 0.32) {
            return if (latest.closePositionRatio <= 0.35) CandlePattern.SHOOTING_STAR else CandlePattern.PIN_BAR
        }
        if (latest.lowerWickRatio >= 0.60 || latest.upperWickRatio >= 0.60) {
            return CandlePattern.PIN_BAR
        }
        if (latest.isBullish && latest.bodyRatio >= 0.65 && latestRange >= medianRange * 1.10 && latest.upperWickRatio <= 0.22) {
            return CandlePattern.STRONG_BULLISH
        }
        if (!latest.isBullish && latest.bodyRatio >= 0.65 && latestRange >= medianRange * 1.10 && latest.lowerWickRatio <= 0.22) {
            return CandlePattern.STRONG_BEARISH
        }
        return CandlePattern.NONE
    }

    fun buildTechnicalSnapshot(candles: List<DetectedCandle>): TechnicalSnapshot {
        val closes = candles.map { it.close }
        val ema9 = computeEma(closes, 9)
        val ema20 = computeEma(closes, 20)
        val ema50 = computeEma(closes, 50)
        val ema200 = computeEma(closes, 200)

        val ema9Status = if (ema9 != null) {
            "Available — ${candles.size} candles (${String.format("%.4f", ema9)})"
        } else {
            "Insufficient — ${candles.size} candles available (needs 9)"
        }
        val ema20Status = if (ema20 != null) {
            "Available — ${candles.size} candles (${String.format("%.4f", ema20)})"
        } else {
            "Insufficient — ${candles.size} candles available (needs 20)"
        }
        val ema50Status = if (ema50 != null) {
            "Available — ${candles.size} candles (${String.format("%.4f", ema50)})"
        } else {
            "Insufficient — ${candles.size} candles available (needs 50)"
        }
        val ema200Status = if (ema200 != null) {
            "Available — ${candles.size} candles (${String.format("%.4f", ema200)})"
        } else {
            "Insufficient historical data (${candles.size}/200 candles)"
        }

        val emaStatus = when {
            ema9 != null && ema20 != null && ema50 != null && ema200 != null -> when {
                ema9 > ema20 && ema20 > ema50 && ema50 > ema200 -> "Bullish (EMA 9>20>50>200 • ${candles.size}c)"
                ema9 < ema20 && ema20 < ema50 && ema50 < ema200 -> "Bearish (EMA 9<20<50<200 • ${candles.size}c)"
                else -> "Mixed (9/20/50/200 • ${candles.size}c)"
            }
            ema9 != null && ema20 != null && ema50 != null -> when {
                ema9 > ema20 && ema20 > ema50 -> "Bullish (EMA 9>20>50 • ${candles.size}c)"
                ema9 < ema20 && ema20 < ema50 -> "Bearish (EMA 9<20<50 • ${candles.size}c)"
                else -> "Mixed (9/20/50 • ${candles.size}c)"
            }
            ema9 != null && ema20 != null -> when {
                ema9 > ema20 -> "Bullish (EMA 9>20 • ${candles.size}c)"
                ema9 < ema20 -> "Bearish (EMA 9<20 • ${candles.size}c)"
                else -> "Neutral (EMA 9=20 • ${candles.size}c)"
            }
            ema9 != null -> "Partial (EMA 9 only • ${candles.size}c)"
            else -> "Insufficient — ${candles.size} candles available (needs >=9)"
        }

        val maCrossover = run {
            val e9 = computeEmaSeries(closes, 9)
            val e20 = computeEmaSeries(closes, 20)
            if (e9.size >= 22 && e20.size >= 22) {
                val prevDiff = e9[e9.lastIndex - 1] - e20[e20.lastIndex - 1]
                val curDiff = e9.last() - e20.last()
                when {
                    prevDiff <= 0 && curDiff > 0 -> "Bullish Crossover (EMA 9/20)"
                    prevDiff >= 0 && curDiff < 0 -> "Bearish Crossover (EMA 9/20)"
                    else -> "No recent crossover"
                }
            } else {
                "Insufficient — ${candles.size} candles available (needs 22)"
            }
        }

        val rsi = computeRsi14(closes)
        val rsiStatus = if (rsi != null) {
            val zone = when {
                rsi >= 70.0 -> "Overbought"
                rsi <= 30.0 -> "Oversold"
                else -> "Neutral"
            }
            "Available — ${candles.size} candles (${String.format("%.1f", rsi)} • $zone)"
        } else {
            "Insufficient — ${candles.size} candles available (needs 15)"
        }

        val macd = computeMacd(closes)
        val macdStatus = if (macd != null) {
            val dir = if (macd.third >= 0) "Bullish Hist" else "Bearish Hist"
            "Available — ${candles.size} candles ($dir)"
        } else {
            "Insufficient — ${candles.size} candles available (needs 35)"
        }

        val bb = computeBollingerBands(closes)
        val bbStatus = if (bb != null) {
            "Available — ${candles.size} candles (20,2)"
        } else {
            "Insufficient — ${candles.size} candles available (needs 20)"
        }

        val atr = computeAtr14(candles)
        val atrStatus = if (atr != null) {
            "Available — ${candles.size} candles (${String.format("%.4f", atr)})"
        } else {
            "Insufficient — ${candles.size} candles available (needs 15)"
        }

        val stoch = computeStochRsi(closes)
        val stochStatus = if (stoch != null) {
            "Available — ${candles.size} candles (K=${String.format("%.0f", stoch.first)})"
        } else {
            "Insufficient — ${candles.size} candles available (needs 31)"
        }

        val (structure, reversal) = analyzeSwingStructure(candles)

        val momentumSummary = if (candles.size >= 8) {
            val recent = candles.takeLast(4).map { it.close - it.open }
            val avgImpulse = recent.average()
            val avgRange = candles.takeLast(8).map { it.high - it.low }.average().coerceAtLeast(1e-6)
            when {
                avgImpulse > avgRange * 0.28 -> "Bullish Momentum (${candles.size}c)"
                avgImpulse < -avgRange * 0.28 -> "Bearish Momentum (${candles.size}c)"
                else -> "Balanced / Slowing (${candles.size}c)"
            }
        } else {
            "Insufficient — ${candles.size} candles available (needs 8)"
        }

        val volatilitySummary = if (atr != null && candles.size >= 15) {
            val latestRange = candles.last().high - candles.last().low
            val ratio = latestRange / atr.coerceAtLeast(1e-6)
            when {
                ratio >= 1.75 -> "Sudden Price Movement (${String.format("%.1fx", ratio)} ATR)"
                ratio >= 1.2 -> "High Volatility (${String.format("%.1fx", ratio)} ATR)"
                ratio <= 0.65 -> "Low Volatility (${String.format("%.1fx", ratio)} ATR)"
                else -> "Moderate Volatility (${String.format("%.1fx", ratio)} ATR)"
            }
        } else {
            "Insufficient — ${candles.size} candles available (needs 15)"
        }

        return TechnicalSnapshot(
            candleCount = candles.size,
            ema9 = ema9,
            ema20 = ema20,
            ema50 = ema50,
            ema200 = ema200,
            emaStatus = emaStatus,
            ema9Status = ema9Status,
            ema20Status = ema20Status,
            ema50Status = ema50Status,
            ema200Status = ema200Status,
            rsi14 = rsi,
            rsiStatus = rsiStatus,
            macdLine = macd?.first,
            macdSignal = macd?.second,
            macdHistogram = macd?.third,
            macdStatus = macdStatus,
            bollingerUpper = bb?.first,
            bollingerMid = bb?.second,
            bollingerLower = bb?.third,
            bollingerStatus = bbStatus,
            atr14 = atr,
            atrStatus = atrStatus,
            stochRsiK = stoch?.first,
            stochRsiD = stoch?.second,
            stochRsiStatus = stochStatus,
            maCrossover = maCrossover,
            structureSummary = structure,
            momentumSummary = momentumSummary,
            volatilitySummary = volatilitySummary,
            trendReversalDetected = reversal
        )
    }

    fun buildPriceActionSnapshot(candles: List<DetectedCandle>): PriceActionSnapshot {
        if (candles.size < 6) {
            return PriceActionSnapshot(
                event = "Unavailable",
                status = "Unconfirmed (<6 candles)",
                confirmed = false
            )
        }
        val latest = candles.last()
        val prev = candles[candles.lastIndex - 1]
        val avgRange = candles.takeLast(min(14, candles.size)).map { it.high - it.low }.average().coerceAtLeast(1e-6)

        // Exclude the adjacent forming/previous candle when >= 8 bars exist so normal trend progression isn't treated as a 0.00x ATR wall
        val pivotEnd = if (candles.size >= 8) candles.lastIndex - 1 else candles.lastIndex
        val swingHighs = mutableListOf<Double>()
        val swingLows = mutableListOf<Double>()
        for (i in 1 until pivotEnd) {
            val left = candles[i - 1]
            val cur = candles[i]
            val right = candles[i + 1]
            if (cur.high >= left.high && cur.high >= right.high) swingHighs.add(cur.high)
            if (cur.low <= left.low && cur.low <= right.low) swingLows.add(cur.low)
        }
        if (swingHighs.isEmpty()) {
            candles.dropLast(1).maxOfOrNull { it.high }?.let { swingHighs.add(it) }
        }
        if (swingLows.isEmpty()) {
            candles.dropLast(1).minOfOrNull { it.low }?.let { swingLows.add(it) }
        }

        val resistance = clusterLevels(swingHighs, minTolerance = avgRange * 0.25).takeLast(3)
        val support = clusterLevels(swingLows, minTolerance = avgRange * 0.25).take(3)

        val resToBreak = resistance.filter { it >= prev.close - avgRange * 0.10 }.minOrNull()
        val supToBreak = support.filter { it <= prev.close + avgRange * 0.10 }.maxOrNull()
        val nearestRes = resistance.filter { it > latest.close }.minOrNull() ?: resistance.lastOrNull()
        val nearestSup = support.filter { it < latest.close }.maxOrNull() ?: support.firstOrNull()

        val event = when {
            resToBreak != null && prev.close <= resToBreak && latest.close > resToBreak + avgRange * 0.08 && latest.isBullish -> "Breakout"
            supToBreak != null && prev.close >= supToBreak && latest.close < supToBreak - avgRange * 0.08 && !latest.isBullish -> "Breakout"
            resToBreak != null && latest.high > resToBreak && latest.close < resToBreak && latest.upperWickRatio > 0.35 -> "False Breakout"
            supToBreak != null && latest.low < supToBreak && latest.close > supToBreak && latest.lowerWickRatio > 0.35 -> "False Breakout"
            nearestRes != null && abs(latest.high - nearestRes) < avgRange * 0.38 && latest.upperWickRatio > 0.38 -> "Rejection"
            nearestSup != null && abs(latest.low - nearestSup) < avgRange * 0.38 && latest.lowerWickRatio > 0.38 -> "Rejection"
            latest.bodyRatio > 0.60 && (latest.high - latest.low) > avgRange * 1.15 -> "Momentum"
            else -> "Consolidation"
        }

        val confirmed = event in setOf("Breakout", "Rejection", "Momentum")
        return PriceActionSnapshot(
            supportLevels = support,
            resistanceLevels = resistance,
            event = event,
            status = if (confirmed) "Confirmed ($event)" else "Unconfirmed ($event)",
            confirmed = confirmed
        )
    }

    fun evaluateMultiTimeframes(
        candles: List<DetectedCandle>,
        baseTimeframe: ChartTimeframe
    ): List<TimeframeReading> {
        return ChartTimeframe.entries.map { tf ->
            when {
                tf == baseTimeframe -> {
                    val bias = inferBiasFromCandles(candles)
                    TimeframeReading(
                        timeframe = tf,
                        bias = bias,
                        available = candles.size >= 4,
                        note = if (candles.size >= 4) "Primary chart (${candles.size} candles)" else "Too few candles"
                    )
                }
                tf.seconds > baseTimeframe.seconds -> {
                    val factor = tf.seconds / baseTimeframe.seconds
                    val aggregated = aggregateCandles(candles, factor)
                    if (aggregated.size >= 4) {
                        TimeframeReading(
                            timeframe = tf,
                            bias = inferBiasFromCandles(aggregated),
                            available = true,
                            note = "Reconstructed ${aggregated.size} bars (${factor}x)"
                        )
                    } else {
                        TimeframeReading(
                            timeframe = tf,
                            bias = "Unavailable",
                            available = false,
                            note = "Needs >=${factor * 4} ${baseTimeframe.code} candles"
                        )
                    }
                }
                else -> {
                    TimeframeReading(
                        timeframe = tf,
                        bias = "Unavailable",
                        available = false,
                        note = "Sub-timeframe cannot be derived from ${baseTimeframe.code}"
                    )
                }
            }
        }
    }

    private fun aggregateCandles(candles: List<DetectedCandle>, factor: Int): List<DetectedCandle> {
        if (factor <= 1 || candles.size < factor) return emptyList()
        return candles.chunked(factor)
            .filter { it.size == factor }
            .mapIndexed { idx, group ->
                val open = group.first().open
                val close = group.last().close
                val high = group.maxOf { it.high }
                val low = group.minOf { it.low }
                val range = (high - low).coerceAtLeast(1e-6)
                val bodyTop = max(open, close)
                val bodyBot = min(open, close)
                DetectedCandle(
                    index = idx,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    isBullish = close >= open,
                    bodyRatio = (bodyTop - bodyBot) / range,
                    upperWickRatio = (high - bodyTop) / range,
                    lowerWickRatio = (bodyBot - low) / range,
                    closePositionRatio = (close - low) / range
                )
            }
    }

    private fun inferBiasFromCandles(candles: List<DetectedCandle>): String {
        if (candles.size < 4) return "Unavailable"
        val half = candles.size / 2
        val earlyAvg = candles.take(half).map { it.close }.average()
        val lateAvg = candles.drop(half).map { it.close }.average()
        val delta = lateAvg - earlyAvg
        val avgRange = candles.map { it.high - it.low }.average().coerceAtLeast(1e-6)
        return when {
            delta > avgRange * 0.45 -> "Bullish"
            delta < -avgRange * 0.45 -> "Bearish"
            else -> "Sideways"
        }
    }

    private fun analyzeSwingStructure(candles: List<DetectedCandle>): Pair<String, Boolean> {
        if (candles.size < 6) return "Insufficient Candles" to false
        val highs = mutableListOf<Double>()
        val lows = mutableListOf<Double>()
        for (i in 1 until candles.lastIndex) {
            if (candles[i].high >= candles[i - 1].high && candles[i].high >= candles[i + 1].high) {
                highs.add(candles[i].high)
            }
            if (candles[i].low <= candles[i - 1].low && candles[i].low <= candles[i + 1].low) {
                lows.add(candles[i].low)
            }
        }
        val hh = highs.zipWithNext().count { it.second > it.first }
        val lh = highs.zipWithNext().count { it.second < it.first }
        val hl = lows.zipWithNext().count { it.second > it.first }
        val ll = lows.zipWithNext().count { it.second < it.first }

        val reversal = (hh > 0 && ll > 0 && lows.lastOrNull() != null && highs.lastOrNull() != null)
        val summary = when {
            hh >= lh && hl >= ll && (hh + hl) > 0 -> "HH/HL Bullish Structure"
            lh > hh && ll > hl && (lh + ll) > 0 -> "LH/LL Bearish Structure"
            else -> "Ranging / Mixed Swings"
        }
        return summary to reversal
    }

    private fun clusterLevels(levels: List<Double>, minTolerance: Double = 0.0): List<Double> {
        if (levels.isEmpty()) return emptyList()
        val sorted = levels.sorted()
        val spread = (sorted.last() - sorted.first()).coerceAtLeast(1e-6)
        val tolerance = max(spread * 0.08, minTolerance)
        val clusters = mutableListOf<MutableList<Double>>()
        for (value in sorted) {
            val match = clusters.lastOrNull { abs(it.average() - value) <= tolerance }
            if (match != null) match.add(value) else clusters.add(mutableListOf(value))
        }
        return clusters.map { it.average() }
    }

    private fun formatAtrDistance(ratio: Double): String {
        val safe = ratio.coerceAtLeast(0.0)
        return if (safe in 1e-6..0.009) "<0.01x" else String.format("%.2fx", safe)
    }

    fun analyzeSupportResistance(
        candles: List<DetectedCandle>,
        priceAction: PriceActionSnapshot,
        atr14: Double?
    ): SupportResistanceAnalysis {
        if (candles.size < 6) {
            return SupportResistanceAnalysis(
                riskLevel = "Unavailable",
                summary = "Unavailable (<6 candles)"
            )
        }
        val latest = candles.last()
        val avgRange = candles.takeLast(min(14, candles.size)).map { it.high - it.low }.average().coerceAtLeast(1e-6)
        val atr = (atr14 ?: avgRange).coerceAtLeast(1e-6)

        // Strict overhead resistance (> latest.close) & underlying support (< latest.close) — never wrap negative broken levels!
        val supportsBelow = priceAction.supportLevels.filter { it < latest.close - 1e-9 }
        val resistancesAbove = priceAction.resistanceLevels.filter { it > latest.close + 1e-9 }
        val nearestSup = supportsBelow.maxOrNull()
        val nearestRes = resistancesAbove.minOrNull()

        val distSup = nearestSup?.let { (latest.close - it).coerceAtLeast(0.0) }
        val distRes = nearestRes?.let { (it - latest.close).coerceAtLeast(0.0) }
        val distSupAtr = distSup?.let { it / atr }
        val distResAtr = distRes?.let { it / atr }

        val recentSlice = candles.takeLast(min(2, candles.size))
        val resCheckLevel = nearestRes ?: priceAction.resistanceLevels.lastOrNull { abs(it - latest.high) <= atr * 0.45 }
        val supCheckLevel = nearestSup ?: priceAction.supportLevels.firstOrNull { abs(it - latest.low) <= atr * 0.45 }

        val recentResRejection = resCheckLevel != null && recentSlice.any { c ->
            c.high >= resCheckLevel - atr * 0.30 && c.close < resCheckLevel && c.upperWickRatio >= 0.36
        }
        val recentSupRejection = supCheckLevel != null && recentSlice.any { c ->
            c.low <= supCheckLevel + atr * 0.30 && c.close > supCheckLevel && c.lowerWickRatio >= 0.36
        }
        val recentRejection = when {
            recentResRejection -> "Bearish Rejection at Resistance"
            recentSupRejection -> "Bullish Rejection at Support"
            else -> "None"
        }

        val brokenResBelow = priceAction.resistanceLevels.filter { it <= latest.close }.maxOrNull()
        val brokenSupAbove = priceAction.supportLevels.filter { it >= latest.close }.minOrNull()

        val hadCloseBelowBrokenRes = brokenResBelow != null &&
            candles.dropLast(1).takeLast(min(5, candles.size - 1)).any { it.close <= brokenResBelow + atr * 0.04 }
        val hadCloseAboveBrokenSup = brokenSupAbove != null &&
            candles.dropLast(1).takeLast(min(5, candles.size - 1)).any { it.close >= brokenSupAbove - atr * 0.04 }

        val bullishRetest = brokenResBelow != null && hadCloseBelowBrokenRes &&
            candles.takeLast(min(3, candles.size)).any { abs(it.low - brokenResBelow) <= atr * 0.40 } &&
            latest.isBullish && latest.close >= brokenResBelow
        val bearishRetest = brokenSupAbove != null && hadCloseAboveBrokenSup &&
            candles.takeLast(min(3, candles.size)).any { abs(it.high - brokenSupAbove) <= atr * 0.40 } &&
            !latest.isBullish && latest.close <= brokenSupAbove

        val breakoutConfirmedUp = (brokenResBelow != null && hadCloseBelowBrokenRes && latest.isBullish && latest.close > brokenResBelow + atr * 0.04 && latest.upperWickRatio < 0.38) ||
            (priceAction.event == "Breakout" && latest.isBullish)
        val breakoutConfirmedDown = (brokenSupAbove != null && hadCloseAboveBrokenSup && !latest.isBullish && latest.close < brokenSupAbove - atr * 0.04 && latest.lowerWickRatio < 0.38) ||
            (priceAction.event == "Breakout" && !latest.isBullish)

        val breakoutStatus = when {
            bullishRetest -> "Bullish Breakout + Retest"
            bearishRetest -> "Bearish Breakdown + Retest"
            breakoutConfirmedUp -> "Bullish Breakout"
            breakoutConfirmedDown -> "Bearish Breakdown"
            priceAction.event == "False Breakout" -> "False Breakout Trap"
            else -> "None"
        }

        val closeOverheadRes = distResAtr != null && distResAtr <= 0.48
        val closeUnderSup = distSupAtr != null && distSupAtr <= 0.48

        val isBlockingUpside = closeOverheadRes && !breakoutConfirmedUp && !bullishRetest &&
            (recentResRejection || latest.upperWickRatio >= 0.36 || distResAtr!! <= 0.20 || (!latest.isBullish && distResAtr < 0.30))
        val isBlockingDownside = closeUnderSup && !breakoutConfirmedDown && !bearishRetest &&
            (recentSupRejection || latest.lowerWickRatio >= 0.36 || distSupAtr!! <= 0.20 || (latest.isBullish && distSupAtr < 0.30))

        val riskLevel = when {
            bullishRetest || breakoutConfirmedUp || bearishRetest || breakoutConfirmedDown ->
                "Breakout Confirmed ($breakoutStatus)"
            isBlockingUpside ->
                "High Upside Risk (${formatAtrDistance(distResAtr ?: 0.0)} ATR to res${if (recentResRejection) " + Rejection" else ""})"
            isBlockingDownside ->
                "High Downside Risk (${formatAtrDistance(distSupAtr ?: 0.0)} ATR to sup${if (recentSupRejection) " + Rejection" else ""})"
            closeOverheadRes ->
                "Moderate Risk (${formatAtrDistance(distResAtr ?: 0.0)} ATR to res — watch breakout)"
            closeUnderSup ->
                "Moderate Risk (${formatAtrDistance(distSupAtr ?: 0.0)} ATR to sup — watch breakdown)"
            else ->
                "Low Risk (Clear ATR headroom)"
        }

        val summary = buildString {
            distResAtr?.let { append("R:${formatAtrDistance(it)} ATR") } ?: append("R:Clear")
            append(" • ")
            distSupAtr?.let { append("S:${formatAtrDistance(it)} ATR") } ?: append("S:Clear")
            if (breakoutStatus != "None") append(" • $breakoutStatus")
            else if (recentRejection != "None") append(" • $recentRejection")
        }

        return SupportResistanceAnalysis(
            nearestSupport = nearestSup,
            nearestResistance = nearestRes,
            distanceToSupport = distSup,
            distanceToResistance = distRes,
            distanceToSupportAtr = distSupAtr,
            distanceToResistanceAtr = distResAtr,
            recentRejection = recentRejection,
            breakoutStatus = breakoutStatus,
            retestConfirmed = bullishRetest || bearishRetest,
            riskLevel = riskLevel,
            isBlockingUpside = isBlockingUpside,
            isBlockingDownside = isBlockingDownside,
            summary = summary
        )
    }

    fun analyzeVolatility(
        candles: List<DetectedCandle>,
        atr14: Double?
    ): VolatilityAnalysis {
        if (candles.size < 8) {
            return VolatilityAnalysis(
                atr14 = atr14,
                label = "Insufficient (${candles.size}/8c)"
            )
        }
        val baselineAtr = candles.map { it.high - it.low }.average().coerceAtLeast(1e-6)
        val effAtr = (atr14 ?: baselineAtr).coerceAtLeast(1e-6)
        val relAtr = effAtr / baselineAtr

        val recent3 = candles.takeLast(min(3, candles.size))
        val recentAvgRange = recent3.map { it.high - it.low }.average()
        val recentRangeRatio = recentAvgRange / effAtr
        val latestRangeRatio = (candles.last().high - candles.last().low) / effAtr

        val lookbackIdx = max(0, candles.lastIndex - 3)
        val netDisplacement = abs(candles.last().close - candles[lookbackIdx].close)
        val stepCount = (candles.lastIndex - lookbackIdx).coerceAtLeast(1)
        val momentumRatio = netDisplacement / (effAtr * stepCount)

        val boxCandles = candles.takeLast(min(6, candles.size))
        val boxSpan = (boxCandles.maxOf { it.high } - boxCandles.minOf { it.low }) / effAtr
        val isConsolidating = boxSpan < 1.35 && momentumRatio < 0.20
        val isTooWeak = (recentRangeRatio < 0.30 && momentumRatio < 0.18) || (isConsolidating && momentumRatio < 0.16)

        val label = when {
            latestRangeRatio >= 2.0 -> "Sudden Spike (${String.format("%.1fx", latestRangeRatio)} ATR)"
            isTooWeak -> "Compression / Weak Movement (${String.format("%.1fx", recentRangeRatio)} ATR)"
            recentRangeRatio < 0.65 && momentumRatio >= 0.20 -> "Controlled Trend Drift (${String.format("%.1fx", recentRangeRatio)} ATR)"
            recentRangeRatio < 0.65 -> "Low Volatility (${String.format("%.1fx", recentRangeRatio)} ATR • Rel ${String.format("%.1fx", relAtr)})"
            recentRangeRatio >= 1.2 -> "Expanded Volatility (${String.format("%.1fx", recentRangeRatio)} ATR)"
            else -> "Healthy Volatility (${String.format("%.1fx", recentRangeRatio)} ATR)"
        }

        return VolatilityAnalysis(
            atr14 = atr14,
            baselineAtr = baselineAtr,
            relativeAtrRatio = relAtr,
            latestRangeAtrRatio = recentRangeRatio,
            recentMomentumRatio = momentumRatio,
            isConsolidating = isConsolidating,
            isTooWeakToTrade = isTooWeak,
            label = label
        )
    }

    data class LocalSignalSynthesis(
        val direction: SignalDirection,
        val dominantBiasDirection: SignalDirection = direction,
        val isConfirmedEntrySetup: Boolean = (direction == SignalDirection.BUY_UP || direction == SignalDirection.SELL_DOWN),
        val directionalBiasNote: String = "",
        val signalStrengthLabel: String,
        val signalScore: Int,
        val bullishScore: Int,
        val bearishScore: Int,
        val neutralConflictScore: Int,
        val missingIndicatorPenalty: Int,
        val missingIndicatorNote: String,
        val supportResistanceRisk: String,
        val supportResistanceAnalysis: SupportResistanceAnalysis,
        val volatilityAnalysis: VolatilityAnalysis,
        val qualityChecks: List<SignalQualityCheckItem>,
        val shortDecisionReason: String,
        val whyDecisionTitle: String,
        val strongestSupportingEvidence: String,
        val biggestRisk: String,
        val indicatorTelemetryLine: String,
        val scoreBreakdown: List<ScoreComponent>,
        val mainReasons: List<String>,
        val indicatorAgreementSummary: String,
        val marketDirection: String,
        val marketCondition: String,
        val candlestickPattern: String,
        val priceActionNote: String,
        val higherTimeframeConfirmation: String,
        val rationale: String,
        val strengthCategory: String = "0–29 (No Signal)",
        val confidencePercent: Int = 0
    )

    private fun computeRecentMacdHistogramSlope(closes: List<Double>): Double? {
        if (closes.size < 36) return null
        val ema12 = computeEmaSeries(closes, 12)
        val ema26 = computeEmaSeries(closes, 26)
        val macdLineSeries = mutableListOf<Double>()
        for (i in closes.indices) {
            val f = ema12[i]
            val s = ema26[i]
            if (!f.isNaN() && !s.isNaN()) macdLineSeries.add(f - s)
        }
        if (macdLineSeries.size < 10) return null
        val sig = computeEmaSeries(macdLineSeries, 9)
        val lastIdx = macdLineSeries.lastIndex
        val prevIdx = lastIdx - 1
        if (sig[lastIdx].isNaN() || sig[prevIdx].isNaN()) return null
        val curHist = macdLineSeries[lastIdx] - sig[lastIdx]
        val prevHist = macdLineSeries[prevIdx] - sig[prevIdx]
        return curHist - prevHist
    }

    fun synthesizeLocalSignal(
        candles: List<DetectedCandle>,
        technical: TechnicalSnapshot,
        priceAction: PriceActionSnapshot,
        detectedPattern: CandlePattern,
        multiTimeframes: List<TimeframeReading>,
        countdownIsFinalTwoSeconds: Boolean,
        assetVerified: Boolean = true,
        timeframeVerified: Boolean = true,
        isDataStale: Boolean = false
    ): LocalSignalSynthesis {
        if (candles.size < 6) {
            return LocalSignalSynthesis(
                direction = SignalDirection.NO_TRADE,
                dominantBiasDirection = SignalDirection.NO_TRADE,
                isConfirmedEntrySetup = false,
                directionalBiasNote = "Unreadable chart (<6 candles)",
                signalStrengthLabel = "NO TRADE",
                signalScore = 0,
                bullishScore = 0,
                bearishScore = 0,
                neutralConflictScore = 0,
                missingIndicatorPenalty = 35,
                missingIndicatorNote = "Critical OHLC history missing (${candles.size}/6 minimum)",
                supportResistanceRisk = "Unavailable (<6 candles)",
                supportResistanceAnalysis = SupportResistanceAnalysis(),
                volatilityAnalysis = VolatilityAnalysis(),
                qualityChecks = listOf(
                    SignalQualityCheckItem("Candle Integrity", false, "Only ${candles.size}/6 candles", critical = true),
                    SignalQualityCheckItem("Asset ID", assetVerified, if (assetVerified) "Verified" else "Unreadable", critical = true),
                    SignalQualityCheckItem("Timeframe", timeframeVerified, if (timeframeVerified) "Verified" else "UNKNOWN TIMEFRAME", critical = true)
                ),
                shortDecisionReason = "NO TRADE: Only ${candles.size} candles recognized inside chart plot (minimum 6 required).",
                whyDecisionTitle = "WHY NO TRADE?",
                strongestSupportingEvidence = "Insufficient candle count (${candles.size}) to confirm any valid trend or setup.",
                biggestRisk = "Critical OHLC data missing (<6 candles).",
                indicatorTelemetryLine = "Candles: ${candles.size}/6 • EMA/RSI/MACD/ATR: Unavailable",
                scoreBreakdown = emptyList(),
                mainReasons = listOf("Insufficient recognized candles (${candles.size}/6 minimum)"),
                indicatorAgreementSummary = "Insufficient Data (${candles.size} candles)",
                marketDirection = "Unavailable",
                marketCondition = "Insufficient Data (${candles.size}/6 minimum candles)",
                candlestickPattern = detectedPattern.displayName,
                priceActionNote = "Insufficient candle history (${candles.size} recognized candles)",
                higherTimeframeConfirmation = "Unavailable",
                rationale = "NO TRADE: Only ${candles.size} candlestick(s) were recognized inside the chart plot. At least 6 candles are required for structure and 15+ for RSI/ATR.",
                strengthCategory = "0–29 (No Signal)"
            )
        }

        val latest = candles.last()
        val prev = candles[candles.lastIndex - 1]
        val closes = candles.map { it.close }
        val avgRange = candles.takeLast(min(14, candles.size)).map { it.high - it.low }.average().coerceAtLeast(1e-6)
        val breakdown = mutableListOf<com.example.domain.model.ScoreComponent>()
        val bullReasons = mutableListOf<String>()
        val bearReasons = mutableListOf<String>()
        val cautionReasons = mutableListOf<String>()
        var activeMaxWeight = 0

        // 1. EMA Trend (20 points max) — strictly EMA stack & price position (MACD scored separately)
        var emaBull = 0
        var emaBear = 0
        var emaDetail = "Unavailable"
        val e9 = technical.ema9
        val e20 = technical.ema20
        val e50 = technical.ema50
        val e200 = technical.ema200
        if (e9 != null && e20 != null) {
            activeMaxWeight += 20
            val emaGap = abs(e9 - e20)
            val isFlatEma = emaGap < avgRange * 0.14 && abs(latest.close - e20) < avgRange * 0.55
            when {
                isFlatEma -> {
                    emaBull += 5
                    emaBear += 5
                    emaDetail = "Flat / Tangled EMAs"
                    cautionReasons.add("Flat tangled EMAs (sideways range)")
                }
                e9 > e20 -> {
                    emaBull += 11
                    if (latest.close >= e9) emaBull += 4 else if (latest.close >= e20) emaBull += 2
                    if (e50 != null && e20 > e50) emaBull += 3 else if (e50 == null && latest.close > e20) emaBull += 3
                    if (e50 != null && e200 != null && e50 > e200) emaBull += 2 else if (e200 == null && e9 > e20) emaBull += 2
                    emaDetail = "Bullish EMA stack"
                    bullReasons.add("EMA trend bullish")
                }
                e9 < e20 -> {
                    emaBear += 11
                    if (latest.close <= e9) emaBear += 4 else if (latest.close <= e20) emaBear += 2
                    if (e50 != null && e20 < e50) emaBear += 3 else if (e50 == null && latest.close < e20) emaBear += 3
                    if (e50 != null && e200 != null && e50 < e200) emaBear += 2 else if (e200 == null && e9 < e20) emaBear += 2
                    emaDetail = "Bearish EMA stack"
                    bearReasons.add("EMA trend bearish")
                }
                else -> {
                    emaBull += 5
                    emaBear += 5
                    emaDetail = "Flat EMAs"
                }
            }
        } else if (e9 != null) {
            activeMaxWeight += 12
            if (latest.close > e9) {
                emaBull += 9
                emaDetail = "Price above EMA 9"
                bullReasons.add("Above EMA 9")
            } else {
                emaBear += 9
                emaDetail = "Price below EMA 9"
                bearReasons.add("Below EMA 9")
            }
        }
        emaBull = emaBull.coerceIn(0, 20)
        emaBear = emaBear.coerceIn(0, 20)
        breakdown.add(com.example.domain.model.ScoreComponent("EMA Trend", 20, emaBull, emaBear, emaDetail))

        // 2. MACD Momentum (20 points max — strictly only when >= 35 candles provide verified MACD)
        var macdBull = 0
        var macdBear = 0
        var macdDetail = "Unavailable (<35c)"
        val hist = technical.macdHistogram
        val macdLine = technical.macdLine
        val macdSig = technical.macdSignal
        if (hist != null && macdLine != null && macdSig != null) {
            activeMaxWeight += 20
            val slope = computeRecentMacdHistogramSlope(closes) ?: 0.0
            val isFlatMacd = abs(hist) < avgRange * 0.025 && abs(macdLine) < avgRange * 0.05
            if (isFlatMacd) {
                macdBull = 6
                macdBear = 6
                macdDetail = "Flat zero-line chop"
            } else if (hist > 0) {
                when {
                    slope >= 0 -> {
                        macdBull = 20
                        macdDetail = "Bullish expanding"
                    }
                    macdLine < 0 -> {
                        macdBull = 9
                        macdBear = 6
                        macdDetail = "Counter-trend bounce below zero"
                    }
                    else -> {
                        macdBull = 14
                        macdDetail = "Bullish easing"
                    }
                }
                bullReasons.add("MACD bullish")
            } else if (hist < 0) {
                when {
                    slope <= 0 -> {
                        macdBear = 20
                        macdDetail = "Bearish expanding"
                    }
                    macdLine > 0 -> {
                        macdBear = 8
                        macdBull = 6
                        macdDetail = "Shallow pullback above zero"
                    }
                    else -> {
                        macdBear = 13
                        macdDetail = "Bearish recovering"
                    }
                }
                bearReasons.add("MACD bearish histogram")
            } else {
                macdBull = 6
                macdBear = 6
                macdDetail = "Flat zero-line"
            }
        }
        breakdown.add(com.example.domain.model.ScoreComponent("MACD Momentum", 20, macdBull, macdBear, macdDetail))

        // 3. RSI Momentum (10 points max — strictly only when >= 15 candles)
        var rsiBull = 0
        var rsiBear = 0
        var rsiDetail = "Unavailable (<15c)"
        technical.rsi14?.let { rsi ->
            activeMaxWeight += 10
            when {
                rsi in 56.0..69.0 -> {
                    rsiBull = 9
                    rsiDetail = "RSI ${String.format("%.1f", rsi)} bullish"
                    bullReasons.add(rsiDetail)
                }
                rsi in 52.0..55.9 -> {
                    rsiBull = 6
                    rsiDetail = "RSI ${String.format("%.1f", rsi)} mild bull"
                    bullReasons.add(rsiDetail)
                }
                rsi in 48.1..51.9 -> {
                    rsiBull = 3
                    rsiBear = 3
                    rsiDetail = "RSI ${String.format("%.1f", rsi)} neutral"
                }
                rsi in 44.0..48.0 -> {
                    rsiBear = 6
                    rsiDetail = "RSI ${String.format("%.1f", rsi)} mild bear"
                    bearReasons.add(rsiDetail)
                }
                rsi in 31.0..43.9 -> {
                    rsiBear = 9
                    rsiDetail = "RSI ${String.format("%.1f", rsi)} bearish"
                    bearReasons.add(rsiDetail)
                }
                rsi in 69.1..82.0 -> {
                    rsiBull = 7
                    rsiDetail = "RSI ${String.format("%.1f", rsi)} strong/high"
                    bullReasons.add("RSI strong (${String.format("%.1f", rsi)})")
                }
                rsi > 82.0 -> {
                    rsiBull = 4
                    rsiBear = 3
                    rsiDetail = "RSI ${String.format("%.1f", rsi)} overbought"
                    cautionReasons.add("RSI overbought (${String.format("%.1f", rsi)})")
                }
                rsi in 18.0..30.9 -> {
                    rsiBear = 7
                    rsiDetail = "RSI ${String.format("%.1f", rsi)} strong/low"
                    bearReasons.add("RSI bearish (${String.format("%.1f", rsi)})")
                }
                else -> {
                    rsiBear = 4
                    rsiBull = 3
                    rsiDetail = "RSI ${String.format("%.1f", rsi)} oversold"
                    cautionReasons.add("RSI oversold (${String.format("%.1f", rsi)})")
                }
            }
        }
        breakdown.add(com.example.domain.model.ScoreComponent("RSI Momentum", 10, rsiBull, rsiBear, rsiDetail))

        // 4. Price Action (15 points max — breakout, false breakout, rejection, swing structure & closing position)
        activeMaxWeight += 15
        var paBull = 0
        var paBear = 0
        when (priceAction.event) {
            "Breakout" -> {
                if (latest.isBullish) {
                    paBull += 8
                    bullReasons.add("Bullish breakout")
                } else {
                    paBear += 8
                    bearReasons.add("Bearish breakdown")
                }
            }
            "False Breakout" -> {
                if (latest.lowerWickRatio > latest.upperWickRatio) {
                    paBull += 8
                    bullReasons.add("Bullish false-breakout reclaim")
                } else {
                    paBear += 8
                    bearReasons.add("Bearish bull-trap rejection")
                }
            }
            "Rejection" -> {
                if (latest.lowerWickRatio >= latest.upperWickRatio) {
                    paBull += 7
                    bullReasons.add("Support wick rejection")
                } else {
                    paBear += 7
                    bearReasons.add("Resistance wick rejection")
                }
            }
            "Momentum" -> {
                if (latest.isBullish) {
                    paBull += 7
                    bullReasons.add("Price action impulse UP")
                } else {
                    paBear += 7
                    bearReasons.add("Price action impulse DOWN")
                }
            }
            else -> {
                paBull += 2
                paBear += 2
            }
        }
        when {
            technical.structureSummary.contains("Bullish") -> {
                paBull += 4
                bullReasons.add("HH/HL structure")
            }
            technical.structureSummary.contains("Bearish") -> {
                paBear += 4
                bearReasons.add("LH/LL structure")
            }
        }
        if (latest.closePositionRatio >= 0.70 && latest.isBullish) {
            paBull += 3
        } else if (latest.closePositionRatio <= 0.30 && !latest.isBullish) {
            paBear += 3
        }
        paBull = paBull.coerceIn(0, 15)
        paBear = paBear.coerceIn(0, 15)
        breakdown.add(com.example.domain.model.ScoreComponent("Price Action", 15, paBull, paBear, priceAction.status))

        // 5. Candlestick Confirmation (15 points max — patterns & recent candle conviction)
        activeMaxWeight += 15
        var candleBull = 0
        var candleBear = 0
        val candleDetail: String
        when (detectedPattern) {
            CandlePattern.BULLISH_ENGULFING -> {
                candleBull = 15
                candleDetail = "Bullish Engulfing"
                bullReasons.add("Bullish Engulfing")
            }
            CandlePattern.MORNING_STAR -> {
                candleBull = 15
                candleDetail = "Morning Star reversal"
                bullReasons.add("Morning Star reversal")
            }
            CandlePattern.STRONG_BULLISH -> {
                candleBull = 14
                candleDetail = "Strong Bullish candle"
                bullReasons.add("Strong Bullish momentum bar")
            }
            CandlePattern.HAMMER -> {
                candleBull = 13
                candleDetail = "Hammer reversal"
                bullReasons.add("Hammer candle")
            }
            CandlePattern.BEARISH_ENGULFING -> {
                candleBear = 15
                candleDetail = "Bearish Engulfing"
                bearReasons.add("Bearish Engulfing")
            }
            CandlePattern.EVENING_STAR -> {
                candleBear = 15
                candleDetail = "Evening Star reversal"
                bearReasons.add("Evening Star reversal")
            }
            CandlePattern.STRONG_BEARISH -> {
                candleBear = 14
                candleDetail = "Strong Bearish candle"
                bearReasons.add("Strong Bearish momentum bar")
            }
            CandlePattern.SHOOTING_STAR -> {
                candleBear = 13
                candleDetail = "Shooting Star rejection"
                bearReasons.add("Shooting Star")
            }
            CandlePattern.PIN_BAR -> {
                if (latest.lowerWickRatio > latest.upperWickRatio) {
                    candleBull = 12
                    candleDetail = "Bullish Pin Bar"
                    bullReasons.add("Bullish Pin Bar")
                } else {
                    candleBear = 12
                    candleDetail = "Bearish Pin Bar"
                    bearReasons.add("Bearish Pin Bar")
                }
            }
            CandlePattern.DOJI -> {
                candleBull = 2
                candleBear = 2
                candleDetail = "Doji indecision"
                cautionReasons.add("Doji indecision candle")
            }
            CandlePattern.NONE -> {
                val twoBull = latest.isBullish && prev.isBullish && latest.bodyRatio >= 0.30
                val twoBear = !latest.isBullish && !prev.isBullish && latest.bodyRatio >= 0.30
                val recent5 = candles.takeLast(min(5, candles.size))
                val bullMajority = recent5.count { it.isBullish } >= 4 && latest.isBullish
                val bearMajority = recent5.count { !it.isBullish } >= 4 && !latest.isBullish
                when {
                    twoBull || bullMajority -> {
                        candleBull = 12
                        candleDetail = if (twoBull) "Consecutive bullish bodies" else "Bullish candle majority"
                        bullReasons.add("Bullish candle pressure")
                    }
                    twoBear || bearMajority -> {
                        candleBear = 12
                        candleDetail = if (twoBear) "Consecutive bearish bodies" else "Bearish candle majority"
                        bearReasons.add("Bearish candle pressure")
                    }
                    latest.isBullish && (latest.bodyRatio >= 0.40 || latest.closePositionRatio >= 0.62) -> {
                        candleBull = 9
                        candleDetail = "Strong bullish close"
                    }
                    !latest.isBullish && (latest.bodyRatio >= 0.40 || latest.closePositionRatio <= 0.38) -> {
                        candleBear = 9
                        candleDetail = "Strong bearish close"
                    }
                    else -> {
                        candleBull = 4
                        candleBear = 4
                        candleDetail = "Mixed recent bodies"
                    }
                }
            }
        }
        breakdown.add(com.example.domain.model.ScoreComponent("Candlestick", 15, candleBull, candleBear, candleDetail))

        // 6. Support & Resistance (10 points max — ATR-normalized distance, rejection, breakout & retest)
        activeMaxWeight += 10
        val srAnalysis = analyzeSupportResistance(candles, priceAction, technical.atr14)
        var srBull = 0
        var srBear = 0
        val srDetail = srAnalysis.summary
        when {
            srAnalysis.breakoutStatus.startsWith("Bullish") -> {
                srBull = if (srAnalysis.retestConfirmed) 10 else 9
                bullReasons.add(srAnalysis.breakoutStatus)
            }
            srAnalysis.breakoutStatus.startsWith("Bearish") -> {
                srBear = if (srAnalysis.retestConfirmed) 10 else 9
                bearReasons.add(srAnalysis.breakoutStatus)
            }
            srAnalysis.recentRejection == "Bullish Rejection at Support" -> {
                srBull = 9
                bullReasons.add("Bounce / rejection at support")
            }
            srAnalysis.recentRejection == "Bearish Rejection at Resistance" -> {
                srBear = 9
                bearReasons.add("Rejection at resistance")
            }
            srAnalysis.isBlockingUpside -> {
                srBull = 2
                srBear = 4
                cautionReasons.add("Blocked near resistance (${String.format("%.2fx", srAnalysis.distanceToResistanceAtr ?: 0.0)} ATR)")
            }
            srAnalysis.isBlockingDownside -> {
                srBear = 2
                srBull = 4
                cautionReasons.add("Blocked near support (${String.format("%.2fx", srAnalysis.distanceToSupportAtr ?: 0.0)} ATR)")
            }
            else -> {
                val resRoom = srAnalysis.distanceToResistanceAtr ?: 2.0
                val supRoom = srAnalysis.distanceToSupportAtr ?: 2.0
                if (latest.isBullish && resRoom >= 0.50) {
                    srBull = 8
                    srBear = 1
                } else if (!latest.isBullish && supRoom >= 0.50) {
                    srBear = 8
                    srBull = 1
                } else {
                    srBull = 4
                    srBear = 4
                }
            }
        }
        breakdown.add(
            ScoreComponent(
                category = "Support & Resistance",
                maxPoints = 10,
                bullishPoints = srBull,
                bearishPoints = srBear,
                detail = srDetail,
                neutralPoints = (10 - srBull - srBear).coerceAtLeast(0)
            )
        )

        // 7. Volatility & Market Structure (10 points max — Relative ATR, consolidation, movement strength)
        val volAnalysis = analyzeVolatility(candles, technical.atr14)
        var volBull = 0
        var volBear = 0
        val extremeVolatility = technical.volatilitySummary.startsWith("Sudden")
        val lowVolatility = technical.volatilitySummary.startsWith("Low Volatility") || volAnalysis.isTooWeakToTrade
        var volDetail = volAnalysis.label
        if (candles.size >= 15) {
            activeMaxWeight += 10
            val bbMid = technical.bollingerMid
            val bbUp = technical.bollingerUpper
            val bbLow = technical.bollingerLower
            when {
                extremeVolatility -> {
                    volBull = 3
                    volBear = 3
                    volDetail = "Volatility spike caution"
                    cautionReasons.add("Sudden volatility spike")
                }
                volAnalysis.isTooWeakToTrade -> {
                    volBull = 2
                    volBear = 2
                    volDetail = "Weak compression (${String.format("%.1fx", volAnalysis.latestRangeAtrRatio ?: 0.0)} ATR)"
                    cautionReasons.add("Movement too weak / tight consolidation")
                }
                bbMid != null && bbUp != null && bbLow != null -> {
                    if (latest.close > bbUp + avgRange * 0.45) {
                        if (latest.isBullish && latest.upperWickRatio < 0.35) {
                            volBull = 7
                            volBear = 1
                            volDetail = "Upper-BB expansion"
                        } else {
                            volBull = 4
                            volBear = 3
                            volDetail = "Extended above upper BB"
                        }
                    } else if (latest.close < bbLow - avgRange * 0.45) {
                        if (!latest.isBullish && latest.lowerWickRatio < 0.35) {
                            volBear = 7
                            volBull = 1
                            volDetail = "Lower-BB expansion"
                        } else {
                            volBear = 4
                            volBull = 3
                            volDetail = "Extended below lower BB"
                        }
                    } else if (latest.close >= bbMid) {
                        volBull = if (lowVolatility) 7 else 9
                        volDetail = if (lowVolatility) "Low-vol steady upper-BB drift" else "Healthy upper-BB trend"
                    } else {
                        volBear = if (lowVolatility) 7 else 9
                        volDetail = if (lowVolatility) "Low-vol steady lower-BB drift" else "Healthy lower-BB trend"
                    }
                }
                else -> {
                    val mom = technical.momentumSummary
                    if (mom.startsWith("Bullish")) {
                        volBull = 8
                    } else if (mom.startsWith("Bearish")) {
                        volBear = 8
                    } else {
                        volBull = 4
                        volBear = 4
                    }
                }
            }
        }
        breakdown.add(
            ScoreComponent(
                category = "Volatility & Structure",
                maxPoints = if (candles.size >= 15) 10 else 0,
                bullishPoints = volBull,
                bearishPoints = volBear,
                detail = volDetail,
                neutralPoints = if (candles.size >= 15) (10 - volBull - volBear).coerceAtLeast(0) else 0
            )
        )

        // Populate neutralPoints on earlier components cleanly
        val finalizedBreakdown = breakdown.map { comp ->
            val availableMax = when (comp.category) {
                "MACD Momentum" -> if (hist != null) comp.maxPoints else 0
                "RSI Momentum" -> if (technical.rsi14 != null) comp.maxPoints else 0
                "EMA Trend" -> if (e9 != null && e20 != null) 20 else if (e9 != null) 12 else 0
                else -> comp.maxPoints
            }
            val neutral = if (availableMax > 0) (availableMax - comp.bullishPoints - comp.bearishPoints).coerceAtLeast(0) else 0
            comp.copy(neutralPoints = neutral)
        }

        // Higher-timeframe informational summary
        val higherAvailable = multiTimeframes.filter { it.available }
        val higherTfText = if (higherAvailable.isEmpty()) {
            "Unavailable"
        } else {
            higherAvailable.joinToString(" • ") { "${it.timeframe.code}: ${it.bias}" }
        }

        // Transparent Score Accounting & Missing-Indicator Penalty (unavailable MACD is NEVER counted as bearish!)
        val rawBull = finalizedBreakdown.sumOf { it.bullishPoints }
        val rawBear = finalizedBreakdown.sumOf { it.bearishPoints }
        val rawNeutral = finalizedBreakdown.sumOf { it.neutralPoints }
        val denom = activeMaxWeight.coerceAtLeast(1)

        val normBull = ((rawBull * 100.0) / denom).toInt().coerceIn(0, 100)
        val normBear = ((rawBear * 100.0) / denom).toInt().coerceIn(0, 100)
        val normNeutral = (100 - normBull - normBear).coerceIn(0, 100)

        var missingPenalty = 0
        val missingItems = mutableListOf<String>()
        if (hist == null) {
            missingPenalty += 7
            missingItems.add("MACD unavailable (${candles.size}/35c: -7pt)")
        }
        if (technical.rsi14 == null) {
            missingPenalty += 4
            missingItems.add("RSI unavailable (${candles.size}/15c: -4pt)")
        }
        if (e20 == null) {
            missingPenalty += 3
            missingItems.add("EMA 20 unavailable (${candles.size}/20c: -3pt)")
        }
        val missingIndicatorNote = if (missingItems.isEmpty()) "None (All primary indicators active)" else missingItems.joinToString(" • ")

        val effectiveBull = (normBull - missingPenalty).coerceIn(0, 100)
        val effectiveBear = (normBear - missingPenalty).coerceIn(0, 100)
        val dominantScore = max(effectiveBull, effectiveBear)
        val scoreMargin = abs(normBull - normBear)

        val trendBullConfirmed = emaBull >= 11
        val trendBearConfirmed = emaBear >= 11
        val paBullConfirmed = paBull >= 7 || candleBull >= 11 || srAnalysis.breakoutStatus.startsWith("Bullish")
        val paBearConfirmed = paBear >= 7 || candleBear >= 11 || srAnalysis.breakoutStatus.startsWith("Bearish")
        val independentBullConfirmations = listOf(
            trendBullConfirmed,
            paBullConfirmed,
            rsiBull >= 6,
            macdBull >= 12,
            srBull >= 8
        ).count { it }
        val independentBearConfirmations = listOf(
            trendBearConfirmed,
            paBearConfirmed,
            rsiBear >= 6,
            macdBear >= 12,
            srBear >= 8
        ).count { it }

        // Section 5 Calibrated Signal Threshold System (Heuristic strength bands; NOT probability):
        // 0-29: No signal | 30-39: Weak (monitor) | 40-49: Valid developing (display only, never auto-trade)
        // 50-59: Confirmed directional | 60-69: Strong directional | 70-100: High-confluence Strong UP/DOWN
        val strongBullOk = effectiveBull >= 70 && scoreMargin >= 22 && trendBullConfirmed && paBullConfirmed && candles.size >= 18 && !srAnalysis.isBlockingUpside
        val strongerBullOk = effectiveBull in 60..69 && scoreMargin >= 18 && (trendBullConfirmed || paBullConfirmed) && independentBullConfirmations >= 2 && !srAnalysis.isBlockingUpside
        val confirmedBullOk = effectiveBull in 50..59 && scoreMargin >= 18 && (trendBullConfirmed || paBullConfirmed) && independentBullConfirmations >= 2 && !srAnalysis.isBlockingUpside
        val moderateBullOk = effectiveBull in 40..49 && scoreMargin >= 18 && trendBullConfirmed && paBullConfirmed && independentBullConfirmations >= 3 && !srAnalysis.isBlockingUpside

        val strongBearOk = effectiveBear >= 70 && scoreMargin >= 22 && trendBearConfirmed && paBearConfirmed && candles.size >= 18 && !srAnalysis.isBlockingDownside
        val strongerBearOk = effectiveBear in 60..69 && scoreMargin >= 18 && (trendBearConfirmed || paBearConfirmed) && independentBearConfirmations >= 2 && !srAnalysis.isBlockingDownside
        val confirmedBearOk = effectiveBear in 50..59 && scoreMargin >= 18 && (trendBearConfirmed || paBearConfirmed) && independentBearConfirmations >= 2 && !srAnalysis.isBlockingDownside
        val moderateBearOk = effectiveBear in 40..49 && scoreMargin >= 18 && trendBearConfirmed && paBearConfirmed && independentBearConfirmations >= 3 && !srAnalysis.isBlockingDownside

        val bullOk = strongBullOk || strongerBullOk || confirmedBullOk || moderateBullOk
        val bearOk = strongBearOk || strongerBearOk || confirmedBearOk || moderateBearOk

        // Check whether latest candle or reversal pattern contradicts the directional trend
        val latestContradictsBull = detectedPattern in setOf(
            CandlePattern.BEARISH_ENGULFING,
            CandlePattern.EVENING_STAR,
            CandlePattern.SHOOTING_STAR,
            CandlePattern.STRONG_BEARISH
        ) || (!latest.isBullish && latest.bodyRatio >= 0.55 && e9 != null && latest.close < e9)

        val latestContradictsBear = detectedPattern in setOf(
            CandlePattern.BULLISH_ENGULFING,
            CandlePattern.MORNING_STAR,
            CandlePattern.HAMMER,
            CandlePattern.STRONG_BULLISH
        ) || (latest.isBullish && latest.bodyRatio >= 0.55 && e9 != null && latest.close > e9)

        val consolidatingWithoutBreakout = volAnalysis.isConsolidating &&
            !srAnalysis.breakoutStatus.startsWith("Bullish") &&
            !srAnalysis.breakoutStatus.startsWith("Bearish")

        val strengthBand = when {
            dominantScore >= 70 -> "70–100 (High Confluence)"
            dominantScore in 60..69 -> "60–69 (Strong Setup)"
            dominantScore in 50..59 -> "50–59 (Confirmed Setup)"
            dominantScore in 40..49 -> "40–49 (Moderate Setup)"
            dominantScore in 30..39 -> "30–39 (Weak — Inconclusive)"
            else -> "0–29 (No Signal — Inconclusive)"
        }

        val missingCriticalMetadata = !assetVerified && !timeframeVerified
        val bullFavoringMove = effectiveBull >= effectiveBear

        // 9-Point Signal Quality Gate
        val qualityChecks = listOf(
            SignalQualityCheckItem(
                name = "Asset ID",
                passed = assetVerified,
                status = if (assetVerified) "Verified" else "Unreadable — verify header",
                critical = true
            ),
            SignalQualityCheckItem(
                name = "Candle Integrity",
                passed = candles.size >= 15,
                status = if (candles.size >= 15) "${candles.size} unique candles" else "${candles.size}/15 minimum",
                critical = true
            ),
            SignalQualityCheckItem(
                name = "Timeframe",
                passed = timeframeVerified,
                status = if (timeframeVerified) "Verified" else "UNKNOWN TIMEFRAME — verify selector",
                critical = true
            ),
            SignalQualityCheckItem(
                name = "Data Freshness",
                passed = !isDataStale,
                status = if (!isDataStale) "Live frame" else "Stale frame (>35s)",
                critical = true
            ),
            SignalQualityCheckItem(
                name = "Price Action",
                passed = detectedPattern != CandlePattern.DOJI || scoreMargin >= 30,
                status = priceAction.status,
                critical = false
            ),
            SignalQualityCheckItem(
                name = "Trend Direction",
                passed = trendBullConfirmed || trendBearConfirmed,
                status = emaDetail,
                critical = false
            ),
            SignalQualityCheckItem(
                name = "S/R Clearance",
                passed = if (bullFavoringMove) !srAnalysis.isBlockingUpside else !srAnalysis.isBlockingDownside,
                status = srAnalysis.riskLevel,
                critical = false
            ),
            SignalQualityCheckItem(
                name = "Indicator Agreement",
                passed = scoreMargin >= 18 && dominantScore >= 65,
                status = "Bull $normBull / Bear $normBear / Neutral $normNeutral (Penalty -$missingPenalty)",
                critical = false
            ),
            SignalQualityCheckItem(
                name = "Market Volatility",
                passed = !volAnalysis.isTooWeakToTrade && !consolidatingWithoutBreakout && !(extremeVolatility && scoreMargin < 35),
                status = volAnalysis.label,
                critical = false
            )
        )

        val direction: SignalDirection
        val strengthLabel: String
        val holdReason: String
        when {
            isDataStale -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: Captured chart frame is older than 35 seconds."
            }
            missingCriticalMetadata -> {
                direction = SignalDirection.NO_TRADE
                strengthLabel = "NO TRADE"
                holdReason = "NO TRADE: Both asset pair and chart timeframe are unreadable."
            }
            candles.size < 15 -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: Only ${candles.size}/15 candles recognized (RSI & ATR unavailable)."
            }
            !assetVerified || !timeframeVerified -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                val missingFields = listOfNotNull(
                    if (!assetVerified) "Asset" else null,
                    if (!timeframeVerified) "Chart Timeframe" else null
                ).joinToString(" & ")
                holdReason = "Held at WAIT: $missingFields could not be read—verify chart selector."
            }
            volAnalysis.isTooWeakToTrade -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: Movement is too weak / tight consolidation (${volAnalysis.label})."
            }
            consolidatingWithoutBreakout -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: Sideways consolidation range without confirmed breakout."
            }
            extremeVolatility && scoreMargin < 35 -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: Sudden volatility spike detected without overwhelming indicator agreement."
            }
            detectedPattern == CandlePattern.DOJI && scoreMargin < 30 -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: Doji indecision candle printed with narrow score margin ($scoreMargin)."
            }
            bullFavoringMove && latestContradictsBull -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: Latest candle (${detectedPattern.displayName}) contradicts prior bullish trend."
            }
            !bullFavoringMove && latestContradictsBear -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: Latest candle (${detectedPattern.displayName}) contradicts prior bearish trend."
            }
            bullFavoringMove && srAnalysis.isBlockingUpside -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: ${srAnalysis.riskLevel} without confirmed breakout."
            }
            !bullFavoringMove && srAnalysis.isBlockingDownside -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: ${srAnalysis.riskLevel} without confirmed breakdown."
            }
            countdownIsFinalTwoSeconds && dominantScore < 72 -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Held at WAIT: Candle closing in <=2s with score $dominantScore/100 (<72)."
            }
            strongBullOk -> {
                direction = SignalDirection.BUY_UP
                strengthLabel = "Strong UP"
                holdReason = "Strong UP ($effectiveBull/100): Trend, price action & S/R headroom align."
            }
            strongBearOk -> {
                direction = SignalDirection.SELL_DOWN
                strengthLabel = "Strong DOWN"
                holdReason = "Strong DOWN ($effectiveBear/100): Trend, price action & S/R headroom align."
            }
            bullOk -> {
                direction = SignalDirection.BUY_UP
                strengthLabel = "UP"
                holdReason = "UP ($effectiveBull/100 • $strengthBand): ${bullReasons.take(2).joinToString(" + ")}."
            }
            bearOk -> {
                direction = SignalDirection.SELL_DOWN
                strengthLabel = "DOWN"
                holdReason = "DOWN ($effectiveBear/100 • $strengthBand): ${bearReasons.take(2).joinToString(" + ")}."
            }
            else -> {
                direction = SignalDirection.WAIT
                strengthLabel = "WAIT"
                holdReason = "Inconclusive setup ($strengthBand): Net score $dominantScore/100 (Bull $normBull vs Bear $normBear, -$missingPenalty penalty)."
            }
        }

        val marketDirection = when {
            normBull >= normBear + 12 -> "Bullish"
            normBear >= normBull + 12 -> "Bearish"
            else -> "Sideways"
        }

        val marketCondition = when {
            candles.size < 15 -> "Insufficient History (${candles.size} candles)"
            extremeVolatility -> "High Volatility Spike"
            volAnalysis.isTooWeakToTrade -> "Weak Compression / Consolidation"
            lowVolatility -> "Low Volatility (Controlled Drift)"
            scoreMargin >= 35 -> "Strong Trend"
            scoreMargin >= 18 -> "Moderate Trend"
            else -> "Sideways / Conflicting"
        }

        val mainReasons = when (direction) {
            SignalDirection.BUY_UP -> (bullReasons + cautionReasons).distinct().take(4)
            SignalDirection.SELL_DOWN -> (bearReasons + cautionReasons).distinct().take(4)
            SignalDirection.WAIT -> (cautionReasons + bullReasons.take(2) + bearReasons.take(2)).distinct().take(4)
                .ifEmpty { listOf("Conflicting or low-margin indicator score ($normBull vs $normBear)") }
            SignalDirection.NO_TRADE -> listOf("Missing critical chart metadata or <6 candles")
        }

        val indicatorAgreementSummary = buildList {
            add("EMA: $emaDetail")
            technical.rsi14?.let { add("RSI: ${String.format("%.1f", it)}") }
            technical.macdHistogram?.let { add("MACD: ${if (it >= 0) "+" else "-"}") }
            add("S/R: ${srAnalysis.riskLevel.substringBefore(" (")}")
        }.joinToString(" • ")

        val whyTitle = when (direction) {
            SignalDirection.BUY_UP -> "WHY UP?"
            SignalDirection.SELL_DOWN -> "WHY DOWN?"
            SignalDirection.WAIT -> "WHY WAIT?"
            SignalDirection.NO_TRADE -> "WHY NO TRADE?"
        }

        val supportingEvidence = when (direction) {
            SignalDirection.BUY_UP -> bullReasons.ifEmpty { listOf(emaDetail, srAnalysis.summary) }.take(3).joinToString(" + ")
            SignalDirection.SELL_DOWN -> bearReasons.ifEmpty { listOf(emaDetail, srAnalysis.summary) }.take(3).joinToString(" + ")
            SignalDirection.WAIT -> {
                val activeBias = if (bullFavoringMove) bullReasons else bearReasons
                if (activeBias.isNotEmpty()) {
                    "Partial ${if (bullFavoringMove) "Bullish" else "Bearish"} bias: ${activeBias.take(2).joinToString(" + ")}"
                } else {
                    "Mixed/balanced signals ($normBull bull vs $normBear bear)"
                }
            }
            SignalDirection.NO_TRADE -> "Insufficient verified chart metadata or candle data"
        }

        val biggestRiskText = when {
            !assetVerified || !timeframeVerified ->
                "Missing ${listOfNotNull(if (!assetVerified) "Asset Pair" else null, if (!timeframeVerified) "Chart Timeframe" else null).joinToString(" & ")} — verify manually before acting"
            direction == SignalDirection.BUY_UP && srAnalysis.distanceToResistanceAtr != null ->
                "Next resistance ${formatAtrDistance(srAnalysis.distanceToResistanceAtr)} ATR overhead${if (missingPenalty > 0) " • $missingIndicatorNote" else ""}"
            direction == SignalDirection.SELL_DOWN && srAnalysis.distanceToSupportAtr != null ->
                "Next support ${formatAtrDistance(srAnalysis.distanceToSupportAtr)} ATR below${if (missingPenalty > 0) " • $missingIndicatorNote" else ""}"
            cautionReasons.isNotEmpty() ->
                (cautionReasons + listOfNotNull(if (missingPenalty > 0) missingIndicatorNote else null)).distinct().take(2).joinToString(" • ")
            missingPenalty > 0 -> missingIndicatorNote
            else -> "Low structural risk; monitor candle close stability"
        }

        val indicatorTelemetryLine = buildList {
            technical.rsi14?.let { add("RSI=${String.format("%.1f", it)}") } ?: add("RSI=N/A")
            e9?.let { e9Val ->
                if (e20 != null) {
                    add("EMA9/20=${if (e9Val > e20) "Bull" else if (e9Val < e20) "Bear" else "Flat"}")
                } else {
                    add("EMA9=${String.format("%.4f", e9Val)}")
                }
            }
            technical.macdHistogram?.let { add("MACD=${String.format("%+.5f", it)}") } ?: add("MACD=N/A(${candles.size}/35c)")
            technical.atr14?.let { add("ATR=${String.format("%.4f", it)}") }
            add(srAnalysis.summary)
            add("Score B$normBull/S$normBear/N$normNeutral${if (missingPenalty > 0) "/-${missingPenalty}pen" else ""}")
        }.joinToString(" • ")

        val rationale = buildString {
            append(holdReason)
            append(" [Bull=$normBull, Bear=$normBear, Neutral=$normNeutral, MissingPenalty=-$missingPenalty (verified $activeMaxWeight/100)]")
        }

        val isConfirmedEntrySetup = (direction == SignalDirection.BUY_UP || direction == SignalDirection.SELL_DOWN)
        // NEVER fabricate UP or DOWN when chart analysis is inconclusive or data is insufficient
        val dominantBiasDirection = direction
        val directionalBiasNote = when {
            direction == SignalDirection.NO_TRADE -> "Chart data unreadable"
            isConfirmedEntrySetup -> "VALIDATED SIGNAL"
            else -> "Inconclusive setup"
        }

        val activeConfirmCount = if (direction == SignalDirection.BUY_UP) independentBullConfirmations else independentBearConfirmations
        val confidencePct = if (isConfirmedEntrySetup) {
            ((dominantScore * 0.62) + (scoreMargin.coerceAtMost(45) * 0.55) + (activeConfirmCount * 3.0))
                .toInt()
                .coerceIn(50, 96)
        } else {
            0
        }

        return LocalSignalSynthesis(
            direction = direction,
            dominantBiasDirection = dominantBiasDirection,
            isConfirmedEntrySetup = isConfirmedEntrySetup,
            directionalBiasNote = directionalBiasNote,
            signalStrengthLabel = strengthLabel,
            signalScore = dominantScore,
            bullishScore = normBull,
            bearishScore = normBear,
            neutralConflictScore = normNeutral,
            missingIndicatorPenalty = missingPenalty,
            missingIndicatorNote = missingIndicatorNote,
            supportResistanceRisk = srAnalysis.riskLevel,
            supportResistanceAnalysis = srAnalysis,
            volatilityAnalysis = volAnalysis,
            qualityChecks = qualityChecks,
            shortDecisionReason = holdReason,
            whyDecisionTitle = whyTitle,
            strongestSupportingEvidence = supportingEvidence,
            biggestRisk = biggestRiskText,
            indicatorTelemetryLine = indicatorTelemetryLine,
            scoreBreakdown = finalizedBreakdown,
            mainReasons = mainReasons,
            indicatorAgreementSummary = indicatorAgreementSummary,
            marketDirection = marketDirection,
            marketCondition = marketCondition,
            candlestickPattern = detectedPattern.displayName,
            priceActionNote = priceAction.status,
            higherTimeframeConfirmation = higherTfText,
            rationale = rationale,
            strengthCategory = strengthBand,
            confidencePercent = confidencePct
        )
    }
}
