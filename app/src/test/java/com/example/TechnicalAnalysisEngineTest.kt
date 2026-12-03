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
        assertTrue(snap.rsiStatus.startsWith("Insufficient"))
        assertTrue(snap.macdStatus.startsWith("Insufficient"))
        assertTrue(snap.ema200Status.startsWith("Insufficient"))
    }

    @Test
    fun `30 candles yields available EMA9 EMA20 RSI BB ATR while MACD and EMA200 report insufficient`() {
        val candles30 = makeTrendCandles(30, step = 0.0004)
        val snap = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles30)

        assertNotNull(snap.ema9)
        assertNotNull(snap.ema20)
        assertNull(snap.ema50)
        assertNull(snap.ema200)
        assertNotNull(snap.rsi14)
        assertNull(snap.macdLine)
        assertNotNull(snap.bollingerUpper)
        assertNotNull(snap.atr14)
        assertTrue(snap.rsiStatus.startsWith("Available — 30 candles"))
        assertTrue(snap.macdStatus.startsWith("Insufficient — 30 candles"))
        assertTrue(snap.ema200Status.contains("30/200"))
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
    fun `local fallback synthesis returns NO_TRADE under 6 candles, WAIT under 15, and BUY_UP on aligned uptrend`() {
        val fewCandles = makeTrendCandles(4)
        val snapFew = TechnicalAnalysisEngine.buildTechnicalSnapshot(fewCandles)
        val paFew = TechnicalAnalysisEngine.buildPriceActionSnapshot(fewCandles)
        val resFew = TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = fewCandles,
            technical = snapFew,
            priceAction = paFew,
            detectedPattern = CandlePattern.NONE,
            multiTimeframes = emptyList(),
            countdownIsFinalTwoSeconds = false
        )
        assertEquals(com.example.domain.model.SignalDirection.NO_TRADE, resFew.direction)

        val tenCandles = makeTrendCandles(10)
        val snapTen = TechnicalAnalysisEngine.buildTechnicalSnapshot(tenCandles)
        val paTen = TechnicalAnalysisEngine.buildPriceActionSnapshot(tenCandles)
        val resTen = TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = tenCandles,
            technical = snapTen,
            priceAction = paTen,
            detectedPattern = CandlePattern.NONE,
            multiTimeframes = emptyList(),
            countdownIsFinalTwoSeconds = false
        )
        assertEquals(com.example.domain.model.SignalDirection.WAIT, resTen.direction)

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
