package com.example.domain.analysis

import com.example.domain.model.CandlePattern
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DetectedCandle
import com.example.domain.model.PriceActionSnapshot
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TimeframeReading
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
        val swingHighs = mutableListOf<Double>()
        val swingLows = mutableListOf<Double>()
        for (i in 1 until candles.lastIndex) {
            val prev = candles[i - 1]
            val cur = candles[i]
            val next = candles[i + 1]
            if (cur.high >= prev.high && cur.high >= next.high) swingHighs.add(cur.high)
            if (cur.low <= prev.low && cur.low <= next.low) swingLows.add(cur.low)
        }
        val resistance = clusterLevels(swingHighs).takeLast(2)
        val support = clusterLevels(swingLows).take(2)
        val latest = candles.last()
        val prev = candles[candles.lastIndex - 1]
        val nearestRes = resistance.minByOrNull { abs(it - latest.close) }
        val nearestSup = support.minByOrNull { abs(it - latest.close) }
        val avgRange = candles.takeLast(min(10, candles.size)).map { it.high - it.low }.average().coerceAtLeast(1e-6)

        val event = when {
            nearestRes != null && prev.close <= nearestRes && latest.close > nearestRes + avgRange * 0.15 -> "Breakout"
            nearestSup != null && prev.close >= nearestSup && latest.close < nearestSup - avgRange * 0.15 -> "Breakout"
            nearestRes != null && latest.high > nearestRes && latest.close < nearestRes && latest.upperWickRatio > 0.35 -> "False Breakout"
            nearestSup != null && latest.low < nearestSup && latest.close > nearestSup && latest.lowerWickRatio > 0.35 -> "False Breakout"
            nearestRes != null && abs(latest.high - nearestRes) < avgRange * 0.35 && latest.upperWickRatio > 0.4 -> "Rejection"
            nearestSup != null && abs(latest.low - nearestSup) < avgRange * 0.35 && latest.lowerWickRatio > 0.4 -> "Rejection"
            latest.bodyRatio > 0.65 && (latest.high - latest.low) > avgRange * 1.25 -> "Momentum"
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

    private fun clusterLevels(levels: List<Double>): List<Double> {
        if (levels.isEmpty()) return emptyList()
        val sorted = levels.sorted()
        val spread = (sorted.last() - sorted.first()).coerceAtLeast(1e-6)
        val tolerance = spread * 0.08
        val clusters = mutableListOf<MutableList<Double>>()
        for (value in sorted) {
            val match = clusters.lastOrNull { abs(it.average() - value) <= tolerance }
            if (match != null) match.add(value) else clusters.add(mutableListOf(value))
        }
        return clusters.map { it.average() }
    }

    data class LocalSignalSynthesis(
        val direction: SignalDirection,
        val marketDirection: String,
        val marketCondition: String,
        val candlestickPattern: String,
        val priceActionNote: String,
        val higherTimeframeConfirmation: String,
        val rationale: String
    )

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
                marketDirection = "Unavailable",
                marketCondition = "Insufficient Data (${candles.size}/6 minimum candles)",
                candlestickPattern = detectedPattern.displayName,
                priceActionNote = "Insufficient candle history (${candles.size} recognized candles)",
                higherTimeframeConfirmation = "Unavailable",
                rationale = "NO TRADE: Only ${candles.size} candlestick(s) were recognized inside the chart plot. At least 6 candles are required for structure and 15+ for RSI/ATR."
            )
        }

        var bullScore = 0
        var bearScore = 0
        val reasons = mutableListOf<String>()

        // 1. EMA alignment (9/20/50/200 only when computed from real candles)
        val e9 = technical.ema9
        val e20 = technical.ema20
        val e50 = technical.ema50
        val e200 = technical.ema200
        if (e9 != null && e20 != null) {
            if (e9 > e20) {
                bullScore += 2
                reasons.add("EMA 9 > EMA 20")
            } else if (e9 < e20) {
                bearScore += 2
                reasons.add("EMA 9 < EMA 20")
            }
        }
        if (e20 != null && e50 != null) {
            if (e20 > e50) bullScore += 1 else if (e20 < e50) bearScore += 1
        }
        if (e50 != null && e200 != null) {
            if (e50 > e200) bullScore += 1 else if (e50 < e200) bearScore += 1
        }

        // 2. RSI 14 filter
        technical.rsi14?.let { rsi ->
            when {
                rsi in 52.0..69.0 -> {
                    bullScore += 1
                    reasons.add("RSI ${String.format("%.1f", rsi)} bullish")
                }
                rsi in 31.0..48.0 -> {
                    bearScore += 1
                    reasons.add("RSI ${String.format("%.1f", rsi)} bearish")
                }
                rsi >= 75.0 -> {
                    bullScore -= 1
                    reasons.add("RSI ${String.format("%.1f", rsi)} overbought")
                }
                rsi <= 25.0 -> {
                    bearScore -= 1
                    reasons.add("RSI ${String.format("%.1f", rsi)} oversold")
                }
            }
        }

        // 3. MACD histogram
        technical.macdHistogram?.let { hist ->
            if (hist > 0) {
                bullScore += 1
                reasons.add("MACD bullish")
            } else if (hist < 0) {
                bearScore += 1
                reasons.add("MACD bearish")
            }
        }

        // 4. Candlestick pattern
        when (detectedPattern) {
            CandlePattern.BULLISH_ENGULFING, CandlePattern.HAMMER -> {
                bullScore += 2
                reasons.add(detectedPattern.displayName)
            }
            CandlePattern.BEARISH_ENGULFING, CandlePattern.SHOOTING_STAR -> {
                bearScore += 2
                reasons.add(detectedPattern.displayName)
            }
            CandlePattern.DOJI -> reasons.add("Doji indecision")
            else -> Unit
        }

        // 5. Momentum, Swing Structure & Support/Resistance proximity
        when {
            technical.momentumSummary.startsWith("Bullish") -> {
                bullScore += 1
                reasons.add("Bullish momentum")
            }
            technical.momentumSummary.startsWith("Bearish") -> {
                bearScore += 1
                reasons.add("Bearish momentum")
            }
        }
        when {
            technical.structureSummary.contains("Bullish") -> bullScore += 1
            technical.structureSummary.contains("Bearish") -> bearScore += 1
        }

        // 6. Bollinger extreme reversion check
        val latestClose = candles.last().close
        if (technical.bollingerUpper != null && technical.bollingerLower != null) {
            if (latestClose > technical.bollingerUpper) {
                reasons.add("Above upper Bollinger band")
            } else if (latestClose < technical.bollingerLower) {
                reasons.add("Below lower Bollinger band")
            }
        }

        // 7. Multi-timeframe confirmation (strictly from real reconstructed higher TF bars)
        val higherAvailable = multiTimeframes.filter { it.available }
        val bullHigher = higherAvailable.count { it.bias == "Bullish" }
        val bearHigher = higherAvailable.count { it.bias == "Bearish" }
        val higherTfText = if (higherAvailable.isEmpty()) {
            "Unavailable"
        } else {
            higherAvailable.joinToString(" • ") { "${it.timeframe.code}: ${it.bias}" }
        }
        if (bullHigher > bearHigher) bullScore += 1
        if (bearHigher > bullHigher) bearScore += 1

        val marketDirection = when {
            bullScore >= bearScore + 2 -> "Bullish"
            bearScore >= bullScore + 2 -> "Bearish"
            else -> "Sideways"
        }

        val extremeVolatility = technical.volatilitySummary.startsWith("Sudden")
        val marketCondition = when {
            candles.size < 15 -> "Insufficient History (${candles.size} candles)"
            extremeVolatility -> "High Volatility Spike"
            abs(bullScore - bearScore) >= 4 -> "Strong Trend"
            abs(bullScore - bearScore) >= 2 -> "Weak Trend"
            else -> "Sideways / Consolidating"
        }

        val netDiff = bullScore - bearScore
        val missingCriticalMetadata = !assetVerified && !timeframeVerified
        val direction = when {
            isDataStale -> SignalDirection.WAIT
            missingCriticalMetadata -> SignalDirection.NO_TRADE
            candles.size < 15 -> SignalDirection.WAIT
            !assetVerified || !timeframeVerified -> SignalDirection.WAIT
            extremeVolatility && abs(netDiff) < 4 -> SignalDirection.WAIT
            detectedPattern == CandlePattern.DOJI && abs(netDiff) < 4 -> SignalDirection.WAIT
            countdownIsFinalTwoSeconds && abs(netDiff) < 4 -> SignalDirection.WAIT
            netDiff >= 3 -> SignalDirection.BUY_UP
            netDiff <= -3 -> SignalDirection.SELL_DOWN
            else -> SignalDirection.WAIT
        }

        val rationale = buildString {
            append("On-device OHLC engine analyzed ${candles.size} recognized candles. ")
            if (reasons.isNotEmpty()) {
                append("Evidence: ${reasons.joinToString(", ")}. ")
            }
            when {
                isDataStale ->
                    append("Captured frame is stale; held at WAIT for a fresh scan.")
                missingCriticalMetadata ->
                    append("NO TRADE: Asset pair and chart timeframe could not be verified from screen.")
                candles.size < 15 ->
                    append("Fewer than 15 candles recognized (RSI 14 & ATR 14 unavailable); held at WAIT.")
                !assetVerified || !timeframeVerified ->
                    append("Directional bias looks $marketDirection, held at WAIT until asset/timeframe header is verified.")
                direction == SignalDirection.WAIT ->
                    append("Conflicting or weak evidence (net score $netDiff); waiting for stronger confirmation.")
                else ->
                    append("Confluence score ${if (netDiff > 0) "+$netDiff" else netDiff} favors ${direction.label}.")
            }
        }

        return LocalSignalSynthesis(
            direction = direction,
            marketDirection = marketDirection,
            marketCondition = marketCondition,
            candlestickPattern = detectedPattern.displayName,
            priceActionNote = priceAction.status,
            higherTimeframeConfirmation = higherTfText,
            rationale = rationale
        )
    }
}
