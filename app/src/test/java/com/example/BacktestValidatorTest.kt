package com.example

import com.example.domain.analysis.BacktestSeriesSpec
import com.example.domain.analysis.BacktestValidator
import com.example.domain.analysis.ChartOcrAnalyzer
import com.example.domain.analysis.TechnicalAnalysisEngine
import com.example.domain.model.CandlePattern
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DetectedCandle
import com.example.domain.model.SignalDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TradingVisionApplication::class)
class BacktestValidatorTest {

    private fun makeCandle(i: Int, open: Double, close: Double, upperExtra: Double = 0.2, lowerExtra: Double = 0.2): DetectedCandle {
        val body = kotlin.math.abs(close - open).coerceAtLeast(0.00008)
        val high = maxOf(open, close) + body * upperExtra
        val low = minOf(open, close) - body * lowerExtra
        val range = (high - low).coerceAtLeast(1e-6)
        val bodyTop = maxOf(open, close)
        val bodyBot = minOf(open, close)
        return DetectedCandle(
            index = i,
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

    private fun buildBullishSeries(count: Int, base: Double = 2.0500, step: Double = 0.0005): List<DetectedCandle> {
        var price = base
        return (0 until count).map { i ->
            val delta = if (i > 4 && i % 7 == 0) -step * 0.4 else step
            val open = price
            val close = price + delta
            price = close
            makeCandle(i, open, close)
        }
    }

    private fun buildBearishSeries(count: Int, base: Double = 1.3000, step: Double = 0.0005): List<DetectedCandle> {
        var price = base
        return (0 until count).map { i ->
            val delta = if (i > 4 && i % 7 == 0) step * 0.4 else -step
            val open = price
            val close = price + delta
            price = close
            makeCandle(i, open, close)
        }
    }

    private fun buildSidewaysSeries(count: Int, base: Double = 152.40, amp: Double = 0.05): List<DetectedCandle> {
        return (0 until count).map { i ->
            val sign = if (i % 2 == 0) 1.0 else -1.0
            val open = base - sign * amp * 0.45
            val close = base + sign * amp * 0.45
            makeCandle(i, open, close, upperExtra = 0.45, lowerExtra = 0.45)
        }
    }

    @Test
    fun `walk-forward out-of-sample backtest runs across pairs timeframes expiries and payout ratios`() {
        val suite = listOf(
            BacktestSeriesSpec(
                assetPair = "GBP/NZD",
                timeframe = ChartTimeframe.M1,
                expiryLabel = "1m",
                expiryCandlesAhead = 1,
                marketCondition = "Trending Bullish",
                candles = buildBullishSeries(90, base = 2.0800, step = 0.0006)
            ),
            BacktestSeriesSpec(
                assetPair = "EUR/USD",
                timeframe = ChartTimeframe.M5,
                expiryLabel = "3m",
                expiryCandlesAhead = 3,
                marketCondition = "Low-Volatility Drift",
                candles = buildBullishSeries(90, base = 1.0800, step = 0.0002)
            ),
            BacktestSeriesSpec(
                assetPair = "AUD/CAD",
                timeframe = ChartTimeframe.M15,
                expiryLabel = "5m",
                expiryCandlesAhead = 5,
                marketCondition = "Trending Bearish",
                candles = buildBearishSeries(90, base = 0.9050, step = 0.0005)
            ),
            BacktestSeriesSpec(
                assetPair = "USD/JPY",
                timeframe = ChartTimeframe.S15,
                expiryLabel = "1m",
                expiryCandlesAhead = 4,
                marketCondition = "Sideways / Choppy",
                candles = buildSidewaysSeries(90, base = 151.80, amp = 0.04)
            )
        )

        val report = BacktestValidator.evaluateSuite(suite, payoutRatio = 0.82, warmupBars = 36)

        assertTrue("Expected in-sample & out-of-sample bars evaluated", report.inSample.totalBarsEvaluated > 60 && report.outOfSample.totalBarsEvaluated > 60)
        assertEquals(4, report.byAsset.size)
        assertEquals(4, report.byTimeframe.size)
        assertEquals(3, report.byExpiry.size)
        assertEquals(4, report.byCondition.size)
        assertEquals(54.9, report.outOfSample.breakEvenWinRatePercent, 0.2)

        val sidewaysOos = report.byCondition.first { it.label == "Sideways / Choppy" }
        assertTrue(
            "Sideways choppy market should filter out >85% bars as WAIT, got ${sidewaysOos.waitOrNoTradeCount}/${sidewaysOos.totalBarsEvaluated}",
            sidewaysOos.waitOrNoTradeCount >= (sidewaysOos.totalBarsEvaluated * 0.85).toInt()
        )
        assertNotNull(report.outOfSample.winRatePercent)
        assertTrue("Out-of-sample directional trades expected > 20", report.outOfSample.directionalTrades > 20)
        assertTrue(
            "Out-of-sample win rate on trending+filtered set should exceed break-even 54.9%, got ${report.outOfSample.winRatePercent}",
            (report.outOfSample.winRatePercent ?: 0.0) > 55.0
        )
    }

    @Test
    fun `28 candle series with unavailable MACD avoids bearish bias, applies missing penalty, and enforces timeframe gate`() {
        val candles28 = buildBullishSeries(28, base = 2.0800, step = 0.0006)
        val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles28)
        val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles28)

        assertTrue("MACD must report Insufficient on 28 candles", tech.macdStatus.startsWith("Insufficient"))

        // Case A: Timeframe unreadable -> MUST explain clearly why WAIT
        val unverifiedTfResult = TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = candles28,
            technical = tech,
            priceAction = pa,
            detectedPattern = CandlePattern.NONE,
            multiTimeframes = emptyList(),
            countdownIsFinalTwoSeconds = false,
            assetVerified = true,
            timeframeVerified = false
        )
        assertEquals(SignalDirection.WAIT, unverifiedTfResult.direction)
        assertTrue(unverifiedTfResult.missingIndicatorPenalty >= 7)
        assertTrue(unverifiedTfResult.shortDecisionReason.contains("Chart Timeframe"))
        assertTrue(unverifiedTfResult.qualityChecks.any { it.name == "Timeframe" && !it.passed })

