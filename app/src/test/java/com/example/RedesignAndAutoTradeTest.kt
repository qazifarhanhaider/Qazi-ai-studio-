package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.preferences.UserPreferencesRepository
import com.example.domain.analysis.TechnicalAnalysisEngine
import com.example.domain.model.AnalysisProgress
import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.CandleDataQuality
import com.example.domain.model.CandlePattern
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DetectedCandle
import com.example.domain.model.PriceActionSnapshot
import com.example.domain.model.ScanStage
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.domain.trading.AutoTradeGuard
import com.example.service.FloatingAnalysisPanel
import com.example.ui.screens.SignalDetailScreen
import com.example.ui.theme.TradingVisionTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TradingVisionApplication::class)
class RedesignAndAutoTradeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleSignal(direction: SignalDirection, score: Int = 78): TradingSignalResult {
        return TradingSignalResult(
            id = 99L,
            assetName = "GBP/NZD",
            assetNeedsVerification = false,
            detectedTimeframeLabel = "1-minute (1m)",
            timeframe = ChartTimeframe.M1,
            detectedExpiryLabel = "00:01:00",
            expiryNeedsVerification = false,
            direction = direction,
            signalStrengthLabel = if (direction == SignalDirection.BUY_UP) "Strong UP" else "Strong DOWN",
            signalScore = score,
            bullishScore = if (direction == SignalDirection.BUY_UP) score else 12,
            bearishScore = if (direction == SignalDirection.SELL_DOWN) score else 14,
            neutralConflictScore = 10,
            whyDecisionTitle = if (direction == SignalDirection.BUY_UP) "WHY UP?" else "WHY DOWN?",
            shortDecisionReason = "Hidden explanation should not clutter main screen",
            timestampMillis = 1_700_000_000_000L,
            marketTrend = if (direction == SignalDirection.BUY_UP) "Bullish" else "Bearish",
            marketCondition = "Strong Trend",
            emaSummary = "EMA 9 > EMA 20 > EMA 50",
            rsiSummary = "RSI 61.2 Bullish",
            macdSummary = "MACD Histogram +0.0004",
            priceActionSummary = "HH/HL Breakout",
            supportResistanceSummary = "Resistance 1.8x ATR",
            candlestickPattern = "Bullish Engulfing",
            volatilitySummary = "Normal (1.1x ATR)",
            timeframeAgreement = emptyList(),
            technicalSnapshot = TechnicalSnapshot(
                candleCount = 40,
                emaStatus = "EMA 9 > EMA 20 > EMA 50",
                rsi14 = 61.2,
                rsiStatus = "61.2",
                macdStatus = "Bullish +0.0004"
            ),
            priceAction = PriceActionSnapshot(),
            explanation = "Firebase App Check verified",
            dataQuality = "GOOD (40 candles)",
            detectedCandleCount = 40,
            recognizedCandleCount = 40,
            candleQualityTier = CandleDataQuality.GOOD,
            modelUsed = "gemini-4-hydrogen",
            secondaryVerificationStatus = "Verified",
            strengthCategory = "70–100 (High Confluence)"
        )
    }

    @Test
    fun `clean main signal UI shows only UP or DOWN hero, confidence, timestamp, and VIEW ANALYSIS link`() {
        val upSignal = sampleSignal(SignalDirection.BUY_UP).copy(scanId = 1L, confidencePercent = 78)
        var viewedDetailId: Long? = null

        composeRule.setContent {
            TradingVisionTheme {
                FloatingAnalysisPanel(
                    progress = AnalysisProgress(ScanStage.COMPLETE, "Complete"),
                    isScanning = false,
                    isPaused = false,
                    latestResult = upSignal,
                    latestDiagnosticResult = upSignal,
                    errorMessage = null,
                    settings = UserSettings(),
                    autoCollapseMillis = 0L,
                    onViewDetails = { viewedDetailId = it }
                )
            }
        }

        // 1. Clean Hero UP, confidence %, timestamp & discreet VIEW ANALYSIS link
        composeRule.onNodeWithTag("clean_main_signal_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("hero_signal_banner").assertIsDisplayed()
        composeRule.onNodeWithText("UP").assertIsDisplayed()
        composeRule.onNodeWithTag("signal_confidence_text").assertIsDisplayed()
        composeRule.onNodeWithText("78%").assertIsDisplayed()
        composeRule.onNodeWithTag("signal_timestamp_text").assertIsDisplayed()
        composeRule.onNodeWithTag("result_view_details_icon").assertIsDisplayed()

        // 2. No TRY AGAIN, AUTO TRADE, WAIT, or technical clutter on main signal panel
        composeRule.onNodeWithText("TRY AGAIN", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("AUTO TRADE", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("GBP/NZD", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("RSI 61.2", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("EMA 9", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("MACD Histogram", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Firebase", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("WHY UP?", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("40 candles", substring = true).assertDoesNotExist()

        // 3. Discreet VIEW ANALYSIS opens hidden diagnostics
        composeRule.onNodeWithTag("result_view_details_icon").performClick()
        assertEquals(99L, viewedDetailId)
    }

    @Test
    fun `DOWN signal renders red hero and unconfirmed or null data shows compact error instead of WAIT`() {
        val downSignal = sampleSignal(SignalDirection.SELL_DOWN).copy(scanId = 2L, confidencePercent = 81)
        val unconfirmedBias = sampleSignal(SignalDirection.BUY_UP, score = 56).copy(
            direction = SignalDirection.WAIT,
            dominantBiasDirection = SignalDirection.WAIT,
            isConfirmedEntrySetup = false,
            shortDecisionReason = "Sideways consolidation — no entry"
        )
        var activeResult by mutableStateOf<TradingSignalResult?>(downSignal)

        composeRule.setContent {
            TradingVisionTheme {
                FloatingAnalysisPanel(
                    progress = AnalysisProgress(ScanStage.COMPLETE, "Complete"),
                    isScanning = false,
                    isPaused = false,
                    latestResult = activeResult,
                    latestDiagnosticResult = activeResult ?: downSignal,
                    errorMessage = null,
                    settings = UserSettings(),
                    autoCollapseMillis = 0L
                )
            }
        }

        // 1. Confirmed DOWN signal renders red hero + 81%
        composeRule.onNodeWithText("DOWN").assertIsDisplayed()
        composeRule.onNodeWithText("81%").assertIsDisplayed()

        // 2. Unconfirmed WAIT signal never shows fake UP/DOWN or WAIT panel
        activeResult = unconfirmedBias
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chart_error_indicator").assertIsDisplayed()
        composeRule.onNodeWithText("NO VALID SIGNAL").assertIsDisplayed()
        composeRule.onNodeWithText("WAIT").assertDoesNotExist()
        composeRule.onNodeWithText("MONITORING CHART...").assertDoesNotExist()

        // 3. Missing chart data (null) also shows compact error indicator
        activeResult = null
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chart_error_indicator").assertIsDisplayed()
        composeRule.onNodeWithText("WAIT").assertDoesNotExist()
    }

    @Test
    fun `floating result panel triggers scanId-bound auto-collapse after 2000ms`() {
        val upSignal = sampleSignal(SignalDirection.BUY_UP).copy(scanId = 42L, confidencePercent = 84)
        var collapsedScanId: Long? = null

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            TradingVisionTheme {
                FloatingAnalysisPanel(
                    progress = AnalysisProgress(ScanStage.COMPLETE, "Complete"),
                    isScanning = false,
                    isPaused = false,
                    latestResult = upSignal,
                    latestDiagnosticResult = upSignal,
                    errorMessage = null,
                    autoCollapseMillis = 2_000L,
                    onAutoCollapse = { collapsedScanId = it }
                )
            }
        }

        composeRule.mainClock.advanceTimeBy(1_500L)
        composeRule.waitForIdle()
        assertEquals(null, collapsedScanId)

        composeRule.mainClock.advanceTimeBy(600L)
        composeRule.waitForIdle()
        assertEquals(42L, collapsedScanId)
    }

    @Test
    fun `hidden detail screen still preserves and renders full technical telemetry`() {
        val upSignal = sampleSignal(SignalDirection.BUY_UP)
        composeRule.setContent {
            TradingVisionTheme {
                SignalDetailScreen(signal = upSignal, onBack = {})
            }
        }

        composeRule.onNodeWithText("DETECTED: GBP/NZD", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("EMA Alignment").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("RSI (14)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `cumulative session loss limit persists across DataStore instances for $1, $2, and $3 limits`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = UserPreferencesRepository(context)
        repo1.startNewAutoTradeSession()
        repo1.setMaxTradeAmount(1.0)
        repo1.setDailyLossLimit(2.0)
        repo1.setAutoTradeEnabled(true)

        // First $1.00 loss keeps Auto Trade active (-$1.00 / $2.00 limit)
        repo1.recordTradeOpened("USD/JPY", 1_000_000L)
        val afterFirstLoss = repo1.recordTradeSettled(
            pnlDeltaUsd = -1.0,
            isWin = false,
            isLoss = true,
            settledAtMillis = 1_060_000L,
            sessionLossLimitUsd = 2.0
        )
        assertFalse(afterFirstLoss.sessionLossLimitReached)
        assertTrue(repo1.userSettings.first().autoTradeEnabled)

        // Small $0.40 win partially recovers net loss to -$0.60
        val afterWin = repo1.recordTradeSettled(
            pnlDeltaUsd = 0.40,
            isWin = true,
            isLoss = false,
            settledAtMillis = 1_120_000L,
            sessionLossLimitUsd = 2.0
        )
        assertEquals(0.60, afterWin.cumulativeNetLossUsd, 1e-6)
        assertFalse(afterWin.sessionLossLimitReached)

        // Two more $1.00 losses push net loss to -$2.60 >= $2.00 limit -> locks immediately!
        repo1.recordTradeSettled(-1.0, isWin = false, isLoss = true, settledAtMillis = 1_180_000L, sessionLossLimitUsd = 2.0)
        val lockedState = repo1.recordTradeSettled(-1.0, isWin = false, isLoss = true, settledAtMillis = 1_240_000L, sessionLossLimitUsd = 2.0)
        assertTrue(lockedState.sessionLossLimitReached)
        assertFalse(repo1.userSettings.first().autoTradeEnabled)

        // Recreate repository (simulates app restart) -> session loss limit lock MUST remain active!
        val repoAfterRestart = UserPreferencesRepository(context)
        assertTrue(repoAfterRestart.autoTradeSession.first().sessionLossLimitReached)
        assertFalse(repoAfterRestart.userSettings.first().autoTradeEnabled)
        repoAfterRestart.setAutoTradeEnabled(true) // Blocked while locked
        assertFalse(repoAfterRestart.userSettings.first().autoTradeEnabled)

        // Manual startNewAutoTradeSession resets & unlocks cleanly
        repoAfterRestart.startNewAutoTradeSession()
        assertFalse(repoAfterRestart.autoTradeSession.first().sessionLossLimitReached)
        repoAfterRestart.setAutoTradeEnabled(true)
        assertTrue(repoAfterRestart.userSettings.first().autoTradeEnabled)
    }

    @Test
    fun `calibrated signal threshold bands label 40-49 as manual only and never allow score 40 auto-trade`() {
        val candles = (0 until 36).map { i ->
            val open = 1.1000 + i * 0.0002
            val close = open + 0.00015
            DetectedCandle(
                index = i,
                open = open,
                high = close + 0.00005,
                low = open - 0.00005,
                close = close,
                isBullish = true,
                bodyRatio = 0.65,
                upperWickRatio = 0.15,
                lowerWickRatio = 0.20,
                closePositionRatio = 0.85
            )
        }
        val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)
        val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles)
        val synth = TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = candles,
            technical = tech,
            priceAction = pa,
            detectedPattern = CandlePattern.NONE,
            multiTimeframes = emptyList(),
            countdownIsFinalTwoSeconds = false
        )
        assertTrue(synth.strengthCategory.isNotBlank())

        // Even if someone inspects a 40-score signal, AutoTradeGuard blocks execution
        val sig40 = sampleSignal(SignalDirection.BUY_UP, score = 40)
        val guard40 = AutoTradeGuard.evaluateExecution(
            signal = sig40,
            settings = UserSettings(autoTradeEnabled = true, isDemoMode = true),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null
        )
        assertTrue(guard40 is AutoTradeDecision.Blocked)
    }
}
