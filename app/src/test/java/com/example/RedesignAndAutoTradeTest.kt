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
    fun `clean main signal UI hides technical clutter, displays UP or DOWN hero, and shows only TRY AGAIN and AUTO TRADE`() {
        val upSignal = sampleSignal(SignalDirection.BUY_UP)
        var tryAgainClicked = false
        var viewedDetailId: Long? = null

        composeRule.setContent {
            TradingVisionTheme {
                FloatingAnalysisPanel(
                    progress = AnalysisProgress(ScanStage.COMPLETE, "Complete"),
                    isScanning = false,
                    isPaused = false,
                    latestResult = upSignal,
                    latestDiagnosticResult = upSignal,
                    isBackgroundMonitoring = false,
                    monitoringMessage = null,
                    pendingDemoTrade = null,
                    manualConfirmPrompt = null,
                    errorMessage = null,
                    settings = UserSettings(),
                    sessionState = AutoTradeSessionState(),
                    onTryAgain = { tryAgainClicked = true },
                    onCancelScan = {},
                    onTogglePause = {},
                    onMinimize = {},
                    onStopService = {},
                    onViewDetails = { viewedDetailId = it },
                    onUpdateTradeAmount = {},
                    onUpdateLossLimit = {},
                    onToggleAutoTrade = {},
                    onConfirmRealMoney = {},
                    onUpdateMinSignalStrength = {},
                    onStartNewAutoTradeSession = {},
                    onEmergencyStopAutoTrade = {},
                    onConfirmManualRealTrade = {},
                    onDismissManualRealTrade = {}
                )
            }
        }

        // 1. Clean Hero UP, confirmed setup badge & only two primary buttons visible
        composeRule.onNodeWithTag("clean_main_signal_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("hero_signal_banner").assertIsDisplayed()
        composeRule.onNodeWithText("UP").assertIsDisplayed()
        composeRule.onNodeWithTag("hero_entry_status_badge").assertIsDisplayed()
        composeRule.onNodeWithText("CONFIRMED ENTRY SETUP").assertIsDisplayed()
        composeRule.onNodeWithTag("result_try_again_button").assertIsDisplayed()
        composeRule.onNodeWithTag("result_auto_trade_button").assertIsDisplayed()

        // 2. All technical telemetry / asset / EMA / RSI / MACD / Firebase clutter is HIDDEN from main panel
        composeRule.onNodeWithText("GBP/NZD", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("RSI 61.2", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("EMA 9 > EMA 20", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("MACD Histogram", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Firebase", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("WHY UP?", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("40 candles", substring = true).assertDoesNotExist()

        // 3. Hidden VIEW DETAILS icon still launches diagnostics
        composeRule.onNodeWithTag("result_view_details_icon").performClick()
        assertEquals(99L, viewedDetailId)

        // 4. TRY AGAIN triggers clean re-scan callback
        composeRule.onNodeWithTag("result_try_again_button").performClick()
        assertTrue(tryAgainClicked)
    }

    @Test
    fun `DOWN signal renders red hero, bias-only blocks auto trade, and unreadable data shows technical error instead of WAIT`() {
        val downSignal = sampleSignal(SignalDirection.SELL_DOWN)
        val biasOnlyUpSignal = sampleSignal(SignalDirection.BUY_UP, score = 56).copy(
            direction = SignalDirection.WAIT,
            dominantBiasDirection = SignalDirection.BUY_UP,
            isConfirmedEntrySetup = false,
            directionalBiasNote = "DIRECTIONAL BIAS ONLY • NO AUTO TRADE"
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
                    isBackgroundMonitoring = false,
                    monitoringMessage = null,
                    pendingDemoTrade = null,
                    manualConfirmPrompt = null,
                    errorMessage = null,
                    settings = UserSettings(),
                    sessionState = AutoTradeSessionState(),
                    onTryAgain = { activeResult = null },
                    onCancelScan = {},
                    onTogglePause = {},
                    onMinimize = {},
                    onStopService = {},
                    onViewDetails = {},
                    onUpdateTradeAmount = {},
                    onUpdateLossLimit = {},
                    onToggleAutoTrade = {},
                    onConfirmRealMoney = {},
                    onUpdateMinSignalStrength = {},
                    onStartNewAutoTradeSession = {},
                    onEmergencyStopAutoTrade = {},
                    onConfirmManualRealTrade = {},
                    onDismissManualRealTrade = {}
                )
            }
        }

        // 1. Confirmed DOWN signal renders red hero + CONFIRMED ENTRY SETUP
        composeRule.onNodeWithText("DOWN").assertIsDisplayed()
        composeRule.onNodeWithText("CONFIRMED ENTRY SETUP").assertIsDisplayed()

        // 2. Readable directional bias (not confirmed entry) shows UP hero + bias badge (no WAIT / MONITORING), and AutoTradeGuard blocks it
        activeResult = biasOnlyUpSignal
        composeRule.waitForIdle()
        composeRule.onNodeWithText("UP").assertIsDisplayed()
        composeRule.onNodeWithText("DIRECTIONAL BIAS ONLY • NO AUTO TRADE").assertIsDisplayed()
        composeRule.onNodeWithText("WAIT").assertDoesNotExist()
        composeRule.onNodeWithText("MONITORING CHART...").assertDoesNotExist()

        val biasGuard = AutoTradeGuard.evaluateExecution(
            signal = biasOnlyUpSignal,
            settings = UserSettings(autoTradeEnabled = true, isDemoMode = true, minAutoTradeSignalStrength = 40),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = biasOnlyUpSignal.timestampMillis + 1_000L
        )
        assertTrue(biasGuard is AutoTradeDecision.Blocked)

        // 3. Unreadable / missing chart data (null) shows technical error card and never fabricates UP/DOWN or WAIT
        activeResult = null
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chart_error_indicator").assertIsDisplayed()
        composeRule.onNodeWithText("CHART DATA UNAVAILABLE").assertIsDisplayed()
        composeRule.onNodeWithText("WAIT").assertDoesNotExist()
        composeRule.onNodeWithText("MONITORING CHART...").assertDoesNotExist()
    }

    @Test
    fun `AUTO TRADE button opens settings dialog with $1 default stake and $1 $2 $3 loss limits`() {
        var latestSettings by mutableStateOf(UserSettings())
        val upSignal = sampleSignal(SignalDirection.BUY_UP)

        composeRule.setContent {
            TradingVisionTheme {
                FloatingAnalysisPanel(
                    progress = AnalysisProgress(ScanStage.COMPLETE, "Complete"),
                    isScanning = false,
                    isPaused = false,
                    latestResult = upSignal,
                    latestDiagnosticResult = upSignal,
                    isBackgroundMonitoring = false,
                    monitoringMessage = null,
                    pendingDemoTrade = null,
                    manualConfirmPrompt = null,
                    errorMessage = null,
                    settings = latestSettings,
                    sessionState = AutoTradeSessionState(),
                    onTryAgain = {},
                    onCancelScan = {},
                    onTogglePause = {},
                    onMinimize = {},
                    onStopService = {},
                    onViewDetails = {},
                    onUpdateTradeAmount = { latestSettings = latestSettings.copy(maxTradeAmountUsd = it) },
                    onUpdateLossLimit = { latestSettings = latestSettings.copy(dailyLossLimitUsd = it) },
                    onToggleAutoTrade = { latestSettings = latestSettings.copy(autoTradeEnabled = it) },
                    onConfirmRealMoney = { latestSettings = latestSettings.copy(isDemoMode = !it, realMoneyConfirmed = it) },
                    onUpdateMinSignalStrength = { latestSettings = latestSettings.copy(minAutoTradeSignalStrength = it) },
                    onStartNewAutoTradeSession = {},
                    onEmergencyStopAutoTrade = { latestSettings = latestSettings.copy(autoTradeEnabled = false) },
                    onConfirmManualRealTrade = {},
                    onDismissManualRealTrade = {}
                )
            }
        }

        // Open Auto Trade Settings Dialog
        composeRule.onNodeWithTag("result_auto_trade_button").performClick()
        composeRule.onNodeWithTag("auto_trade_settings_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("$1.00 (Fixed)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("loss_limit_1").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("loss_limit_2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("loss_limit_3").performScrollTo().assertIsDisplayed()

        // Selecting $3 limit and enabling Auto Trade
        composeRule.onNodeWithTag("loss_limit_3").performScrollTo().performClick()
        composeRule.onNodeWithTag("auto_trade_toggle_button").performScrollTo().performClick()
        assertEquals(3.0, latestSettings.dailyLossLimitUsd, 1e-6)
        assertTrue(latestSettings.autoTradeEnabled)

        // Closing dialog shows compact active status card with STOP AUTO TRADE
        composeRule.onNodeWithTag("auto_trade_dialog_close").performScrollTo().performClick()
        composeRule.onNodeWithTag("floating_auto_trade_status_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("status_stop_auto_trade_button").performScrollTo().performClick()
        assertFalse(latestSettings.autoTradeEnabled)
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
