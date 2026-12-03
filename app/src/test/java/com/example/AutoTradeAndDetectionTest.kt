package com.example

import com.example.domain.analysis.ChartOcrAnalyzer
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.PriceActionSnapshot
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.domain.trading.AutoTradeGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoTradeAndDetectionTest {

    private val ocr = ChartOcrAnalyzer()

    @Test
    fun `ocr parses slash and compact currency pairs without guessing`() {
        assertEquals("USD/JPY", ocr.parseAssetPair("USD/JPY 1m"))
        assertEquals("USD/INR (OTC)", ocr.parseAssetPair("USD/INR (OTC) 84%"))
        assertEquals("USD/PKR (OTC)", ocr.parseAssetPair("USD PKR OTC 92%"))
        assertEquals("EUR/USD", ocr.parseAssetPair("EURUSD M5"))
        assertNull(ocr.parseAssetPair("RANDOM HEADER TEXT"))
    }

    @Test
    fun `ocr separates chart timeframe from expiry duration`() {
        val tf = ocr.parseTimeframe("Chart: 5m")
        assertEquals(ChartTimeframe.M5, tf?.first)
        assertEquals(ChartTimeframe.M1, ocr.parseTimeframe("1mv")?.first)
        assertEquals("1m", ocr.parseExpiryFromLine("Expiry: 1m"))
        assertEquals("00:45", ocr.parseExpiryFromLine("Duration 00:45"))

        val (_, extractedTf) = ocr.extractTimeframeFromLines(
            headerLines = listOf("Time", "00:05:00", "EUR/USD"),
            bottomLines = listOf("Timeframe", "1m"),
            otherLines = emptyList()
        )
        val extractedExpiry = ocr.extractExpiryFromLines(
            orderPanelLines = listOf("Time", "00:05:00"),
            fallbackLines = listOf("Timeframe", "1m")
        )
        assertEquals("1m", extractedTf)
        assertEquals("00:05:00", extractedExpiry)
    }

    @Test
    fun `auto trade guard defaults off and enforces broker, asset, expiry, loss limit and duplicate checks`() {
        val now = 1_000_000L
        val validSignal = TradingSignalResult(
            id = 1L,
            assetName = "USD/JPY",
            assetNeedsVerification = false,
            detectedTimeframeLabel = "1-minute (1m)",
            timeframe = ChartTimeframe.M1,
            detectedExpiryLabel = "1m",
            direction = SignalDirection.BUY_UP,
            timestampMillis = now,
            marketTrend = "Bullish",
            marketCondition = "Strong Trend",
            emaSummary = "Bullish",
            rsiSummary = "Verified",
            macdSummary = "Verified",
            priceActionSummary = "Confirmed",
            candlestickPattern = "Bullish Engulfing",
            timeframeAgreement = emptyList(),
            technicalSnapshot = TechnicalSnapshot(candleCount = 40),
            priceAction = PriceActionSnapshot(),
            explanation = "Strong confluence",
            dataQuality = "Verified",
            modelUsed = "gemini-4-hydrogen",
            secondaryVerificationStatus = "Verified"
        )

        // 1. Default OFF blocks execution
        val defaultDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(defaultDecision is AutoTradeDecision.Blocked)

        // 2. Enabled without authorized broker blocks execution
        val noBrokerDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(autoTradeEnabled = true, authorizedBrokerConnected = false),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(noBrokerDecision is AutoTradeDecision.Blocked)

        // 3. Connected broker + UNKNOWN ASSET blocks execution
        val unknownAssetDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal.copy(assetName = "UNKNOWN ASSET", assetNeedsVerification = true),
            settings = UserSettings(autoTradeEnabled = true, authorizedBrokerConnected = true),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(unknownAssetDecision is AutoTradeDecision.Blocked)

        // 4. Connected broker + UNKNOWN EXPIRY blocks execution
        val unknownExpiryDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal.copy(detectedExpiryLabel = "UNKNOWN EXPIRY"),
            settings = UserSettings(autoTradeEnabled = true, authorizedBrokerConnected = true),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(unknownExpiryDecision is AutoTradeDecision.Blocked)

        // 5. Daily loss limit reached blocks execution
        val lossLimitDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(autoTradeEnabled = true, authorizedBrokerConnected = true, dailyLossLimitUsd = 50.0),
            todayLossUsd = 50.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(lossLimitDecision is AutoTradeDecision.Blocked)

        // 6. Duplicate within 45s blocks execution
        val duplicateDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(autoTradeEnabled = true, authorizedBrokerConnected = true),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = now - 10_000L,
            lastOrderAsset = "USD/JPY",
            nowMillis = now
        )
        assertTrue(duplicateDecision is AutoTradeDecision.Blocked)

        // 7. All checks satisfied -> ReadyForAuthorizedBroker
        val readyDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(autoTradeEnabled = true, authorizedBrokerConnected = true),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = now - 60_000L,
            lastOrderAsset = "USD/JPY",
            nowMillis = now
        )
        assertTrue(readyDecision is AutoTradeDecision.ReadyForAuthorizedBroker)
    }
}
