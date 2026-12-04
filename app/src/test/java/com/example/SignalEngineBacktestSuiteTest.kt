package com.example

import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SignalRepository
import com.example.data.local.TradingVisionDatabase
import com.example.domain.analysis.ChartVisionProcessor
import com.example.domain.analysis.LastScanEvaluationContext
import com.example.domain.analysis.SignalPerformanceTracker
import com.example.domain.analysis.TechnicalAnalysisEngine
import com.example.domain.analysis.TradingSignalEngine
import com.example.domain.model.CandlePattern
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DetectedCandle
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TradingSignalResult
import kotlinx.coroutines.runBlocking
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
class SignalEngineBacktestSuiteTest {

    private fun buildCandle(
        index: Int,
        open: Double,
        close: Double,
        wickScale: Double = 0.25
    ): DetectedCandle {
        val body = kotlin.math.abs(close - open).coerceAtLeast(0.0001)
        val high = maxOf(open, close) + body * wickScale
        val low = minOf(open, close) - body * wickScale
        val range = (high - low).coerceAtLeast(1e-6)
        val bodyTop = maxOf(open, close)
        val bodyBot = minOf(open, close)
        return DetectedCandle(
            index = index,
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

    private fun generateUptrendSeries(count: Int, step: Double, pullbackEvery: Int = 0): List<DetectedCandle> {
        var price = 1.1000
        return (0 until count).map { i ->
            val delta = if (pullbackEvery > 0 && i > 5 && i < count - 3 && i % pullbackEvery == 0) {
                -step * 0.45
            } else {
                step
            }
            val open = price
            val close = price + delta
            price = close
            buildCandle(i, open, close)
        }
    }

    private fun generateDowntrendSeries(count: Int, step: Double, bounceEvery: Int = 0): List<DetectedCandle> {
        var price = 1.2500
        return (0 until count).map { i ->
            val delta = if (bounceEvery > 0 && i > 5 && i < count - 3 && i % bounceEvery == 0) {
                step * 0.45
            } else {
                -step
            }
            val open = price
            val close = price + delta
            price = close
            buildCandle(i, open, close)
        }
    }

    private fun generateSidewaysSeries(count: Int, amplitude: Double): List<DetectedCandle> {
        val base = 1.1500
        return (0 until count).map { i ->
            val dir = if (i % 2 == 0) 1.0 else -1.0
            val open = base - dir * amplitude * 0.4
            val close = base + dir * amplitude * 0.4
            buildCandle(i, open, close, wickScale = 0.45)
        }
    }

    @Test
    fun `100 plus synthetic and historical market scenarios satisfy weighted decision rules`() {
        var scenarioCount = 0

        // 1..25: 25 Strong Bullish Uptrend scenarios -> BUY_UP ("Strong UP" or "UP", score >= 70)
        for (i in 1..25) {
            val step = 0.0003 + i * 0.00003
            val candles = generateUptrendSeries(count = 40 + (i % 15), step = step, pullbackEvery = 6)
            val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)
            val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles)
            val mtf = TechnicalAnalysisEngine.evaluateMultiTimeframes(candles, ChartTimeframe.M1)
            val res = TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = candles,
                technical = tech,
                priceAction = pa,
                detectedPattern = if (i % 2 == 0) CandlePattern.BULLISH_ENGULFING else CandlePattern.NONE,
                multiTimeframes = mtf,
                countdownIsFinalTwoSeconds = false
            )
            assertEquals("Scenario bull #$i expected BUY_UP", SignalDirection.BUY_UP, res.direction)
            assertTrue("Scenario bull #$i expected score >= 65, got ${res.signalScore}", res.signalScore >= 65)
            assertTrue("Expected breakdown for bull #$i", res.scoreBreakdown.isNotEmpty())
            assertEquals("WHY UP?", res.whyDecisionTitle)
            assertTrue(res.strongestSupportingEvidence.isNotBlank())
            assertTrue(res.indicatorTelemetryLine.isNotBlank())
            scenarioCount++
        }

