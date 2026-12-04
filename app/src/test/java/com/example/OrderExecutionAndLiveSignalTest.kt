package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.preferences.UserPreferencesRepository
import com.example.domain.analysis.ChartVisionProcessor
import com.example.domain.analysis.TechnicalAnalysisEngine
import com.example.domain.model.AnalysisProgress
import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.CandleDataQuality
import com.example.domain.model.CandlePattern
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DetectedCandle
import com.example.domain.model.OrderExecutionState
import com.example.domain.model.PriceActionSnapshot
import com.example.domain.model.ScanStage
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TradeExecutionRecord
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.domain.trading.AutoTradeGuard
import com.example.domain.trading.BrokerInteractionController
import com.example.domain.trading.DemoModeExecutionAdapter
import com.example.domain.trading.ExecutionAdapterResult
import com.example.domain.trading.LivePlatformExecutionAdapter
import com.example.domain.trading.OrderExecutionEngine
import com.example.domain.trading.OrderExecutionOutcome
import com.example.domain.trading.OrderExecutionRequest
import com.example.domain.trading.PlatformExecutionAdapter
import com.example.domain.trading.SettlementSourceResult
import com.example.service.FloatingAnalysisPanel
import com.example.ui.components.DemoChartBitmapGenerator
import com.example.ui.components.DemoScenario
import com.example.ui.theme.TradingVisionTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * End-to-end verification of all 10 required Demo Mode & Order Execution scenarios:
 * 1. UP signal generation (live bitmap candle extraction + TA engine)
 * 2. DOWN signal generation (live bitmap candle extraction + TA engine)
 * 3. Buy action & execution confirmation (SIGNAL_GENERATED -> TRADE_ACTIVE, "TRADE PLACED")
 * 4. Sell action & execution confirmation (SELL -> TRADE_ACTIVE, "TRADE PLACED")
 * 5. Failed order handling ("ORDER NOT EXECUTED" + failure reason + manual fallback)
 * 6. Duplicate-order prevention (active trade + same signalKey + 45s asset cooldown)
 * 7. Actual trade-result verification & RESULT NOT VERIFIED ($0.00, no assumed 0.82 payout)
 * 8. Session loss protection ($1, $2, $3 limits)
 * 9. Emergency stop (clears active trade & halts Auto Trade immediately)
 * 10. App restart & recovery (DataStore persistence & expired-trade safe $0.00 resolution)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TradingVisionApplication::class)
class OrderExecutionAndLiveSignalTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun testSignal(
        id: Long = 101L,
        asset: String = "USD/JPY",
        direction: SignalDirection = SignalDirection.BUY_UP,
        score: Int = 78,
        entryPrice: Double = 152.45,
        expiry: String = "1m",
        verifiedPayoutRate: Double? = 0.85,
        timestampMillis: Long = 2_000_000L
    ): TradingSignalResult = TradingSignalResult(
        id = id,
        assetName = asset,
        assetNeedsVerification = false,
        detectedTimeframeLabel = "1-minute (1m)",
        timeframe = ChartTimeframe.M1,
        detectedExpiryLabel = expiry,
        expiryNeedsVerification = false,
        direction = direction,
        signalStrengthLabel = if (direction == SignalDirection.BUY_UP) "Strong UP" else "Strong DOWN",
        signalScore = score,
        bullishScore = if (direction == SignalDirection.BUY_UP) score else 12,
        bearishScore = if (direction == SignalDirection.SELL_DOWN) score else 12,
        timestampMillis = timestampMillis,
        marketTrend = if (direction == SignalDirection.BUY_UP) "Bullish" else "Bearish",
        marketCondition = "Trending",
        emaSummary = "Aligned",
        rsiSummary = "Confirmed",
        macdSummary = "Confirmed",
        priceActionSummary = "Breakout",
        candlestickPattern = "Momentum",
        timeframeAgreement = emptyList(),
        technicalSnapshot = TechnicalSnapshot(candleCount = 40, ema9 = entryPrice),
        priceAction = PriceActionSnapshot(),
        explanation = "Signal engine test",
        dataQuality = "GOOD (40 candles)",
        detectedCandleCount = 40,
        recognizedCandleCount = 40,
        candleQualityTier = CandleDataQuality.GOOD,
        modelUsed = "Local + Vision",
        secondaryVerificationStatus = "Verified",
        entryPrice = entryPrice,
        verifiedPayoutRate = verifiedPayoutRate
    )

    private fun extractAndSynthesize(scenario: DemoScenario): TradingSignalResult {
        val rawCandles = DemoChartBitmapGenerator.generateSeries(scenario, count = 42)
        val bmp = DemoChartBitmapGenerator.renderChartBitmap(
            candles = rawCandles,
            asset = scenario.embeddedAsset,
            timeframe = scenario.embeddedTimeframe,
            expiryLabel = scenario.embeddedExpiry,
            countdownSeconds = 18,
            payoutPercent = scenario.embeddedPayoutPercent
        )
        val cv = ChartVisionProcessor.processBitmap(bmp)
        if (!bmp.isRecycled) bmp.recycle()

        val candles: List<DetectedCandle> = cv.candles
        val pattern = candles.lastOrNull()?.pattern ?: CandlePattern.NONE
        val tech = TechnicalAnalysisEngine.buildTechnicalSnapshot(candles)
        val pa = TechnicalAnalysisEngine.buildPriceActionSnapshot(candles)
        val synth = TechnicalAnalysisEngine.synthesizeLocalSignal(
            candles = candles,
            technical = tech,
            priceAction = pa,
            detectedPattern = pattern,
            multiTimeframes = emptyList(),
            countdownIsFinalTwoSeconds = false
        )
        return testSignal(
            asset = scenario.embeddedAsset,
            direction = synth.direction,
            score = synth.signalScore,
            entryPrice = rawCandles.last().close,
            expiry = scenario.embeddedExpiry ?: "1m",
            verifiedPayoutRate = scenario.embeddedPayoutPercent?.div(100.0)
        )
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `scenario 1 and 2 live bitmap pipeline generates non-stalling UP and DOWN signals`() {
        val upBitmap = DemoChartBitmapGenerator.renderChartBitmap(
            candles = DemoChartBitmapGenerator.generateSeries(DemoScenario.USD_JPY_BULLISH, 42),
            asset = DemoScenario.USD_JPY_BULLISH.embeddedAsset,
            timeframe = DemoScenario.USD_JPY_BULLISH.embeddedTimeframe,
            expiryLabel = DemoScenario.USD_JPY_BULLISH.embeddedExpiry,
            countdownSeconds = 18,
            payoutPercent = DemoScenario.USD_JPY_BULLISH.embeddedPayoutPercent
        )
        val cvUp = ChartVisionProcessor.processBitmap(upBitmap)
        upBitmap.recycle()
        assertTrue("Expected >= 20 extracted candles from UP bitmap, got ${cvUp.candles.size}", cvUp.candles.size >= 20)

        val upResult = extractAndSynthesize(DemoScenario.USD_JPY_BULLISH)
        assertEquals(SignalDirection.BUY_UP, upResult.direction)

        val downBitmap = DemoChartBitmapGenerator.renderChartBitmap(
            candles = DemoChartBitmapGenerator.generateSeries(DemoScenario.EUR_USD_BEARISH, 42),
            asset = DemoScenario.EUR_USD_BEARISH.embeddedAsset,
            timeframe = DemoScenario.EUR_USD_BEARISH.embeddedTimeframe,
            expiryLabel = DemoScenario.EUR_USD_BEARISH.embeddedExpiry,
            countdownSeconds = 22,
            payoutPercent = DemoScenario.EUR_USD_BEARISH.embeddedPayoutPercent
        )
        val cvDown = ChartVisionProcessor.processBitmap(downBitmap)
        downBitmap.recycle()
        assertTrue("Expected >= 20 extracted candles from DOWN bitmap, got ${cvDown.candles.size}", cvDown.candles.size >= 20)

        val downResult = extractAndSynthesize(DemoScenario.EUR_USD_BEARISH)
        assertEquals(SignalDirection.SELL_DOWN, downResult.direction)
    }

    @Test
    fun `scenario 3 and 4 UP maps to BUY and DOWN maps to SELL with confirmed TRADE PLACED state machine`() = runBlocking {
        val settings = UserSettings(autoTradeEnabled = true, isDemoMode = true, maxTradeAmountUsd = 1.0)
        val adapter = DemoModeExecutionAdapter(platformReady = true)

        val upOutcome = OrderExecutionEngine.executeValidatedSignal(
            signal = testSignal(
                id = 1L,
                asset = "USD/JPY",
                direction = SignalDirection.BUY_UP,
                verifiedPayoutRate = 0.85,
                timestampMillis = 5_000_000L
            ),
            settings = settings,
            sessionState = AutoTradeSessionState(),
            adapter = adapter,
            nowMillis = 5_000_000L
        )
        assertTrue(upOutcome is OrderExecutionOutcome.Executed)
        val upRec = (upOutcome as OrderExecutionOutcome.Executed).record
        assertEquals("BUY", upRec.mappedAction)
        assertEquals("TRADE PLACED", upRec.statusBanner)
        assertEquals(OrderExecutionState.TRADE_ACTIVE, upRec.state)
        assertEquals(
            listOf(
                OrderExecutionState.SIGNAL_GENERATED,
                OrderExecutionState.EXECUTION_REQUESTED,
                OrderExecutionState.EXECUTION_CONFIRMED,
                OrderExecutionState.TRADE_ACTIVE
            ),
            upRec.stateHistory
        )
        assertNotNull(upRec.confirmedEntryTimeMillis)
        assertEquals("1m", upRec.confirmedExpiryLabel)

        val downOutcome = OrderExecutionEngine.executeValidatedSignal(
            signal = testSignal(
                id = 2L,
                asset = "EUR/USD",
                direction = SignalDirection.SELL_DOWN,
                entryPrice = 1.0840,
                verifiedPayoutRate = 0.84,
                timestampMillis = 5_100_000L
            ),
            settings = settings,
            sessionState = AutoTradeSessionState(),
            adapter = adapter,
            nowMillis = 5_100_000L
        )
        assertTrue(downOutcome is OrderExecutionOutcome.Executed)
        val downRec = (downOutcome as OrderExecutionOutcome.Executed).record
        assertEquals("SELL", downRec.mappedAction)
        assertEquals("TRADE PLACED", downRec.statusBanner)
        assertEquals(OrderExecutionState.TRADE_ACTIVE, downRec.state)
        assertEquals(0.84, downRec.verifiedPayoutRate ?: 0.0, 1e-6)
    }

    @Test
    fun `scenario 5 failed order and unauthorized platform never fake TRADE PLACED and show ORDER NOT EXECUTED`() = runBlocking {
        val demoSettings = UserSettings(autoTradeEnabled = true, isDemoMode = true)
        val rejectedOutcome = OrderExecutionEngine.executeValidatedSignal(
            signal = testSignal(timestampMillis = 6_000_000L),
            settings = demoSettings,
            sessionState = AutoTradeSessionState(),
            adapter = DemoModeExecutionAdapter(platformReady = false, forceRejectionReason = "Broker feed offline"),
            nowMillis = 6_000_000L
        )
        assertTrue(rejectedOutcome is OrderExecutionOutcome.Rejected)
        val rejRec = (rejectedOutcome as OrderExecutionOutcome.Rejected).record
        assertEquals(OrderExecutionState.EXECUTION_REJECTED, rejRec.state)
        assertEquals("ORDER NOT EXECUTED", rejRec.statusBanner)
        assertTrue(rejRec.failureReason?.contains("Broker feed offline") == true)

        // Real mode without authorized API -> disables auto execution cleanly, rejects with manual fallback, NEVER claims TRADE PLACED
        val liveOutcome = OrderExecutionEngine.executeValidatedSignal(
            signal = testSignal(timestampMillis = 6_010_000L),
            settings = UserSettings(
                autoTradeEnabled = true,
                isDemoMode = false,
                realMoneyConfirmed = true,
                authorizedBrokerConnected = false
            ),
            sessionState = AutoTradeSessionState(),
            adapter = LivePlatformExecutionAdapter(authorizedBrokerApiClient = null),
            nowMillis = 6_010_000L
        )
        assertTrue(liveOutcome is OrderExecutionOutcome.Rejected)
        val liveRej = liveOutcome as OrderExecutionOutcome.Rejected
        assertEquals(OrderExecutionState.EXECUTION_REJECTED, liveRej.record.state)
        assertEquals("ORDER NOT EXECUTED", liveRej.record.statusBanner)
        assertTrue(liveRej.requiresManualFallback)
        assertNotNull(liveRej.manualPrompt)
    }

    @Test
    fun `scenario 6 duplicate order prevention strictly submits at most once across active, key, and 45s locks`() = runBlocking {
        var submitCount = 0
        val countingAdapter = object : PlatformExecutionAdapter {
            private val delegate = DemoModeExecutionAdapter(platformReady = true)
            override val isAutomatedExecutionPermitted: Boolean = true
            override val sourceName: String = "Counting Demo Adapter"
            override fun isPlatformReady(signal: TradingSignalResult, settings: UserSettings): Boolean = true
            override suspend fun submitOrder(request: OrderExecutionRequest): ExecutionAdapterResult {
                submitCount++
                return delegate.submitOrder(request)
            }
            override suspend fun verifyTradeResult(
                order: TradeExecutionRecord,
                latestObservedPrice: Double?,
                sourceVerifiedPnlUsd: Double?
            ): SettlementSourceResult = delegate.verifyTradeResult(order, latestObservedPrice, sourceVerifiedPnlUsd)
        }

        val settings = UserSettings(autoTradeEnabled = true, isDemoMode = true)
        val t0 = 7_000_000L
        val sig = testSignal(id = 33L, asset = "USD/JPY", direction = SignalDirection.BUY_UP, timestampMillis = t0)

        val first = OrderExecutionEngine.executeValidatedSignal(sig, settings, AutoTradeSessionState(), countingAdapter, t0)
        assertTrue(first is OrderExecutionOutcome.Executed)
        val activeRec = (first as OrderExecutionOutcome.Executed).record
        assertEquals(1, submitCount)

        // 1) Active trade lock blocks second submission
        val whileActive = OrderExecutionEngine.executeValidatedSignal(
            sig.copy(id = 34L, assetName = "EUR/USD", timestampMillis = t0 + 5_000L),
            settings,
            AutoTradeSessionState(activeExecution = activeRec),
            countingAdapter,
            t0 + 5_000L
        )
        assertTrue(whileActive is OrderExecutionOutcome.BlockedByGuard)
        assertEquals(1, submitCount)

        // 2) Same signalKey blocks re-execution even after activeExecution cleared
        val sameKey = OrderExecutionEngine.executeValidatedSignal(
            sig.copy(id = 35L, timestampMillis = t0 + 10_000L),
            settings,
            AutoTradeSessionState(lastOrderSignalKey = activeRec.signalKey),
            countingAdapter,
            t0 + 10_000L
        )
        assertTrue(sameKey is OrderExecutionOutcome.BlockedByGuard)
        assertEquals(1, submitCount)

        // 3) Same asset within 45s cooldown blocks re-execution
        val cooldownBlocked = OrderExecutionEngine.executeValidatedSignal(
            sig.copy(id = 36L, direction = SignalDirection.SELL_DOWN, timestampMillis = t0 + 30_000L),
            settings,
            AutoTradeSessionState(lastOrderTimestampMillis = t0, lastOrderAsset = "USD/JPY"),
            countingAdapter,
            t0 + 30_000L
        )
        assertTrue(cooldownBlocked is OrderExecutionOutcome.BlockedByGuard)
        assertEquals(1, submitCount)
    }

    @Test
    fun `scenario 7 verified result vs RESULT NOT VERIFIED with $0_00 P_L and zero assumed 0_82 payout`() = runBlocking {
        val settings = UserSettings(autoTradeEnabled = true, isDemoMode = true)
        val adapter = DemoModeExecutionAdapter(platformReady = true)

        // A) Unverified payout WIN -> must settle as RESULT_NOT_VERIFIED with $0.00 P/L
        val noPayoutExec = (OrderExecutionEngine.executeValidatedSignal(
            signal = testSignal(entryPrice = 1.1000, verifiedPayoutRate = null, timestampMillis = 8_000_000L),
            settings = settings,
            sessionState = AutoTradeSessionState(),
            adapter = adapter,
            nowMillis = 8_000_000L
        ) as OrderExecutionOutcome.Executed).record

        val unverifiedWin = OrderExecutionEngine.settleActiveOrder(
            order = noPayoutExec,
            adapter = adapter,
            latestObservedPrice = 1.1020,
            nowMillis = 8_060_000L
        )
        assertFalse(unverifiedWin.verified)
        assertEquals(0.0, unverifiedWin.actualPnlUsd, 1e-6)
        assertEquals(OrderExecutionState.RESULT_NOT_VERIFIED, unverifiedWin.updatedRecord.state)
        assertEquals("RESULT NOT VERIFIED", unverifiedWin.updatedRecord.statusBanner)

        // B) Missing exit price -> must settle as RESULT_NOT_VERIFIED with $0.00 P/L
        val missingExit = OrderExecutionEngine.settleActiveOrder(
            order = noPayoutExec.copy(verifiedPayoutRate = 0.85),
            adapter = adapter,
            latestObservedPrice = null,
            nowMillis = 8_060_000L
        )
        assertFalse(missingExit.verified)
        assertEquals(0.0, missingExit.actualPnlUsd, 1e-6)
        assertEquals(OrderExecutionState.RESULT_NOT_VERIFIED, missingExit.updatedRecord.state)

        // C) Verified exit price + source-verified 85% payout -> TRADE_RESULT_CONFIRMED (+$0.85)
        val verifiedExec = (OrderExecutionEngine.executeValidatedSignal(
            signal = testSignal(entryPrice = 1.1000, verifiedPayoutRate = 0.85, timestampMillis = 8_100_000L),
            settings = settings,
            sessionState = AutoTradeSessionState(),
            adapter = adapter,
            nowMillis = 8_100_000L
        ) as OrderExecutionOutcome.Executed).record

        val verifiedWin = OrderExecutionEngine.settleActiveOrder(
            order = verifiedExec,
            adapter = adapter,
            latestObservedPrice = 1.1015,
            nowMillis = 8_160_000L
        )
        assertTrue(verifiedWin.verified)
        assertTrue(verifiedWin.isWin)
        assertEquals(0.85, verifiedWin.actualPnlUsd, 1e-6)
        assertEquals(OrderExecutionState.TRADE_RESULT_CONFIRMED, verifiedWin.updatedRecord.state)
    }

    @Test
    fun `scenario 8, 9, and 10 session loss protection, emergency stop, and app restart recovery`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo1 = UserPreferencesRepository(context)
        repo1.startNewAutoTradeSession()
        repo1.setMaxTradeAmount(1.0)
        repo1.setDailyLossLimit(1.0) // $1 loss protection limit
        repo1.setAutoTradeEnabled(true)

        val execResult = OrderExecutionEngine.executeValidatedSignal(
            signal = testSignal(id = 801L, entryPrice = 152.00, verifiedPayoutRate = 0.85, timestampMillis = 9_000_000L),
            settings = repo1.userSettings.first(),
            sessionState = repo1.autoTradeSession.first(),
            adapter = DemoModeExecutionAdapter(platformReady = true),
            nowMillis = 9_000_000L
        ) as OrderExecutionOutcome.Executed

        repo1.recordTradeOpened(
            asset = execResult.record.assetName,
            timestampMillis = execResult.record.confirmedEntryTimeMillis ?: 9_000_000L,
            signalKey = execResult.record.signalKey,
            executionRecord = execResult.record
        )

        // Scenario 10a: Simulate app restart while trade is active -> fresh repository restores activeExecution & signalKey
        val repoRestarted = UserPreferencesRepository(context)
        val restoredSession = repoRestarted.autoTradeSession.first()
        assertNotNull(restoredSession.activeExecution)
        assertEquals(execResult.record.orderId, restoredSession.activeExecution?.orderId)
        assertEquals(execResult.record.signalKey, restoredSession.lastOrderSignalKey)

        // Scenario 8: Settle as -$1.00 loss hits $1 loss limit -> autoTradeEnabled turns OFF and persists locked
        val lossSettlement = OrderExecutionEngine.settleActiveOrder(
            order = restoredSession.activeExecution!!,
            adapter = DemoModeExecutionAdapter(platformReady = true),
            latestObservedPrice = 151.90,
            nowMillis = 9_060_000L
        )
        val lockedState = repoRestarted.recordTradeSettled(
            pnlDeltaUsd = lossSettlement.actualPnlUsd,
            isWin = lossSettlement.isWin,
            isLoss = lossSettlement.isLoss,
            settledAtMillis = 9_060_000L,
            sessionLossLimitUsd = 1.0,
            settledRecord = lossSettlement.updatedRecord
        )
        assertTrue(lockedState.sessionLossLimitReached)
        assertFalse(repoRestarted.userSettings.first().autoTradeEnabled)
        assertNull(lockedState.activeExecution)

        // Scenario 9: Start fresh session with $3 loss limit, open a trade, trigger Emergency STOP -> clears active lock & disables Auto Trade
        repoRestarted.startNewAutoTradeSession()
        repoRestarted.setDailyLossLimit(3.0)
        repoRestarted.setAutoTradeEnabled(true)
        val exec2 = (OrderExecutionEngine.executeValidatedSignal(
            signal = testSignal(id = 802L, entryPrice = 152.50, verifiedPayoutRate = 0.85, timestampMillis = 9_200_000L),
            settings = repoRestarted.userSettings.first(),
            sessionState = repoRestarted.autoTradeSession.first(),
            adapter = DemoModeExecutionAdapter(platformReady = true),
            nowMillis = 9_200_000L
        ) as OrderExecutionOutcome.Executed).record
        repoRestarted.recordTradeOpened(exec2.assetName, 9_200_000L, exec2.signalKey, exec2)

        repoRestarted.clearActiveExecutionForEmergencyStop()
        val afterStopRepo = UserPreferencesRepository(context)
        assertFalse(afterStopRepo.userSettings.first().autoTradeEnabled)
        assertNull(afterStopRepo.autoTradeSession.first().activeExecution)

        // Scenario 10b: Expired pre-restart active order without live feed recovers safely as RESULT_NOT_VERIFIED ($0.00)
        val expiredSettlement = OrderExecutionEngine.settleActiveOrder(
            order = exec2,
            adapter = DemoModeExecutionAdapter(platformReady = true),
            latestObservedPrice = null,
            nowMillis = 9_500_000L
        )
        assertFalse(expiredSettlement.verified)
        assertEquals(0.0, expiredSettlement.actualPnlUsd, 1e-6)
        assertEquals(OrderExecutionState.RESULT_NOT_VERIFIED, expiredSettlement.updatedRecord.state)
    }

    @Test
    fun `overlay execution status UI displays TRADE PLACED, ORDER NOT EXECUTED, RESULT NOT VERIFIED, and STOP button`() {
        val activeExec = TradeExecutionRecord(
            orderId = "ORD-1",
            signalId = 1L,
            signalKey = "USD/JPY|1m|BUY_UP|1",
            state = OrderExecutionState.TRADE_ACTIVE,
            assetName = "USD/JPY",
            timeframeLabel = "1m",
            direction = SignalDirection.BUY_UP,
            mappedAction = "BUY",
            tradeAmountUsd = 1.0,
            isDemoMode = true,
            executionSource = "Demo Execution Engine",
            requestedAtMillis = 1_700_000_000_000L,
            confirmedEntryTimeMillis = 1_700_000_000_000L,
            confirmedExpiryLabel = "1m",
            statusBanner = "TRADE PLACED",
            outcomeLabel = "ACTIVE"
        )
        val rejectedExec = activeExec.copy(
            orderId = "ORD-2",
            state = OrderExecutionState.EXECUTION_REJECTED,
            statusBanner = "ORDER NOT EXECUTED",
            failureReason = "Platform API unavailable",
            outcomeLabel = "REJECTED"
        )
        val unverifiedExec = activeExec.copy(
            orderId = "ORD-3",
            state = OrderExecutionState.RESULT_NOT_VERIFIED,
            statusBanner = "RESULT NOT VERIFIED",
            verifiedPnlUsd = 0.0,
            outcomeLabel = "RESULT NOT VERIFIED"
        )

        var currentRecord by androidx.compose.runtime.mutableStateOf(activeExec)
        var emergencyStopped = false

        composeRule.setContent {
            TradingVisionTheme {
                FloatingAnalysisPanel(
                    progress = AnalysisProgress(ScanStage.COMPLETE, "Complete"),
                    isScanning = false,
                    isPaused = false,
                    latestResult = testSignal(),
                    latestDiagnosticResult = testSignal(),
                    isBackgroundMonitoring = false,
                    monitoringMessage = null,
                    pendingDemoTrade = null,
                    manualConfirmPrompt = null,
                    errorMessage = null,
                    settings = UserSettings(autoTradeEnabled = true, isDemoMode = true),
                    sessionState = AutoTradeSessionState(
                        tradesExecuted = 1,
                        cumulativeSessionPnlUsd = 0.0,
                        activeExecution = if (currentRecord.state == OrderExecutionState.TRADE_ACTIVE) currentRecord else null,
                        latestExecution = currentRecord
                    ),
                    onTryAgain = {},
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
                    onEmergencyStopAutoTrade = { emergencyStopped = true },
                    onConfirmManualRealTrade = {},
                    onDismissManualRealTrade = {}
                )
            }
        }

        // 1. TRADE PLACED banner + mapped BUY order
        composeRule.onNodeWithTag("floating_auto_trade_status_card").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("TRADE PLACED", substring = true).onFirst().performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("BUY • USD/JPY").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("status_stop_auto_trade_button").performScrollTo().performClick()
        assertTrue(emergencyStopped)

        // 2. ORDER NOT EXECUTED banner + failure reason
        currentRecord = rejectedExec
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("ORDER NOT EXECUTED", substring = true).onFirst().performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Platform API unavailable").performScrollTo().assertIsDisplayed()

        // 3. RESULT NOT VERIFIED banner + $0.00 P/L
        currentRecord = unverifiedExec
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("RESULT NOT VERIFIED", substring = true).onFirst().performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("$0.00", substring = true).onFirst().performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `scenario 11 and 12 continuous multi-cycle repeated demo trading auto-resets and halts on session loss limit`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = UserPreferencesRepository(context)
        repo.startNewAutoTradeSession()
        repo.setMaxTradeAmount(1.0)
        repo.setDailyLossLimit(1.0) // $1.00 session loss protection
        repo.setAutoTradeEnabled(true)

        val adapter = DemoModeExecutionAdapter(platformReady = true)

        // Cycle 1: UP -> BUY -> TRADE ACTIVE -> settles with +$0.85 WIN -> clears activeExecution automatically
        val t1 = 10_000_000L
        val sig1 = testSignal(id = 1101L, asset = "USD/JPY", direction = SignalDirection.BUY_UP, entryPrice = 152.00, verifiedPayoutRate = 0.85, timestampMillis = t1)
        val exec1 = (OrderExecutionEngine.executeValidatedSignal(
            signal = sig1,
            settings = repo.userSettings.first(),
            sessionState = repo.autoTradeSession.first(),
            adapter = adapter,
            nowMillis = t1
        ) as OrderExecutionOutcome.Executed).record
        assertEquals("BUY", exec1.mappedAction)
        repo.recordTradeOpened(exec1.assetName, t1, exec1.signalKey, exec1)

        val settle1 = OrderExecutionEngine.settleActiveOrder(
            order = exec1,
            adapter = adapter,
            latestObservedPrice = 152.20,
            nowMillis = t1 + 60_000L
        )
        assertTrue(settle1.isWin)
        val afterCycle1 = repo.recordTradeSettled(
            pnlDeltaUsd = settle1.actualPnlUsd,
            isWin = settle1.isWin,
            isLoss = settle1.isLoss,
            settledAtMillis = t1 + 60_000L,
            sessionLossLimitUsd = 1.0,
            settledRecord = settle1.updatedRecord
        )
        assertNull(afterCycle1.activeExecution)
        assertFalse(afterCycle1.sessionLossLimitReached)
        assertTrue(repo.userSettings.first().autoTradeEnabled)

        // Cycle 2 (automatically follows without TRY AGAIN): DOWN -> SELL on EUR/USD -> settles as -$1.00 loss
        // Note: cumulative P/L goes +0.85 -> -0.15 (still < $1.00 loss limit)
        val t2 = t1 + 62_000L
        val sig2 = testSignal(id = 1102L, asset = "EUR/USD", direction = SignalDirection.SELL_DOWN, entryPrice = 1.0900, verifiedPayoutRate = 0.84, timestampMillis = t2)
        val exec2 = (OrderExecutionEngine.executeValidatedSignal(
            signal = sig2,
            settings = repo.userSettings.first(),
            sessionState = repo.autoTradeSession.first(),
            adapter = adapter,
            nowMillis = t2
        ) as OrderExecutionOutcome.Executed).record
        assertEquals("SELL", exec2.mappedAction)
        repo.recordTradeOpened(exec2.assetName, t2, exec2.signalKey, exec2)

        val settle2 = OrderExecutionEngine.settleActiveOrder(
            order = exec2,
            adapter = adapter,
            latestObservedPrice = 1.0920,
            nowMillis = t2 + 60_000L
        )
        assertTrue(settle2.isLoss)
        val afterCycle2 = repo.recordTradeSettled(
            pnlDeltaUsd = settle2.actualPnlUsd,
            isWin = settle2.isWin,
            isLoss = settle2.isLoss,
            settledAtMillis = t2 + 60_000L,
            sessionLossLimitUsd = 1.0,
            settledRecord = settle2.updatedRecord
        )
        assertNull(afterCycle2.activeExecution)
        assertFalse(afterCycle2.sessionLossLimitReached)

        // Cycle 3 (after cooldown): GBP/USD loss pushes cumulative net loss to -$1.15 >= $1.00 limit -> halts Auto Trade
        val t3 = t2 + 160_000L
        val sig3 = testSignal(id = 1103L, asset = "GBP/USD", direction = SignalDirection.BUY_UP, entryPrice = 1.2700, verifiedPayoutRate = 0.85, timestampMillis = t3)
        val exec3 = (OrderExecutionEngine.executeValidatedSignal(
            signal = sig3,
            settings = repo.userSettings.first(),
            sessionState = repo.autoTradeSession.first(),
            adapter = adapter,
            nowMillis = t3
        ) as OrderExecutionOutcome.Executed).record
        repo.recordTradeOpened(exec3.assetName, t3, exec3.signalKey, exec3)

        val settle3 = OrderExecutionEngine.settleActiveOrder(
            order = exec3,
            adapter = adapter,
            latestObservedPrice = 1.2680,
            nowMillis = t3 + 60_000L
        )
        val afterCycle3 = repo.recordTradeSettled(
            pnlDeltaUsd = settle3.actualPnlUsd,
            isWin = settle3.isWin,
            isLoss = settle3.isLoss,
            settledAtMillis = t3 + 60_000L,
            sessionLossLimitUsd = 1.0,
            settledRecord = settle3.updatedRecord
        )
        assertTrue(afterCycle3.sessionLossLimitReached)
        assertFalse(repo.userSettings.first().autoTradeEnabled)

        // Cycle 4 is strictly blocked by AutoTradeGuard
        val blockedCycle4 = AutoTradeGuard.evaluateExecution(
            signal = testSignal(id = 1104L, asset = "AUD/USD", timestampMillis = t3 + 180_000L),
            settings = repo.userSettings.first(),
            todayLossUsd = afterCycle3.cumulativeNetLossUsd,
            lastOrderTimestampMillis = afterCycle3.lastOrderTimestampMillis,
            lastOrderAsset = afterCycle3.lastOrderAsset,
            nowMillis = t3 + 180_000L,
            sessionState = afterCycle3
        )
        assertTrue(blockedCycle4 is AutoTradeDecision.Blocked)
    }

    @Test
    fun `scenario 13 and 14 BrokerInteractionController blocks auth_CAPTCHA prompts and verifies OrderExecutionState labels`() {
        val sig = testSignal(direction = SignalDirection.BUY_UP)

        // Security / CAPTCHA / 2FA screen blocks automation cleanly without bypassing
        val captchaCheck = BrokerInteractionController.verifyBeforeExecution(
            signal = sig,
            settings = UserSettings(isDemoMode = true),
            visibleScreenTextLines = listOf("USD/JPY", "Please complete CAPTCHA verification to continue")
        )
        assertTrue(captchaCheck.authOrCaptchaDetected)
        assertFalse(captchaCheck.isSupportedTarget)
        assertTrue(captchaCheck.requiresManualConfirmation)

        // Unauthorized Real Money platform falls back to manual confirmation cleanly
        val realGuard = AutoTradeGuard.evaluateExecution(
            signal = sig,
            settings = UserSettings(
                autoTradeEnabled = true,
                isDemoMode = false,
                realMoneyConfirmed = true,
                authorizedBrokerConnected = false
            ),
            todayLossUsd = 0.0,
            lastOrderTimestampMillis = null,
            lastOrderAsset = null,
            nowMillis = sig.timestampMillis + 500L
        )
        assertTrue(realGuard is AutoTradeDecision.ManualConfirmationRequired)

        // Verify all 8 OrderExecutionState labels match spec
        assertEquals("SIGNAL READY", OrderExecutionState.SIGNAL_GENERATED.label)
        assertEquals("ORDER REQUESTED", OrderExecutionState.EXECUTION_REQUESTED.label)
        assertEquals("ORDER CONFIRMED", OrderExecutionState.EXECUTION_CONFIRMED.label)
        assertEquals("ORDER REJECTED", OrderExecutionState.EXECUTION_REJECTED.label)
        assertEquals("TRADE ACTIVE", OrderExecutionState.TRADE_ACTIVE.label)
        assertEquals("TRADE COMPLETED", OrderExecutionState.TRADE_COMPLETED.label)
        assertEquals("RESULT VERIFIED", OrderExecutionState.TRADE_RESULT_CONFIRMED.label)
        assertEquals("RESULT NOT VERIFIED", OrderExecutionState.RESULT_NOT_VERIFIED.label)
    }
}
