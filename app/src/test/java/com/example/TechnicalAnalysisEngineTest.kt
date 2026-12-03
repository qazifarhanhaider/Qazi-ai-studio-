package com.example

import com.example.domain.analysis.TechnicalAnalysisEngine
import com.example.domain.model.CandlePattern
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DetectedCandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TechnicalAnalysisEngineTest {

    private fun makeTrendCandles(count: Int, step: Double = 0.0005): List<DetectedCandle> {
        var price = 1.0800
        return (0 until count).map { idx ->
            val open = price
            val close = price + step
            val high = maxOf(open, close) + 0.0002
            val low = minOf(open, close) - 0.0002
            price = close
            DetectedCandle(
                index = idx,
                open = open,
                high = high,
                low = low,
                close = close,
                isBullish = close >= open,
                bodyRatio = 0.6,
                upperWickRatio = 0.2,
                lowerWickRatio = 0.2,
                closePositionRatio = 0.8
            )
        }
    }

    @Test
    fun `indicators return null when insufficient candles exist`() {
        val fewCandles = makeTrendCandles(8)
        val snap = TechnicalAnalysisEngine.buildTechnicalSnapshot(fewCandles)

        assertNull(snap.ema9)
        assertNull(snap.ema20)
        assertNull(snap.ema50)
        assertNull(snap.ema200)
        assertNull(snap.rsi14)
        assertNull(snap.macdLine)
        assertNull(snap.bollingerUpper)
        assertNull(snap.atr14)
        assertNull(snap.stochRsiK)
        assertTrue(snap.rsiStatus.startsWith("Unavailable"))
        assertTrue(snap.macdStatus.startsWith("Unavailable"))
    }

    @Test
    fun `verified indicators compute properly with 40 candles while ema200 stays null`() {
        val candles = makeTrendCandles(40, step = 0.0004)
        val snap = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)

        assertNotNull(snap.ema9)
        assertNotNull(snap.ema20)
        assertNull(snap.ema50)
        assertNull(snap.ema200)
        assertNotNull(snap.rsi14)
        assertTrue(snap.rsi14!! > 60.0)
        assertNotNull(snap.macdLine)
        assertNotNull(snap.bollingerUpper)
        assertNotNull(snap.atr14)
        assertNotNull(snap.stochRsiK)
        assertTrue(snap.emaStatus.startsWith("Bullish"))
    }

    @Test
    fun `detects bullish engulfing and hammer candlestick patterns`() {
        val bearish = DetectedCandle(0, 1.10, 1.11, 1.08, 1.09, false, 0.33, 0.33, 0.34, 0.33)
        val engulfing = DetectedCandle(1, 1.085, 1.12, 1.08, 1.115, true, 0.75, 0.125, 0.125, 0.875)
        assertEquals(CandlePattern.BULLISH_ENGULFING, TechnicalAnalysisEngine.detectCandlePattern(listOf(bearish, engulfing)))

        val hammer = DetectedCandle(0, 1.095, 1.101, 1.060, 1.100, true, 0.15, 0.03, 0.82, 0.95)
        assertEquals(CandlePattern.HAMMER, TechnicalAnalysisEngine.detectCandlePattern(listOf(hammer)))
    }

    @Test
    fun `multi timeframe marks sub timeframes and insufficient higher timeframes unavailable`() {
        val candles = makeTrendCandles(16)
        val mtf = TechnicalAnalysisEngine.evaluateMultiTimeframes(candles, ChartTimeframe.M1)

        val s15 = mtf.first { it.timeframe == ChartTimeframe.S15 }
        val m1 = mtf.first { it.timeframe == ChartTimeframe.M1 }
        val m5 = mtf.first { it.timeframe == ChartTimeframe.M5 }
        val h1 = mtf.first { it.timeframe == ChartTimeframe.H1 }

        assertFalse(s15.available)
        assertEquals("Unavailable", s15.bias)
        assertTrue(m1.available)
        assertFalse(m5.available) // 16 * 1m < 20 (needs 4 * 5m = 20)
        assertFalse(h1.available)
    }

    @Test
    fun `local fallback synthesis returns NO_TRADE under 3 candles, WAIT under 12, and BUY_UP on aligned uptrend`() {
        val twoCandles = makeTrendCandles(2)
        val snapTwo = TechnicalAnalysisEngine.buildTechnicalSnapshot(twoCandles)
        val paTwo = TechnicalAnalysisEngine.buildPriceActionSnapshot(twoCandles)
        val resTwo = TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = twoCandles,
            technical = snapTwo,
            priceAction = paTwo,
            detectedPattern = CandlePattern.NONE,
            multiTimeframes = emptyList(),
            countdownIsFinalTwoSeconds = false
        )
        assertEquals(com.example.domain.model.SignalDirection.NO_TRADE, resTwo.direction)

        val eightCandles = makeTrendCandles(8)
        val snapEight = TechnicalAnalysisEngine.buildTechnicalSnapshot(eightCandles)
        val paEight = TechnicalAnalysisEngine.buildPriceActionSnapshot(eightCandles)
        val resEight = TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = eightCandles,
            technical = snapEight,
            priceAction = paEight,
            detectedPattern = CandlePattern.NONE,
            multiTimeframes = emptyList(),
            countdownIsFinalTwoSeconds = false
        )
        assertEquals(com.example.domain.model.SignalDirection.WAIT, resEight.direction)

        val bullCandles = makeTrendCandles(40, step = 0.0004)
        val snapBull = TechnicalAnalysisEngine.buildTechnicalSnapshot(bullCandles)
        val paBull = TechnicalAnalysisEngine.buildPriceActionSnapshot(bullCandles)
        val mtfBull = TechnicalAnalysisEngine.evaluateMultiTimeframes(bullCandles, ChartTimeframe.M1)
        val resBull = TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = bullCandles,
            technical = snapBull,
            priceAction = paBull,
            detectedPattern = CandlePattern.BULLISH_ENGULFING,
            multiTimeframes = mtfBull,
            countdownIsFinalTwoSeconds = false
        )
        assertEquals(com.example.domain.model.SignalDirection.BUY_UP, resBull.direction)
        assertEquals("Bullish", resBull.marketDirection)
    }
}