        // 26..45: 20 Bullish + Conflicting Mild Negative MACD / Neutral RSI 54.4 scenarios -> MUST return UP (not automatic WAIT)
        for (i in 1..20) {
            val baseCandles = generateUptrendSeries(count = 36, step = 0.0006, pullbackEvery = 5).toMutableList()
            val syntheticTech = TechnicalAnalysisEngine.buildTechnicalSnapshot(baseCandles).copy(
                rsi14 = 54.4,
                macdLine = 0.0002,
                macdSignal = 0.0003,
                macdHistogram = -0.00008,
                structureSummary = "HH/HL Bullish Structure",
                volatilitySummary = "Moderate Volatility (1.0x ATR)"
            )
            val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(baseCandles).copy(
                event = "Momentum",
                confirmed = true,
                status = "Confirmed (Momentum)"
            )
            val res = TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = baseCandles,
                technical = syntheticTech,
                priceAction = pa,
                detectedPattern = if (i % 3 == 0) CandlePattern.HAMMER else CandlePattern.NONE,
                multiTimeframes = emptyList(),
                countdownIsFinalTwoSeconds = false
            )
            assertEquals(
                "Conflict scenario #$i (EMA bull + RSI 54.4 + mild MACD bear) must evaluate UP, not automatic WAIT (score=${res.bullishScore} vs ${res.bearishScore})",
                SignalDirection.BUY_UP,
                res.direction
            )
            assertTrue(res.signalScore >= 65)
            scenarioCount++
        }

        // 46..70: 25 Strong Bearish Downtrend scenarios -> SELL_DOWN
        for (i in 1..25) {
            val step = 0.0003 + i * 0.00003
            val candles = generateDowntrendSeries(count = 40 + (i % 15), step = step, bounceEvery = 6)
            val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)
            val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles)
            val mtf = TechnicalAnalysisEngine.evaluateMultiTimeframes(candles, ChartTimeframe.M1)
            val res = TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = candles,
                technical = tech,
                priceAction = pa,
                detectedPattern = if (i % 2 == 0) CandlePattern.BEARISH_ENGULFING else CandlePattern.NONE,
                multiTimeframes = mtf,
                countdownIsFinalTwoSeconds = false
            )
            assertEquals("Scenario bear #$i expected SELL_DOWN", SignalDirection.SELL_DOWN, res.direction)
            assertTrue("Scenario bear #$i expected score >= 65, got ${res.signalScore}", res.signalScore >= 65)
            assertEquals("WHY DOWN?", res.whyDecisionTitle)
            scenarioCount++
        }

        // 71..85: 15 Sideways Choppy & True 50/50 Conflicting Markets -> WAIT
        for (i in 1..15) {
            val candles = generateSidewaysSeries(count = 36 + i, amplitude = 0.0005 + i * 0.00005)
            val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)
            val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles)
            val res = TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = candles,
                technical = tech,
                priceAction = pa,
                detectedPattern = if (i % 2 == 0) CandlePattern.DOJI else CandlePattern.NONE,
                multiTimeframes = emptyList(),
                countdownIsFinalTwoSeconds = false
            )
            assertEquals("Sideways choppy scenario #$i expected WAIT", SignalDirection.WAIT, res.direction)
            assertEquals("WHY WAIT?", res.whyDecisionTitle)
            scenarioCount++
        }

        // 86..95: 10 Extreme Volatility Spike / Low-Confidence Squeeze / Final-2s Low-Score -> WAIT
        for (i in 1..10) {
            val candles = generateSidewaysSeries(count = 32, amplitude = 0.0003).toMutableList()
            val lastClose = candles.last().close
            candles[candles.lastIndex] = DetectedCandle(
                index = candles.lastIndex,
                open = lastClose,
                high = lastClose + 0.0150,
                low = lastClose - 0.0145,
                close = lastClose + 0.0002,
                isBullish = true,
                bodyRatio = 0.05,
                upperWickRatio = 0.48,
                lowerWickRatio = 0.47,
                closePositionRatio = 0.50
            )
            val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)
            val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles)
            val res = TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = candles,
                technical = tech,
                priceAction = pa,
                detectedPattern = CandlePattern.DOJI,
                multiTimeframes = emptyList(),
                countdownIsFinalTwoSeconds = i % 2 == 0
            )
            assertEquals("Volatility spike scenario #$i expected WAIT", SignalDirection.WAIT, res.direction)
            scenarioCount++
        }

        // 96..102: 7 Weak/Short History (<15 candles) -> WAIT
        for (count in 6..12) {
            val candles = generateUptrendSeries(count = count, step = 0.0005)
            val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)
            val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles)
            val res = TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = candles,
                technical = tech,
                priceAction = pa,
                detectedPattern = CandlePattern.NONE,
                multiTimeframes = emptyList(),
                countdownIsFinalTwoSeconds = false
            )
            assertEquals("Short history ($count candles) expected WAIT", SignalDirection.WAIT, res.direction)
            scenarioCount++
        }

        // 103..110: 8 Unsafe / Unreliable Metadata or <6 Candles -> NO_TRADE
        for (i in 1..8) {
            val candles = if (i <= 5) generateUptrendSeries(count = i, step = 0.0005)
            else generateUptrendSeries(count = 30, step = 0.0005)
            val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)
            val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles)
            val res = TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = candles,
                technical = tech,
                priceAction = pa,
                detectedPattern = CandlePattern.NONE,
                multiTimeframes = emptyList(),
                countdownIsFinalTwoSeconds = false,
                assetVerified = false,
                timeframeVerified = false
            )
            assertEquals("Unreliable scenario #$i expected NO_TRADE", SignalDirection.NO_TRADE, res.direction)
            assertEquals("NO TRADE", res.signalStrengthLabel)
            assertEquals("WHY NO TRADE?", res.whyDecisionTitle)
            scenarioCount++
        }

        assertTrue("Expected at least 100 scenarios verified, got $scenarioCount", scenarioCount >= 110)
    }

    @Test
    fun `candle count consistency guarantees recognized never exceeds detected and avoids double-counting`() {
        val width = 1080
        val height = 720
        val bg = Color.rgb(16, 20, 30)
        val green = Color.rgb(38, 166, 154)
        val red = Color.rgb(239, 83, 80)
        val pixels = IntArray(width * height) { bg }

        // Draw 35 clean distinct candles with 1px wicks & 12px bodies
        val drawnCount = 35
        for (i in 0 until drawnCount) {
            val left = 60 + i * 26
            val c = if (i % 3 != 0) green else red
            val centerY = 380 - (i % 10) * 8
            val bodyTop = centerY - 24
            val bodyBot = centerY + 24
            for (y in (bodyTop - 12)..(bodyBot + 12)) {
                pixels[y * width + (left + 6)] = c
            }
            for (y in bodyTop..bodyBot) {
                for (x in left until (left + 12)) {
                    pixels[y * width + x] = c
                }
            }
        }
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)

        val extraction = ChartVisionProcessor.processBitmap(bmp)
        assertTrue(
            "recognizedCandlesCount (${extraction.recognizedCandlesCount}) must never exceed detectedCandlesCount (${extraction.detectedCandlesCount})",
            extraction.recognizedCandlesCount <= extraction.detectedCandlesCount
        )
        assertTrue(
            "Expected near-exact 35 candles without 66-candle over-splitting, got detected=${extraction.detectedCandlesCount}, recognized=${extraction.recognizedCandlesCount}",
            extraction.detectedCandlesCount in 30..38 && extraction.recognizedCandlesCount in 30..38
        )
        assertEquals(extraction.candles.sortedBy { it.index }, extraction.candles)

        bmp.recycle()
        extraction.croppedChartBitmap.recycle()
    }

    @Test
    fun `dense 42 candle mobile chart with staircase steps small bars and EMA line clears 28 candle cap`() {
        val width = 1080
        val height = 1920
        val bg = Color.rgb(14, 18, 28)
        val green = Color.rgb(34, 188, 118)
        val red = Color.rgb(236, 76, 84)
        val emaGreen = Color.rgb(52, 211, 153)
        val pixels = IntArray(width * height) { bg }

        // Draw top mobile broker chrome bar & bottom trade order controls
        for (y in 0 until 170) {
            for (x in 0 until width) pixels[y * width + x] = Color.rgb(22, 26, 38)
        }
        for (y in 1610 until height) {
            for (x in 0 until width) pixels[y * width + x] = Color.rgb(20, 24, 36)
        }

        // Draw horizontal 2px green EMA curve across the chart body to verify EMA line filtering & body containment
        for (x in 40 until 980) {
            val emaY = (1020 - ((x - 40) * 0.18)).toInt()
            for (dy in 0..1) {
                pixels[(emaY + dy) * width + x] = emaGreen
            }
        }

        // Draw 42 candles (10px wide, 20px pitch), including tight diagonal green staircases & small-body continuation bars
        val drawnCount = 42
        for (i in 0 until drawnCount) {
            val left = 48 + i * 21
            val isBull = i % 4 != 2
            val color = if (isBull) green else red
            val baseCenter = 1120 - i * 9
            val halfBody = if (i % 7 == 0) 4 else 18 // Mix small continuation bars & full-body bars
            val bodyTop = baseCenter - halfBody
            val bodyBot = baseCenter + halfBody

            for (y in (bodyTop - 10)..(bodyBot + 10)) {
                pixels[y * width + (left + 5)] = color
            }
            for (y in bodyTop..bodyBot) {
                for (x in left until (left + 10)) {
                    pixels[y * width + x] = color
                }
            }
        }

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)

        val extraction = ChartVisionProcessor.processBitmap(bmp)
        assertTrue(
            "Expected >= 35 recognized candles on 42-candle dense chart (must clear 28 cap), got ${extraction.recognizedCandlesCount}",
            extraction.recognizedCandlesCount >= 35
        )
        assertTrue(
            "Avoid over-splitting phantom candles on 42-candle chart, got ${extraction.recognizedCandlesCount}",
            extraction.recognizedCandlesCount <= 46
        )
        assertEquals(extraction.candles.sortedBy { it.index }, extraction.candles)

        bmp.recycle()
        extraction.croppedChartBitmap.recycle()
    }

    @Test
    fun `resistance distance avoids false 0_00x ATR blocking on clean breakouts and detects real rejections`() {
        // Case A: Uptrend breaks cleanly above prior swing resistance cluster -> NO false 0.00x ATR block
        val breakoutCandles = mutableListOf<DetectedCandle>()
        var price = 2.0800
        // 30 bars oscillating below ~2.0880 resistance ceiling, then 8 bullish breakout bars climbing past 2.0940
        for (i in 0 until 38) {
            val delta = when {
                i < 10 -> 0.0007
                i in 10..15 -> -0.0005
                i in 16..22 -> 0.0006
                i in 23..28 -> -0.0004
                else -> 0.0011 // Strong breakout push above prior highs
            }
            val open = price
            val close = price + delta
            price = close
            breakoutCandles += buildCandle(i, open, close, wickScale = 0.2)
        }
        val techBreak = TechnicalAnalysisEngine.buildTechnicalSnapshot(breakoutCandles)
        val paBreak = TechnicalAnalysisEngine.buildPriceActionSnapshot(breakoutCandles)
        val srBreak = TechnicalAnalysisEngine.analyzeSupportResistance(breakoutCandles, paBreak, techBreak.atr14)

        val distRes = srBreak.distanceToResistanceAtr
        assertTrue(
            "Breakout resistance distance must be null or > 0.05x ATR (never negative or false 0.00x block), got $distRes",
            distRes == null || distRes > 0.05
        )
        assertFalse("Breakout should not mark isBlockingUpside=true", srBreak.isBlockingUpside)

        val synthBreak = TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = breakoutCandles,
            technical = techBreak,
            priceAction = paBreak,
            detectedPattern = CandlePattern.NONE,
            multiTimeframes = TechnicalAnalysisEngine.evaluateMultiTimeframes(breakoutCandles, ChartTimeframe.M1),
            countdownIsFinalTwoSeconds = false,
            assetVerified = true,
            timeframeVerified = true
        )
        assertEquals(SignalDirection.BUY_UP, synthBreak.direction)
        assertEquals("WHY UP?", synthBreak.whyDecisionTitle)
        assertFalse(synthBreak.supportResistanceRisk.startsWith("High Upside"))

        // Case B: Fresh overhead swing resistance right above latest bar WITH upper rejection wick -> blocks upside cleanly
        val rejectionCandles = mutableListOf<DetectedCandle>()
        var rPrice = 1.0850
        for (i in 0 until 34) {
            val step = when {
                i in 0..8 -> 0.0006
                i in 9..13 -> -0.0008 // swing high around bar 8 (~1.0904)
                i in 14..21 -> 0.0004
                i in 22..26 -> -0.0003
                else -> 0.00035
            }
            val open = rPrice
            val close = rPrice + step
            rPrice = close
            rejectionCandles += buildCandle(i, open, close, wickScale = 0.18)
        }
        // Explicitly pin swing peak high at bar 20 to 1.0920 and latest bar closing just below 1.0918 with long upper wick
        val peak = rejectionCandles[20]
        rejectionCandles[20] = peak.copy(high = peak.close + 0.0020)
        val resLevel = rejectionCandles[20].high
        val lastIdx = rejectionCandles.lastIndex
        rejectionCandles[lastIdx] = DetectedCandle(
            index = lastIdx,
            open = resLevel - 0.0006,
            high = resLevel + 0.0001,
            low = resLevel - 0.0008,
            close = resLevel - 0.0002,
            isBullish = true,
            bodyRatio = 0.35,
            upperWickRatio = 0.48,
            lowerWickRatio = 0.17,
            closePositionRatio = 0.62
        )
        val techRej = TechnicalAnalysisEngine.buildTechnicalSnapshot(rejectionCandles)
        val paRej = TechnicalAnalysisEngine.buildPriceActionSnapshot(rejectionCandles)
        val srRej = TechnicalAnalysisEngine.analyzeSupportResistance(rejectionCandles, paRej, techRej.atr14)
        assertTrue(
            "Expected resistance rejection near overhead wick ceiling to detect high upside risk (dist=${srRej.distanceToResistanceAtr}, rej=${srRej.recentRejection})",
            srRej.isBlockingUpside || srRej.recentRejection != "None"
        )
    }

    @Test
    fun `manual timeframe correction immediately re-evaluates WAIT to BUY_UP and persists to Room`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(context, TradingVisionDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = SignalRepository(db.signalDao(), db.executionLogDao())
            val engine = TradingSignalEngine(signalRepository = repo, context = null)

            val candles = generateUptrendSeries(count = 40, step = 0.0005, pullbackEvery = 6)
            val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)
            val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles)

            // Save initial WAIT result simulating GBP/NZD scan with unreadable Chart Timeframe
            val initialSynth = TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = candles,
                technical = tech,
                priceAction = pa,
                detectedPattern = CandlePattern.BULLISH_ENGULFING,
                multiTimeframes = emptyList(),
                countdownIsFinalTwoSeconds = false,
                assetVerified = true,
                timeframeVerified = false
            )
            assertEquals(SignalDirection.WAIT, initialSynth.direction)

            val initialResult = TradingSignalResult(
                assetName = "GBP/NZD",
                assetNeedsVerification = false,
                detectedTimeframeLabel = "UNKNOWN TIMEFRAME",
                timeframeNeedsVerification = true,
                timeframe = null,
                detectedExpiryLabel = "00:01:00",
                expiryNeedsVerification = false,
                direction = initialSynth.direction,
                signalStrengthLabel = "WAIT",
                signalScore = initialSynth.signalScore,
                bullishScore = initialSynth.bullishScore,
                bearishScore = initialSynth.bearishScore,
                neutralConflictScore = initialSynth.neutralConflictScore,
                shortDecisionReason = initialSynth.shortDecisionReason,
                whyDecisionTitle = initialSynth.whyDecisionTitle,
                timestampMillis = System.currentTimeMillis(),
                marketTrend = initialSynth.marketDirection,
                marketCondition = initialSynth.marketCondition,
                emaSummary = tech.emaStatus,
                rsiSummary = tech.rsiStatus,
                macdSummary = tech.macdStatus,
                priceActionSummary = initialSynth.priceActionNote,
                candlestickPattern = initialSynth.candlestickPattern,
                timeframeAgreement = emptyList(),
                technicalSnapshot = tech,
                priceAction = pa,
                explanation = initialSynth.rationale,
                dataQuality = "GOOD (40 candles)",
                detectedCandleCount = 40,
                recognizedCandleCount = 40,
                modelUsed = "Local CV + OCR + Technical Engine",
                secondaryVerificationStatus = "Complete"
            )
            val savedId = repo.saveSignal(initialResult)
            val persistedWait = initialResult.copy(id = savedId)

            val scanContext = LastScanEvaluationContext(
                candles = candles,
                technicalSnapshot = tech,
                priceActionSnapshot = pa,
                detectedPattern = CandlePattern.BULLISH_ENGULFING,
                countdownIsFinalTwoSeconds = false,
                aiConnected = false,
                aiOutput = null,
                isDataStale = false
            )

            // Apply manual confirmation: 1m chart timeframe -> must immediately turn BUY_UP without rescanning
            val reEvaluated = engine.reEvaluateWithManualCorrection(
                previous = persistedWait,
                context = scanContext,
                manualTimeframe = ChartTimeframe.M1
            )

            assertEquals(SignalDirection.BUY_UP, reEvaluated.direction)
            assertEquals(ChartTimeframe.M1, reEvaluated.timeframe)
            assertTrue(reEvaluated.detectedTimeframeLabel.contains("1m"))
            assertTrue(reEvaluated.diagnosticStatus.timeframeDetectionStatus.startsWith("MANUAL"))
            assertEquals("WHY UP?", reEvaluated.whyDecisionTitle)

            val fromDb = repo.getById(savedId)
            assertNotNull(fromDb)
            assertEquals(SignalDirection.BUY_UP, fromDb?.direction)
            assertTrue(fromDb?.detectedTimeframeLabel?.contains("1m") == true)
        } finally {
            db.close()
        }
    }

    @Test
    fun `performance tracker separates accuracy by asset and by expiry duration`() {
        val sampleSignals = listOf(
            makeResult("USD/JPY", "1m", SignalDirection.BUY_UP, "WIN"),
            makeResult("USD/JPY", "1m", SignalDirection.BUY_UP, "WIN"),
            makeResult("USD/JPY", "5m", SignalDirection.SELL_DOWN, "LOSS"),
            makeResult("EUR/USD (OTC)", "1m", SignalDirection.BUY_UP, "WIN"),
            makeResult("EUR/USD (OTC)", "5m", SignalDirection.SELL_DOWN, "WIN"),
            makeResult("EUR/USD (OTC)", "5m", SignalDirection.WAIT, "PENDING")
        )

        val summary = SignalPerformanceTracker.summarize(sampleSignals)
        assertEquals(6, summary.totalSignals)
        assertEquals(5, summary.evaluatedCount)
        assertEquals(4, summary.wins)
        assertEquals(1, summary.losses)
        assertEquals(80, summary.overallAccuracyPercent)

        val usdjpy = summary.byAsset.first { it.key == "USD/JPY" }
        assertEquals(66, usdjpy.accuracyPercent)
        val eurusd = summary.byAsset.first { it.key == "EUR/USD (OTC)" }
        assertEquals(100, eurusd.accuracyPercent)

        val exp1m = summary.byExpiry.first { it.key == "1m" }
        assertEquals(100, exp1m.accuracyPercent)
        val exp5m = summary.byExpiry.first { it.key == "5m" }
        assertEquals(50, exp5m.accuracyPercent)

        assertEquals("WIN", SignalRepository.evaluateOutcome(SignalDirection.BUY_UP, 1.1000, 1.1012))
        assertEquals("LOSS", SignalRepository.evaluateOutcome(SignalDirection.BUY_UP, 1.1000, 1.0990))
        assertEquals("WIN", SignalRepository.evaluateOutcome(SignalDirection.SELL_DOWN, 1.1000, 1.0985))
        assertEquals("DRAW", SignalRepository.evaluateOutcome(SignalDirection.SELL_DOWN, 1.1000, 1.1000))
        assertEquals("PENDING", SignalRepository.evaluateOutcome(SignalDirection.WAIT, 1.1000, 1.1020))
    }

    private fun makeResult(
        asset: String,
        expiry: String,
        direction: SignalDirection,
        outcome: String
    ): TradingSignalResult {
        return TradingSignalResult(
            assetName = asset,
            detectedExpiryLabel = expiry,
            direction = direction,
            timestampMillis = 1_700_000_000_000L,
            marketTrend = "Bullish",
            marketCondition = "Trending",
            emaSummary = "Bullish",
            rsiSummary = "58.0",
            macdSummary = "Bullish",
            priceActionSummary = "Momentum",
            candlestickPattern = "None",
            timeframeAgreement = emptyList(),
            technicalSnapshot = TechnicalSnapshot(candleCount = 35),
            priceAction = com.example.domain.model.PriceActionSnapshot(),
            explanation = "Test",
            dataQuality = "GOOD",
            modelUsed = "Local",
            secondaryVerificationStatus = "Complete",
            backtestOutcome = outcome
        )
    }
}
