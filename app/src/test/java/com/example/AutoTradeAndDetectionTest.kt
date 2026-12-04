package com.example

import com.example.domain.analysis.ChartOcrAnalyzer
import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.CandleDataQuality
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.PriceActionSnapshot
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.domain.trading.AutoTradeGuard
import com.example.domain.trading.DemoTradeManager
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
    fun `auto trade guard defaults off and enforces demo vs real safety, score at least 65, session loss limits, and cooldowns`() {
        val now = 1_000_000L
        val validSignal = TradingSignalResult(
            id = 1L,
            assetName = "USD/JPY",
            assetNeedsVerification = false,
            detectedTimeframeLabel = "1-minute (1m)",
            timeframe = ChartTimeframe.M1,
            detectedExpiryLabel = "1m",
            direction = SignalDirection.BUY_UP,
            signalScore = 78,
            candleQualityTier = CandleDataQuality.GOOD,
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
            entryPrice = 152.10,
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

        // 2. Demo Mode ON + valid >=65 signal -> ReadyForDemoExecution with fixed $1 stake (NO Martingale)
        val demoReady = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(autoTradeEnabled = true, isDemoMode = true),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(demoReady is AutoTradeDecision.ReadyForDemoExecution)
        assertEquals(1.0, (demoReady as AutoTradeDecision.ReadyForDemoExecution).logItem.amountUsd, 1e-6)

        // 3. Score 40 must NEVER trigger automated trading even in Demo Mode
        val score40Blocked = AutoTradeGuard.evaluateExecution(
            signal = validSignal.copy(signalScore = 40),
            settings = UserSettings(autoTradeEnabled = true, isDemoMode = true, minAutoTradeSignalStrength = 60),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(score40Blocked is AutoTradeDecision.Blocked)

        // 4. Real Money without explicit confirmation -> Blocked
        val unconfirmedRealBlocked = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(autoTradeEnabled = true, isDemoMode = false, realMoneyConfirmed = false),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(unconfirmedRealBlocked is AutoTradeDecision.Blocked)

        // 5. Real Money confirmed without authorized broker API -> ManualConfirmationRequired (never fake auto fill)
        val realManualConfirm = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(
                autoTradeEnabled = true,
                isDemoMode = false,
                realMoneyConfirmed = true,
                authorizedBrokerConnected = false
            ),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(realManualConfirm is AutoTradeDecision.ManualConfirmationRequired)

        // 6. Connected broker + UNKNOWN ASSET blocks execution
        val unknownAssetDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal.copy(assetName = "UNKNOWN ASSET", assetNeedsVerification = true),
            settings = UserSettings(
                autoTradeEnabled = true,
                isDemoMode = false,
                realMoneyConfirmed = true,
                authorizedBrokerConnected = true
            ),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(unknownAssetDecision is AutoTradeDecision.Blocked)

        // 7. Connected broker + UNKNOWN EXPIRY blocks execution
        val unknownExpiryDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal.copy(detectedExpiryLabel = "UNKNOWN EXPIRY"),
            settings = UserSettings(
                autoTradeEnabled = true,
                isDemoMode = false,
                realMoneyConfirmed = true,
                authorizedBrokerConnected = true
            ),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(unknownExpiryDecision is AutoTradeDecision.Blocked)

        // 8. Cumulative Session Loss Limit ($2) reached blocks execution & triggers lock
        val lossLimitDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(autoTradeEnabled = true, isDemoMode = true, dailyLossLimitUsd = 2.0),
            todayLossUsd = 2.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = now
        )
        assertTrue(lossLimitDecision is AutoTradeDecision.Blocked)
        assertTrue((lossLimitDecision as AutoTradeDecision.Blocked).triggersSessionLossLock)

        // 9. Duplicate within 45s blocks execution
        val duplicateDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(autoTradeEnabled = true, isDemoMode = true),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = now - 10_000L,
            lastOrderAsset = "USD/JPY",
            nowMillis = now
        )
        assertTrue(duplicateDecision is AutoTradeDecision.Blocked)

        // 10. Post-loss cooldown & consecutive loss cap enforced
        val cooldownBlocked = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(autoTradeEnabled = true, isDemoMode = true, lossCooldownSeconds = 90),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = now - 60_000L,
            lastOrderAsset = "EUR/USD",
            nowMillis = now,
            sessionState = AutoTradeSessionState(consecutiveLosses = 1, lastLossTimestampMillis = now - 15_000L)
        )
        assertTrue(cooldownBlocked is AutoTradeDecision.Blocked)

        // 11. Authorized broker connected + real mode confirmed + all checks valid -> ReadyForAuthorizedBroker
        val readyDecision = AutoTradeGuard.evaluateExecution(
            signal = validSignal,
            settings = UserSettings(
                autoTradeEnabled = true,
                isDemoMode = false,
                realMoneyConfirmed = true,
                authorizedBrokerConnected = true
            ),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = now - 60_000L,
            lastOrderAsset = "USD/JPY",
            nowMillis = now
        )
        assertTrue(readyDecision is AutoTradeDecision.ReadyForAuthorizedBroker)
    }

    @Test
    fun `demo trade manager parses expiries, requires verified payout or settlement, and never assumes 0_82`() {
        assertEquals(30_000L, DemoTradeManager.parseExpiryDurationMillis("30s"))
        assertEquals(60_000L, DemoTradeManager.parseExpiryDurationMillis("00:01:00"))
        assertEquals(300_000L, DemoTradeManager.parseExpiryDurationMillis("5m"))

        val signal = TradingSignalResult(
            id = 42L,
            assetName = "EUR/USD",
            detectedTimeframeLabel = "1m",
            timeframe = ChartTimeframe.M1,
            detectedExpiryLabel = "1m",
            direction = SignalDirection.BUY_UP,
            signalScore = 76,
            timestampMillis = 1_000_000L,
            marketTrend = "Bullish",
            marketCondition = "Trending",
            emaSummary = "Bullish",
            rsiSummary = "60",
            macdSummary = "Bullish",
            priceActionSummary = "Momentum",
            candlestickPattern = "None",
            timeframeAgreement = emptyList(),
            technicalSnapshot = TechnicalSnapshot(candleCount = 36),
            priceAction = PriceActionSnapshot(),
            explanation = "Test",
            dataQuality = "GOOD",
            entryPrice = 1.1000,
            modelUsed = "Local",
            secondaryVerificationStatus = "Complete"
        )
        val unverifiedTrade = DemoTradeManager.createPendingDemoTrade(signal, amountUsd = 1.0, openedAtMillis = 1_000_000L)

        // 1. WIN without verified payout rate from supported source MUST NOT assume 0.82 -> RESULT NOT VERIFIED ($0.00)
        val unverifiedWin = DemoTradeManager.settleDemoTrade(unverifiedTrade, exitPrice = 1.1010)
        assertEquals("RESULT NOT VERIFIED", unverifiedWin.outcome)
        assertEquals(0.0, unverifiedWin.pnlDeltaUsd, 1e-6)
        assertTrue(!unverifiedWin.verified)

        // 2. Missing exit price -> RESULT NOT VERIFIED ($0.00)
        val missingExit = DemoTradeManager.settleDemoTrade(unverifiedTrade, exitPrice = null)
        assertEquals("RESULT NOT VERIFIED", missingExit.outcome)
        assertEquals(0.0, missingExit.pnlDeltaUsd, 1e-6)
        assertTrue(!missingExit.verified)

        // 3. Verified payout from supported source (e.g. 85%) -> exact verified WIN profit
        val verifiedTrade = DemoTradeManager.createPendingDemoTrade(
            signal.copy(verifiedPayoutRate = 0.85),
            amountUsd = 1.0,
            openedAtMillis = 1_000_000L
        )
        val win = DemoTradeManager.settleDemoTrade(verifiedTrade, exitPrice = 1.1010)
        assertEquals("WIN", win.outcome)
        assertEquals(0.85, win.pnlDeltaUsd, 1e-6)
        assertTrue(win.isWin)
        assertTrue(win.verified)

        // 4. Explicit source-verified settlement P/L overrides calculation cleanly
        val directSettled = DemoTradeManager.settleDemoTrade(
            unverifiedTrade,
            exitPrice = 1.1010,
            sourceVerifiedPnlUsd = 0.90
        )
        assertEquals("WIN", directSettled.outcome)
        assertEquals(0.90, directSettled.pnlDeltaUsd, 1e-6)
        assertTrue(directSettled.verified)

        // 5. Verified exit below entry -> LOSS (-$1.00)
        val loss = DemoTradeManager.settleDemoTrade(verifiedTrade, exitPrice = 1.0990)
        assertEquals("LOSS", loss.outcome)
        assertEquals(-1.0, loss.pnlDeltaUsd, 1e-6)
        assertTrue(loss.isLoss)
        assertTrue(loss.verified)
    }
}
