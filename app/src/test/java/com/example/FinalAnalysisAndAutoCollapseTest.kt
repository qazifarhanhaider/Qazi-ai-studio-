package com.example

import com.example.domain.analysis.ChartOcrAnalyzer
import com.example.domain.analysis.ChartVisionProcessor
import com.example.domain.analysis.TechnicalAnalysisEngine
import com.example.domain.model.CandlePattern
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DetectedCandle
import com.example.domain.model.OverlayScanState
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.service.SessionCoordinator
import com.example.ui.components.DemoChartBitmapGenerator
import com.example.ui.components.DemoScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Comprehensive verification of all 10 required chart analysis conditions,
 * anti-fake-UP guards, multi-pair/timeframe recognition, and scanId-bound 2s auto-collapse.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TradingVisionApplication::class)
class FinalAnalysisAndAutoCollapseTest {

    private fun makeCandle(
        index: Int,
        open: Double,
        high: Double,
        low: Double,
        close: Double
    ): DetectedCandle {
        val range = (high - low).coerceAtLeast(1e-6)
        val body = kotlin.math.abs(close - open)
        val upper = (high - maxOf(open, close)).coerceAtLeast(0.0)
        val lower = (minOf(open, close) - low).coerceAtLeast(0.0)
        return DetectedCandle(
            index = index,
            open = open,
            high = high,
            low = low,
            close = close,
            isBullish = close >= open,
            bodyRatio = (body / range).coerceIn(0.0, 1.0),
            upperWickRatio = (upper / range).coerceIn(0.0, 1.0),
            lowerWickRatio = (lower / range).coerceIn(0.0, 1.0),
            closePositionRatio = ((close - low) / range).coerceIn(0.0, 1.0)
        )
    }