        // Ensure missing MACD did NOT add bearish points!
        val macdComp = unverifiedTfResult.scoreBreakdown.first { it.category == "MACD Momentum" }
        assertEquals(0, macdComp.bullishPoints)
        assertEquals(0, macdComp.bearishPoints)

        // Case B: Verified 1m timeframe + clean structure -> evaluates UP cleanly even without MACD
        val verifiedResult = TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = candles28,
            technical = tech,
            priceAction = pa,
            detectedPattern = CandlePattern.NONE,
            multiTimeframes = TechnicalAnalysisEngine.evaluateMultiTimeframes(candles28, ChartTimeframe.M1),
            countdownIsFinalTwoSeconds = false,
            assetVerified = true,
            timeframeVerified = true
        )
        assertEquals(SignalDirection.BUY_UP, verifiedResult.direction)
        assertTrue(verifiedResult.signalScore >= 65)
        assertTrue(verifiedResult.qualityChecks.all { it.passed })
    }

    @Test
    fun `ocr parses mobile timeframe chips and HHMMSS expiry strictly without mixing`() {
        val ocr = ChartOcrAnalyzer()

        assertEquals(ChartTimeframe.M1 to "1m", ocr.parseTimeframe("M1"))
        assertEquals(ChartTimeframe.M1 to "1m", ocr.parseTimeframe("01m"))
        assertEquals(ChartTimeframe.M5 to "5m", ocr.parseTimeframe("5 min"))
        assertEquals(ChartTimeframe.S15 to "15s", ocr.parseTimeframe("S15"))

        val expiryOnly = ocr.extractExpiryFromLines(
            orderPanelLines = listOf("00:01:00", "$10"),
            fallbackLines = emptyList()
        )
        assertEquals("00:01:00", expiryOnly)

        val tfOnly = ocr.extractTimeframeFromLines(
            headerLines = listOf("GBP/NZD OTC", "89%"),
            bottomLines = listOf("M1"),
            otherLines = emptyList()
        )
        assertEquals(ChartTimeframe.M1, tfOnly.first)
        assertEquals("1m", tfOnly.second)

        val falsePositiveCheck = ocr.extractExpiryFromLines(
            orderPanelLines = listOf("14:32:18"), // wall-clock time must NOT be treated as trade expiry
            fallbackLines = listOf()
        )
        assertEquals(null, falsePositiveCheck)

        // Inline toolbar line containing BOTH expiry clock AND timeframe chip must extract timeframe cleanly
        val sharedToolbarTf = ocr.extractTimeframeFromLines(
            headerLines = listOf("GBP/NZD (OTC)", "89%"),
            bottomLines = listOf("Time 00:01:00   M1"),
            otherLines = emptyList()
        )
        assertEquals(ChartTimeframe.M1, sharedToolbarTf.first)
        assertEquals("1m", sharedToolbarTf.second)

        // Explicit Expiry phrase must NOT leak into chart timeframe
        val expiryBlockedFromTf = ocr.extractTimeframeFromLines(
            headerLines = listOf("EUR/USD"),
            bottomLines = listOf("Expiry: 1m"),
            otherLines = emptyList()
        )
        assertEquals(null, expiryBlockedFromTf.first)

        // Newly added intervals and OCR chip normalization (MI / Ml -> M1)
        assertEquals(ChartTimeframe.M1 to "1m", ocr.parseTimeframe("MI"))
        assertEquals(ChartTimeframe.M1 to "1m", ocr.parseTimeframe("Ml"))
        assertEquals(ChartTimeframe.M30 to "30m", ocr.parseTimeframe("M30"))
        assertEquals(ChartTimeframe.S5 to "5s", ocr.parseTimeframe("5s"))
        assertEquals(ChartTimeframe.H4 to "4h", ocr.parseTimeframe("4h"))
    }

    @Test
    fun `controlled low-volatility trend drift stays tradable while flat dead compression blocks`() {
        // Controlled steady bullish drift (~0.45x ATR recent range vs earlier wide swings, positive momentumRatio)
        val driftCandles = mutableListOf<DetectedCandle>()
        var price = 2.0800
        for (i in 0 until 32) {
            val step = 0.0004
            val wick = if (i < 16) 0.8 else 0.12
            val open = price
            val close = price + step
            price = close
            driftCandles += makeCandle(i, open, close, upperExtra = wick, lowerExtra = wick)
        }
        val techDrift = TechnicalAnalysisEngine.buildTechnicalSnapshot(driftCandles)
        val volDrift = TechnicalAnalysisEngine.analyzeVolatility(driftCandles, techDrift.atr14)
        assertFalse(
            "Controlled trend drift should not be falsely flagged dead/untradable (${volDrift.label})",
            volDrift.isTooWeakToTrade
        )

        // Flat dead compression (horizontal micro-chop inside tight box) -> isTooWeakToTrade = true
        val deadCandles = mutableListOf<DetectedCandle>()
        for (i in 0 until 32) {
            val open = 1.1500
            val close = if (i < 22) {
                if (i % 2 == 0) 1.1512 else 1.1488
            } else {
                if (i % 2 == 0) 1.15002 else 1.14998
            }
            val wick = if (i < 22) 0.5 else 0.15
            deadCandles += makeCandle(i, open, close, upperExtra = wick, lowerExtra = wick)
        }
        val techDead = TechnicalAnalysisEngine.buildTechnicalSnapshot(deadCandles)
        val volDead = TechnicalAnalysisEngine.analyzeVolatility(deadCandles, techDead.atr14)
        assertTrue(
            "Dead flat micro-compression must trigger isTooWeakToTrade (${volDead.label})",
            volDead.isTooWeakToTrade
        )
    }
}