    private fun evaluateSeries(candles: List<DetectedCandle>) = run {
        val pattern = TechnicalAnalysisEngine.detectCandlePattern(candles)
        val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)
        val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles)
        TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = candles,
            technical = tech,
            priceAction = pa,
            detectedPattern = pattern,
            multiTimeframes = emptyList(),
            countdownIsFinalTwoSeconds = false
        )
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `condition 1 and 2 clearly bullish produces UP and clearly bearish produces DOWN`() {
        val bullCandles = DemoChartBitmapGenerator.generateSeries(DemoScenario.USD_JPY_BULLISH, 42)
        val bullBitmap = DemoChartBitmapGenerator.renderChartBitmap(
            candles = bullCandles,
            asset = "USD/JPY",
            timeframe = ChartTimeframe.M1,
            expiryLabel = "00:01:00",
            countdownSeconds = 20,
            payoutPercent = 85
        )
        val cvBull = ChartVisionProcessor.processBitmap(bullBitmap)
        bullBitmap.recycle()
        assertTrue(cvBull.recognitionConfidence >= 65)
        val bullSynth = evaluateSeries(cvBull.candles)
        assertEquals(SignalDirection.BUY_UP, bullSynth.direction)
        assertTrue(bullSynth.isConfirmedEntrySetup)
        assertTrue(bullSynth.confidencePercent in 55..99)

        val bearCandles = DemoChartBitmapGenerator.generateSeries(DemoScenario.EUR_USD_BEARISH, 42)
        val bearBitmap = DemoChartBitmapGenerator.renderChartBitmap(
            candles = bearCandles,
            asset = "EUR/USD",
            timeframe = ChartTimeframe.M5,
            expiryLabel = "00:05:00",
            countdownSeconds = 24,
            payoutPercent = 84
        )
        val cvBear = ChartVisionProcessor.processBitmap(bearBitmap)
        bearBitmap.recycle()
        assertTrue(cvBear.recognitionConfidence >= 65)
        val bearSynth = evaluateSeries(cvBear.candles)
        assertEquals(SignalDirection.SELL_DOWN, bearSynth.direction)
        assertTrue(bearSynth.isConfirmedEntrySetup)
        assertTrue(bearSynth.confidencePercent in 55..99)
    }

    @Test
    fun `condition 3 sideways consolidation market never fabricates UP or DOWN`() {
        val sideways = (0 until 40).map { idx ->
            val base = 1.2500 + if (idx % 2 == 0) 0.0001 else -0.0001
            val isBull = idx % 2 == 0
            val close = if (isBull) base + 0.00025 else base - 0.00025
            makeCandle(
                index = idx,
                open = base,
                high = maxOf(base, close) + 0.00025,
                low = minOf(base, close) - 0.00025,
                close = close
            )
        }
        val synth = evaluateSeries(sideways)
        assertNotEquals(SignalDirection.BUY_UP, synth.direction)
        assertNotEquals(SignalDirection.SELL_DOWN, synth.direction)
        assertNotEquals(SignalDirection.BUY_UP, synth.dominantBiasDirection)
        assertNotEquals(SignalDirection.SELL_DOWN, synth.dominantBiasDirection)
        assertFalse(synth.isConfirmedEntrySetup)
    }

    @Test
    fun `condition 4 sudden reversal detects morning star, evening star, and blocks stale EMA UP bias`() {
        // Morning star at end of downtrend
        val morningStarSeries = mutableListOf<DetectedCandle>()
        var p = 1.1500
        for (i in 0 until 32) {
            val open = p
            val close = p - 0.0006
            morningStarSeries += makeCandle(i, open, open + 0.0002, close - 0.0002, close)
            p = close
        }
        morningStarSeries += makeCandle(32, p + 0.0002, p + 0.0003, p - 0.0014, p - 0.0012) // big bear
        morningStarSeries += makeCandle(33, p - 0.00125, p - 0.0011, p - 0.00145, p - 0.00122) // tiny doji
        morningStarSeries += makeCandle(34, p - 0.0012, p + 0.0004, p - 0.0013, p + 0.0003) // strong bull engulfing midpoint
        assertEquals(CandlePattern.MORNING_STAR, TechnicalAnalysisEngine.detectCandlePattern(morningStarSeries))

        // Evening star / sharp bearish reversal after prior uptrend -> MUST NOT emit stale UP!
        val uptrendThenBearReversal = mutableListOf<DetectedCandle>()
        p = 1.1000
        for (i in 0 until 32) {
            val open = p
            val close = p + 0.0005
            uptrendThenBearReversal += makeCandle(i, open, close + 0.00015, open - 0.00015, close)
            p = close
        }
        uptrendThenBearReversal += makeCandle(32, p, p + 0.0013, p - 0.0001, p + 0.0012) // large bull
        uptrendThenBearReversal += makeCandle(33, p + 0.00125, p + 0.0014, p + 0.0011, p + 0.00122) // small star
        uptrendThenBearReversal += makeCandle(34, p + 0.0012, p + 0.0013, p - 0.0006, p - 0.0005) // strong bear into body
        assertEquals(CandlePattern.EVENING_STAR, TechnicalAnalysisEngine.detectCandlePattern(uptrendThenBearReversal))

        val reversalSynth = evaluateSeries(uptrendThenBearReversal)
        assertNotEquals(SignalDirection.BUY_UP, reversalSynth.direction)
    }

    @Test
    fun `condition 5 and 6 price directly at major resistance blocks UP and price at major support blocks DOWN`() {
        // Condition 5: Uptrend hitting an already-established double-top resistance cap right at the latest close
        val atResistance = mutableListOf<DetectedCandle>()
        var p = 1.2000
        for (i in 0 until 20) {
            val c = p + 0.0004
            atResistance += makeCandle(i, p, c + 0.0001, p - 0.0001, c)
            p = c
        }
        // Peak 1 at 1.2100 then pullback
        atResistance += makeCandle(20, p, 1.2100, p - 0.0001, 1.2096)
        atResistance += makeCandle(21, 1.2096, 1.2098, 1.2070, 1.2072)
        atResistance += makeCandle(22, 1.2072, 1.2075, 1.2055, 1.2060)
        // Rally right back up to 1.2099 (flat against 1.2100 resistance with rejection wick)
        for (i in 23..33) {
            val prevClose = atResistance.last().close
            val nextClose = (prevClose + 0.00035).coerceAtMost(1.2099)
            atResistance += makeCandle(i, prevClose, nextClose + 0.00015, prevClose - 0.0001, nextClose)
        }
        atResistance += makeCandle(34, 1.2095, 1.2103, 1.2094, 1.2098)
        val resSynth = evaluateSeries(atResistance)
        assertNotEquals(SignalDirection.BUY_UP, resSynth.direction)

        // Condition 6: Downtrend hitting an established support floor right at latest close
        val atSupport = mutableListOf<DetectedCandle>()
        p = 1.3000
        for (i in 0 until 20) {
            val c = p - 0.0004
            atSupport += makeCandle(i, p, p + 0.0001, c - 0.0001, c)
            p = c
        }
        // Trough 1 at 1.2900 then bounce
        atSupport += makeCandle(20, p, p + 0.0001, 1.2900, 1.2904)
        atSupport += makeCandle(21, 1.2904, 1.2930, 1.2902, 1.2928)
        atSupport += makeCandle(22, 1.2928, 1.2942, 1.2924, 1.2938)
        for (i in 23..33) {
            val prevClose = atSupport.last().close
            val nextClose = (prevClose - 0.00032).coerceAtLeast(1.2902)
            atSupport += makeCandle(i, prevClose, prevClose + 0.0001, nextClose - 0.00015, nextClose)
        }
        atSupport += makeCandle(34, 1.2906, 1.2908, 1.2900, 1.2901)
        val supSynth = evaluateSeries(atSupport)
        assertNotEquals(SignalDirection.SELL_DOWN, supSynth.direction)
    }

    @Test
    fun `condition 7 insufficient candle data returns NO_TRADE or WAIT and never fabricates UP or DOWN`() {
        val fiveCandles = (0 until 5).map { i ->
            makeCandle(i, 1.1000 + i * 0.001, 1.1012 + i * 0.001, 1.0998 + i * 0.001, 1.1010 + i * 0.001)
        }
        val tinySynth = evaluateSeries(fiveCandles)
        assertEquals(SignalDirection.NO_TRADE, tinySynth.direction)
        assertEquals(SignalDirection.NO_TRADE, tinySynth.dominantBiasDirection)
        assertFalse(tinySynth.isConfirmedEntrySetup)

        val twelveCandles = (0 until 12).map { i ->
            makeCandle(i, 1.1000 + i * 0.001, 1.1012 + i * 0.001, 1.0998 + i * 0.001, 1.1010 + i * 0.001)
        }
        val shortSynth = evaluateSeries(twelveCandles)
        assertNotEquals(SignalDirection.BUY_UP, shortSynth.direction)
        assertNotEquals(SignalDirection.SELL_DOWN, shortSynth.direction)
        assertFalse(shortSynth.isConfirmedEntrySetup)
    }

    @Test
    fun `condition 8 and 9 recognizes multiple currency pairs and distinct chart timeframes from expiry`() {
        val analyzer = ChartOcrAnalyzer()

        val cases = listOf(
            Triple(listOf("USD/JPY", "Chart 5m", "Expiry 00:01:00", "85%"), "USD/JPY", ChartTimeframe.M5),
            Triple(listOf("EUR/USD", "Timeframe 15m", "Duration 1 min", "84%"), "EUR/USD", ChartTimeframe.M15),
            Triple(listOf("GBP/NZD", "1h", "Trade Expiry 00:05:00", "82%"), "GBP/NZD", ChartTimeframe.H1),
            Triple(listOf("USD/INR (OTC)", "15s", "Timer 00:12", "Expiry 1m"), "USD/INR (OTC)", ChartTimeframe.S15)
        )

        cases.forEach { (lines, expectedAsset, expectedTf) ->
            val detectedAsset = lines.firstNotNullOfOrNull { analyzer.parseAssetPair(it) }
            val (detectedTf, _) = analyzer.extractTimeframeFromLines(
                headerLines = lines,
                bottomLines = emptyList(),
                otherLines = emptyList()
            )
            assertEquals(expectedAsset, detectedAsset)
            assertEquals(expectedTf, detectedTf)
        }
    }

    @Test
    fun `condition 10 repeated fresh scans advance scanId, auto-collapse to IDLE, and block stale timers`() {
        SessionCoordinator.setServiceRunning(false)
        SessionCoordinator.setServiceRunning(true)

        val scan1 = SessionCoordinator.beginNewScan()
        assertEquals(OverlayScanState.SCANNING, SessionCoordinator.overlayState.value)

        val upResult = TradingSignalResult(
            id = 10L,
            scanId = scan1,
            assetName = "USD/JPY",
            assetNeedsVerification = false,
            detectedTimeframeLabel = "1m",
            timeframe = ChartTimeframe.M1,
            detectedExpiryLabel = "00:01:00",
            expiryNeedsVerification = false,
            direction = SignalDirection.BUY_UP,
            dominantBiasDirection = SignalDirection.BUY_UP,
            isConfirmedEntrySetup = true,
            signalStrengthLabel = "Strong UP",
            signalScore = 82,
            confidencePercent = 82,
            timestampMillis = 1_700_000_001_000L,
            marketTrend = "Bullish",
            marketCondition = "Trending",
            emaSummary = "Aligned",
            rsiSummary = "60.2",
            macdSummary = "Bullish",
            priceActionSummary = "HH/HL",
            candlestickPattern = "Strong Bullish",
            timeframeAgreement = emptyList(),
            technicalSnapshot = com.example.domain.model.TechnicalSnapshot(candleCount = 40),
            priceAction = com.example.domain.model.PriceActionSnapshot(),
            explanation = "Diagnostic UP",
            dataQuality = "GOOD",
            modelUsed = "Gemini",
            secondaryVerificationStatus = "Verified"
        )

        assertTrue(SessionCoordinator.completeWithSignal(scan1, upResult))
        assertEquals(OverlayScanState.SIGNAL_UP, SessionCoordinator.overlayState.value)
        assertNotNull(SessionCoordinator.latestResult.value)

        // Collapse scan 1 after 2s -> clears active signal while preserving diagnostic result
        assertTrue(SessionCoordinator.beginCollapsing(scan1))
        assertEquals(OverlayScanState.COLLAPSING, SessionCoordinator.overlayState.value)
        assertTrue(SessionCoordinator.finishCollapseToIdle(scan1))
        assertEquals(OverlayScanState.IDLE, SessionCoordinator.overlayState.value)
        assertNull(SessionCoordinator.latestResult.value)
        assertNotNull(SessionCoordinator.latestDiagnosticResult.value)

        // Scan 2 on a bearish chart produces DOWN without reusing scan 1's UP result
        val scan2 = SessionCoordinator.beginNewScan()
        assertTrue(scan2 > scan1)
        val downResult = upResult.copy(
            id = 11L,
            scanId = scan2,
            assetName = "EUR/USD",
            direction = SignalDirection.SELL_DOWN,
            dominantBiasDirection = SignalDirection.SELL_DOWN,
            signalStrengthLabel = "Strong DOWN",
            confidencePercent = 79
        )
        assertTrue(SessionCoordinator.completeWithSignal(scan2, downResult))
        assertEquals(OverlayScanState.SIGNAL_DOWN, SessionCoordinator.overlayState.value)
        assertEquals(SignalDirection.SELL_DOWN, SessionCoordinator.latestResult.value?.direction)

        // Stale collapse callback from scan 1 MUST NOT collapse scan 2
        assertFalse(SessionCoordinator.beginCollapsing(scan1))
        assertFalse(SessionCoordinator.finishCollapseToIdle(scan1))
        assertEquals(OverlayScanState.SIGNAL_DOWN, SessionCoordinator.overlayState.value)
        assertEquals(SignalDirection.SELL_DOWN, SessionCoordinator.latestResult.value?.direction)
    }
}
