package com.example.domain.trading

import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.ExecutionLogItem
import com.example.domain.model.OrderExecutionState
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradeExecutionRecord
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings

data class OrderExecutionRequest(
    val orderId: String,
    val signalId: Long,
    val signalKey: String,
    val assetName: String,
    val timeframeLabel: String,
    val direction: SignalDirection,
    val mappedAction: String,
    val amountUsd: Double,
    val expiryLabel: String,
    val expiryDurationMillis: Long,
    val entryPrice: Double?,
    val verifiedPayoutRate: Double?,
    val nowMillis: Long
)

sealed interface ExecutionAdapterResult {
    data class Confirmed(
        val confirmedEntryTimeMillis: Long,
        val confirmedEntryPrice: Double,
        val confirmedExpiryLabel: String,
        val expiryAtMillis: Long,
        val executionSource: String,
        val verifiedPayoutRate: Double?
    ) : ExecutionAdapterResult

    data class Rejected(
        val reason: String,
        val requiresManualFallback: Boolean
    ) : ExecutionAdapterResult
}

sealed interface SettlementSourceResult {
    data class Verified(
        val exitPrice: Double,
        val actualPnlUsd: Double,
        val isWin: Boolean,
        val isLoss: Boolean,
        val outcomeLabel: String,
        val detail: String
    ) : SettlementSourceResult

    data class Unverified(
        val reason: String
    ) : SettlementSourceResult
}

interface PlatformExecutionAdapter {
    val isAutomatedExecutionPermitted: Boolean
    val sourceName: String
    fun isPlatformReady(signal: TradingSignalResult, settings: UserSettings): Boolean
    fun readinessError(signal: TradingSignalResult, settings: UserSettings): String? = null
    suspend fun submitOrder(request: OrderExecutionRequest): ExecutionAdapterResult
    suspend fun verifyTradeResult(
        order: TradeExecutionRecord,
        latestObservedPrice: Double?,
        sourceVerifiedPnlUsd: Double? = null
    ): SettlementSourceResult
}

/**
 * Supported DEMO MODE execution adapter.
 * Validates readiness, entry price, and explicit source payout/settlement feeds.
 * Never assumes a 0.82 payout if payout or exit price cannot be verified from the source.
 */
class DemoModeExecutionAdapter(
    private val platformReady: Boolean = true,
    private val forceRejectionReason: String? = null,
    private val verifiedPayoutSchedule: Map<String, Double> = emptyMap()
) : PlatformExecutionAdapter {

    override val isAutomatedExecutionPermitted: Boolean = true

    override val sourceName: String = "Demo Execution Engine"

    override fun isPlatformReady(signal: TradingSignalResult, settings: UserSettings): Boolean =
        platformReady &&
            forceRejectionReason == null &&
            settings.isDemoMode &&
            !signal.assetNeedsVerification &&
            !signal.expiryNeedsVerification

    override fun readinessError(signal: TradingSignalResult, settings: UserSettings): String? =
        forceRejectionReason ?: if (!platformReady) "Demo trading feed not ready" else null

    override suspend fun submitOrder(request: OrderExecutionRequest): ExecutionAdapterResult {
        forceRejectionReason?.let { reason ->
            return ExecutionAdapterResult.Rejected(reason = reason, requiresManualFallback = false)
        }
        if (!platformReady) {
            return ExecutionAdapterResult.Rejected(
                reason = "Demo trading feed not ready",
                requiresManualFallback = false
            )
        }
        val entry = request.entryPrice
        if (entry == null || entry <= 0.0) {
            return ExecutionAdapterResult.Rejected(
                reason = "Confirmed entry price unavailable from chart feed",
                requiresManualFallback = false
            )
        }
        if (request.amountUsd < 1.0) {
            return ExecutionAdapterResult.Rejected(
                reason = "Invalid trade amount ($${String.format("%.2f", request.amountUsd)})",
                requiresManualFallback = false
            )
        }
        val sourcePayout = request.verifiedPayoutRate ?: verifiedPayoutSchedule[request.assetName]
        return ExecutionAdapterResult.Confirmed(
            confirmedEntryTimeMillis = request.nowMillis,
            confirmedEntryPrice = entry,
            confirmedExpiryLabel = request.expiryLabel,
            expiryAtMillis = request.nowMillis + request.expiryDurationMillis,
            executionSource = sourceName,
            verifiedPayoutRate = sourcePayout
        )
    }

    override suspend fun verifyTradeResult(
        order: TradeExecutionRecord,
        latestObservedPrice: Double?,
        sourceVerifiedPnlUsd: Double?
    ): SettlementSourceResult {
        val pending = com.example.domain.model.PendingDemoTrade(
            id = order.signalId,
            orderId = order.orderId,
            signalKey = order.signalKey,
            assetName = order.assetName,
            direction = order.direction,
            mappedAction = order.mappedAction,
            amountUsd = order.tradeAmountUsd,
            entryPrice = order.entryPrice ?: 0.0,
            expiryLabel = order.confirmedExpiryLabel,
            openedAtMillis = order.confirmedEntryTimeMillis ?: order.requestedAtMillis,
            settleAtMillis = order.expiryAtMillis ?: order.requestedAtMillis,
            verifiedPayoutRate = order.verifiedPayoutRate ?: verifiedPayoutSchedule[order.assetName]
        )
        val settlement = DemoTradeManager.settleDemoTrade(
            trade = pending,
            exitPrice = latestObservedPrice,
            verifiedPayoutRate = pending.verifiedPayoutRate,
            sourceVerifiedPnlUsd = sourceVerifiedPnlUsd
        )
        return if (settlement.verified && latestObservedPrice != null) {
            SettlementSourceResult.Verified(
                exitPrice = latestObservedPrice,
                actualPnlUsd = settlement.pnlDeltaUsd,
                isWin = settlement.isWin,
                isLoss = settlement.isLoss,
                outcomeLabel = settlement.outcome,
                detail = settlement.verificationNote
            )
        } else {
            SettlementSourceResult.Unverified(settlement.verificationNote)
        }
    }
}

/**
 * Live Broker / Third-Party Platform Execution Adapter.
 * Strictly prohibits AccessibilityService tap simulation and fake order confirmations.
 * Without a real authorized broker API connection, rejects auto-execution cleanly and requires manual confirmation.
 */
class LivePlatformExecutionAdapter(
    private val authorizedBrokerApiClient: AuthorizedBrokerApiClient? = null
) : PlatformExecutionAdapter {

    interface AuthorizedBrokerApiClient {
        val providerName: String
        fun isConnected(): Boolean
        suspend fun submitOrder(request: OrderExecutionRequest): ExecutionAdapterResult
        suspend fun fetchSettlement(order: TradeExecutionRecord): SettlementSourceResult
    }

    override val isAutomatedExecutionPermitted: Boolean
        get() = authorizedBrokerApiClient?.isConnected() == true

    override val sourceName: String
        get() = authorizedBrokerApiClient?.providerName ?: "Unauthorized Third-Party Platform"

    override fun isPlatformReady(signal: TradingSignalResult, settings: UserSettings): Boolean =
        authorizedBrokerApiClient?.isConnected() == true && settings.authorizedBrokerConnected

    override suspend fun submitOrder(request: OrderExecutionRequest): ExecutionAdapterResult {
        val client = authorizedBrokerApiClient
        if (client == null || !client.isConnected()) {
            return ExecutionAdapterResult.Rejected(
                reason = "Trading platform does not authorize automated UI interaction and no official execution API is connected — automatic execution disabled; confirm trade manually",
                requiresManualFallback = true
            )
        }
        return client.submitOrder(request)
    }

    override suspend fun verifyTradeResult(
        order: TradeExecutionRecord,
        latestObservedPrice: Double?,
        sourceVerifiedPnlUsd: Double?
    ): SettlementSourceResult {
        val client = authorizedBrokerApiClient
            ?: return SettlementSourceResult.Unverified(
                "No official execution API available to verify trade settlement — P/L set to $0.00"
            )
        return client.fetchSettlement(order)
    }
}

sealed interface OrderExecutionOutcome {
    data class BlockedByGuard(
        val reason: String,
        val logItem: ExecutionLogItem,
        val triggersSessionLossLock: Boolean
    ) : OrderExecutionOutcome

    data class Executed(
        val record: TradeExecutionRecord,
        val logItem: ExecutionLogItem
    ) : OrderExecutionOutcome

    data class Rejected(
        val record: TradeExecutionRecord,
        val logItem: ExecutionLogItem,
        val requiresManualFallback: Boolean,
        val manualPrompt: AutoTradeDecision.ManualConfirmationRequired?
    ) : OrderExecutionOutcome
}

data class OrderSettlementOutcome(
    val updatedRecord: TradeExecutionRecord,
    val actualPnlUsd: Double,
    val isWin: Boolean,
    val isLoss: Boolean,
    val verified: Boolean,
    val logItem: ExecutionLogItem
)

object OrderExecutionEngine {

    /**
     * Full 9-step order execution state machine:
     * SIGNAL_GENERATED -> EXECUTION_REQUESTED -> EXECUTION_CONFIRMED -> TRADE_ACTIVE (or EXECUTION_REJECTED).
     */
    suspend fun executeValidatedSignal(
        signal: TradingSignalResult,
        settings: UserSettings,
        sessionState: AutoTradeSessionState,
        adapter: PlatformExecutionAdapter,
        nowMillis: Long = System.currentTimeMillis()
    ): OrderExecutionOutcome {
        val signalKey = DemoTradeManager.buildSignalKey(signal, nowMillis)
        val mappedAction = when (signal.direction) {
            SignalDirection.BUY_UP -> "BUY"
            SignalDirection.SELL_DOWN -> "SELL"
            else -> signal.direction.actionTitle
        }
        val orderId = "ORD-${signal.id}-$nowMillis"
        val fixedAmount = settings.maxTradeAmountUsd.coerceIn(1.0, 10000.0)

        val history = mutableListOf(OrderExecutionState.SIGNAL_GENERATED)

        // Step 1-5: Revalidate signal, asset, amount, expiry & risk limits via AutoTradeGuard
        val guardDecision = AutoTradeGuard.evaluateExecution(
            signal = signal,
            settings = settings,
            todayLossUsd = sessionState.cumulativeNetLossUsd,
            lastOrderTimestampMillis = sessionState.lastOrderTimestampMillis,
            lastOrderAsset = sessionState.lastOrderAsset,
            nowMillis = nowMillis,
            sessionState = sessionState
        )

        if (guardDecision is AutoTradeDecision.Blocked) {
            return OrderExecutionOutcome.BlockedByGuard(
                reason = guardDecision.reason,
                logItem = guardDecision.logItem,
                triggersSessionLossLock = guardDecision.triggersSessionLossLock
            )
        }

        if (guardDecision is AutoTradeDecision.ManualConfirmationRequired) {
            history.add(OrderExecutionState.EXECUTION_REQUESTED)
            history.add(OrderExecutionState.EXECUTION_REJECTED)
            val rejectedRecord = TradeExecutionRecord(
                orderId = orderId,
                signalId = signal.id,
                signalKey = signalKey,
                state = OrderExecutionState.EXECUTION_REJECTED,
                stateHistory = history.toList(),
                assetName = signal.assetName,
                timeframeLabel = signal.timeframe?.code ?: signal.detectedTimeframeLabel,
                direction = signal.direction,
                mappedAction = mappedAction,
                tradeAmountUsd = fixedAmount,
                isDemoMode = settings.isDemoMode,
                executionSource = adapter.sourceName,
                requestedAtMillis = nowMillis,
                confirmedExpiryLabel = signal.detectedExpiryLabel,
                entryPrice = signal.entryPrice ?: signal.ocrDetectedPrice?.toDoubleOrNull(),
                statusBanner = "ORDER NOT EXECUTED",
                failureReason = guardDecision.reason,
                outcomeLabel = "REJECTED"
            )
            return OrderExecutionOutcome.Rejected(
                record = rejectedRecord,
                logItem = guardDecision.logItem,
                requiresManualFallback = true,
                manualPrompt = guardDecision
            )
        }

        // Verify platform readiness before submitting
        if (!adapter.isAutomatedExecutionPermitted || !adapter.isPlatformReady(signal, settings)) {
            history.add(OrderExecutionState.EXECUTION_REQUESTED)
            history.add(OrderExecutionState.EXECUTION_REJECTED)
            val detailError = adapter.readinessError(signal, settings)
            val reason = when {
                !detailError.isNullOrBlank() -> "ORDER NOT EXECUTED: $detailError"
                !adapter.isAutomatedExecutionPermitted ->
                    "ORDER NOT EXECUTED: Trading platform does not authorize automated UI interaction or supported API"
                else -> "ORDER NOT EXECUTED: Trading platform is not ready"
            }
            val rejectedRecord = TradeExecutionRecord(
                orderId = orderId,
                signalId = signal.id,
                signalKey = signalKey,
                state = OrderExecutionState.EXECUTION_REJECTED,
                stateHistory = history.toList(),
                assetName = signal.assetName,
                timeframeLabel = signal.timeframe?.code ?: signal.detectedTimeframeLabel,
                direction = signal.direction,
                mappedAction = mappedAction,
                tradeAmountUsd = fixedAmount,
                isDemoMode = settings.isDemoMode,
                executionSource = adapter.sourceName,
                requestedAtMillis = nowMillis,
                confirmedExpiryLabel = signal.detectedExpiryLabel,
                entryPrice = signal.entryPrice ?: signal.ocrDetectedPrice?.toDoubleOrNull(),
                statusBanner = "ORDER NOT EXECUTED",
                failureReason = reason,
                outcomeLabel = "REJECTED"
            )
            val manualPrompt = if (!settings.isDemoMode) {
                AutoTradeDecision.ManualConfirmationRequired(
                    reason = reason,
                    mappedActionLabel = mappedAction,
                    logItem = ExecutionLogItem(
                        timestampMillis = nowMillis,
                        assetName = signal.assetName,
                        expiryLabel = signal.detectedExpiryLabel,
                        signalDirection = "$mappedAction (REAL)",
                        amountUsd = fixedAmount,
                        status = OrderExecutionState.EXECUTION_REJECTED.label,
                        reason = reason
                    )
                )
            } else null
            return OrderExecutionOutcome.Rejected(
                record = rejectedRecord,
                logItem = ExecutionLogItem(
                    timestampMillis = nowMillis,
                    assetName = signal.assetName,
                    expiryLabel = signal.detectedExpiryLabel,
                    signalDirection = "$mappedAction (${if (settings.isDemoMode) "DEMO" else "REAL"})",
                    amountUsd = fixedAmount,
                    status = OrderExecutionState.EXECUTION_REJECTED.label,
                    reason = reason
                ),
                requiresManualFallback = !settings.isDemoMode,
                manualPrompt = manualPrompt
            )
        }

        // Step 7: Submit single order to supported adapter and await real confirmation
        history.add(OrderExecutionState.EXECUTION_REQUESTED)
        val expiryDurationMs = DemoTradeManager.parseExpiryDurationMillis(signal.detectedExpiryLabel)
        val entryCandidate = signal.entryPrice
            ?: signal.ocrDetectedPrice?.toDoubleOrNull()
            ?: signal.technicalSnapshot.ema9

        val submitResult = adapter.submitOrder(
            OrderExecutionRequest(
                orderId = orderId,
                signalId = signal.id,
                signalKey = signalKey,
                assetName = signal.assetName,
                timeframeLabel = signal.timeframe?.code ?: signal.detectedTimeframeLabel,
                direction = signal.direction,
                mappedAction = mappedAction,
                amountUsd = fixedAmount,
                expiryLabel = signal.detectedExpiryLabel,
                expiryDurationMillis = expiryDurationMs,
                entryPrice = entryCandidate,
                verifiedPayoutRate = signal.verifiedPayoutRate,
                nowMillis = nowMillis
            )
        )

        return when (submitResult) {
            is ExecutionAdapterResult.Rejected -> {
                history.add(OrderExecutionState.EXECUTION_REJECTED)
                val fullReason = if (submitResult.reason.startsWith("ORDER NOT EXECUTED")) {
                    submitResult.reason
                } else {
                    "ORDER NOT EXECUTED: ${submitResult.reason}"
                }
                val rejectedRecord = TradeExecutionRecord(
                    orderId = orderId,
                    signalId = signal.id,
                    signalKey = signalKey,
                    state = OrderExecutionState.EXECUTION_REJECTED,
                    stateHistory = history.toList(),
                    assetName = signal.assetName,
                    timeframeLabel = signal.timeframe?.code ?: signal.detectedTimeframeLabel,
                    direction = signal.direction,
                    mappedAction = mappedAction,
                    tradeAmountUsd = fixedAmount,
                    isDemoMode = settings.isDemoMode,
                    executionSource = adapter.sourceName,
                    requestedAtMillis = nowMillis,
                    confirmedExpiryLabel = signal.detectedExpiryLabel,
                    entryPrice = entryCandidate,
                    statusBanner = "ORDER NOT EXECUTED",
                    failureReason = fullReason,
                    outcomeLabel = "REJECTED"
                )
                val log = ExecutionLogItem(
                    timestampMillis = nowMillis,
                    assetName = signal.assetName,
                    expiryLabel = signal.detectedExpiryLabel,
                    signalDirection = "$mappedAction (${if (settings.isDemoMode) "DEMO" else "REAL"})",
                    amountUsd = fixedAmount,
                    status = OrderExecutionState.EXECUTION_REJECTED.label,
                    reason = fullReason
                )
                val prompt = if (submitResult.requiresManualFallback) {
                    AutoTradeDecision.ManualConfirmationRequired(
                        reason = fullReason,
                        mappedActionLabel = mappedAction,
                        logItem = log
                    )
                } else null
                OrderExecutionOutcome.Rejected(
                    record = rejectedRecord,
                    logItem = log,
                    requiresManualFallback = submitResult.requiresManualFallback,
                    manualPrompt = prompt
                )
            }

            is ExecutionAdapterResult.Confirmed -> {
                // Step 8-9: Record EXECUTION_CONFIRMED -> TRADE_ACTIVE & display "TRADE PLACED" ONLY after confirmation
                history.add(OrderExecutionState.EXECUTION_CONFIRMED)
                history.add(OrderExecutionState.TRADE_ACTIVE)
                val activeRecord = TradeExecutionRecord(
                    orderId = orderId,
                    signalId = signal.id,
                    signalKey = signalKey,
                    state = OrderExecutionState.TRADE_ACTIVE,
                    stateHistory = history.toList(),
                    assetName = signal.assetName,
                    timeframeLabel = signal.timeframe?.code ?: signal.detectedTimeframeLabel,
                    direction = signal.direction,
                    mappedAction = mappedAction,
                    tradeAmountUsd = fixedAmount,
                    isDemoMode = settings.isDemoMode,
                    executionSource = submitResult.executionSource,
                    requestedAtMillis = nowMillis,
                    confirmedEntryTimeMillis = submitResult.confirmedEntryTimeMillis,
                    confirmedExpiryLabel = submitResult.confirmedExpiryLabel,
                    expiryAtMillis = submitResult.expiryAtMillis,
                    entryPrice = submitResult.confirmedEntryPrice,
                    verifiedPayoutRate = submitResult.verifiedPayoutRate,
                    statusBanner = "TRADE PLACED",
                    outcomeLabel = "ACTIVE"
                )
                OrderExecutionOutcome.Executed(
                    record = activeRecord,
                    logItem = ExecutionLogItem(
                        timestampMillis = submitResult.confirmedEntryTimeMillis,
                        assetName = signal.assetName,
                        expiryLabel = submitResult.confirmedExpiryLabel,
                        signalDirection = "$mappedAction (${if (settings.isDemoMode) "DEMO" else "REAL"})",
                        amountUsd = fixedAmount,
                        status = "TRADE_PLACED",
                        reason = "TRADE PLACED: $mappedAction $${String.format("%.2f", fixedAmount)} on ${signal.assetName} (${submitResult.confirmedExpiryLabel}) via ${submitResult.executionSource}"
                    )
                )
            }
        }
    }

    /**
     * Completes an active trade after expiry and verifies outcome from a supported source.
     * If outcome/payout cannot be verified, sets RESULT_NOT_VERIFIED with $0.00 P/L.
     */
    suspend fun settleActiveOrder(
        order: TradeExecutionRecord,
        adapter: PlatformExecutionAdapter,
        latestObservedPrice: Double?,
        sourceVerifiedPnlUsd: Double? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): OrderSettlementOutcome {
        val nextHistory = order.stateHistory.toMutableList()
        if (nextHistory.lastOrNull() != OrderExecutionState.TRADE_COMPLETED) {
            nextHistory.add(OrderExecutionState.TRADE_COMPLETED)
        }

        val verification = adapter.verifyTradeResult(
            order = order,
            latestObservedPrice = latestObservedPrice,
            sourceVerifiedPnlUsd = sourceVerifiedPnlUsd
        )

        return when (verification) {
            is SettlementSourceResult.Verified -> {
                nextHistory.add(OrderExecutionState.TRADE_RESULT_CONFIRMED)
                val updated = order.copy(
                    state = OrderExecutionState.TRADE_RESULT_CONFIRMED,
                    stateHistory = nextHistory,
                    exitPrice = verification.exitPrice,
                    verifiedPnlUsd = verification.actualPnlUsd,
                    payoutVerified = true,
                    outcomeLabel = verification.outcomeLabel,
                    statusBanner = "TRADE RESULT CONFIRMED (${verification.outcomeLabel})",
                    failureReason = null,
                    completedAtMillis = nowMillis
                )
                OrderSettlementOutcome(
                    updatedRecord = updated,
                    actualPnlUsd = verification.actualPnlUsd,
                    isWin = verification.isWin,
                    isLoss = verification.isLoss,
                    verified = true,
                    logItem = ExecutionLogItem(
                        timestampMillis = nowMillis,
                        assetName = order.assetName,
                        expiryLabel = order.confirmedExpiryLabel,
                        signalDirection = "${order.mappedAction} (${if (order.isDemoMode) "DEMO" else "REAL"})",
                        amountUsd = order.tradeAmountUsd,
                        status = OrderExecutionState.TRADE_RESULT_CONFIRMED.label,
                        reason = "${verification.outcomeLabel} (${String.format("%+.2f", verification.actualPnlUsd)} USD) — ${verification.detail}"
                    )
                )
            }

            is SettlementSourceResult.Unverified -> {
                nextHistory.add(OrderExecutionState.RESULT_NOT_VERIFIED)
                val updated = order.copy(
                    state = OrderExecutionState.RESULT_NOT_VERIFIED,
                    stateHistory = nextHistory,
                    exitPrice = latestObservedPrice,
                    verifiedPnlUsd = 0.0,
                    payoutVerified = false,
                    outcomeLabel = "RESULT NOT VERIFIED",
                    statusBanner = "RESULT NOT VERIFIED",
                    failureReason = verification.reason,
                    completedAtMillis = nowMillis
                )
                OrderSettlementOutcome(
                    updatedRecord = updated,
                    actualPnlUsd = 0.0,
                    isWin = false,
                    isLoss = false,
                    verified = false,
                    logItem = ExecutionLogItem(
                        timestampMillis = nowMillis,
                        assetName = order.assetName,
                        expiryLabel = order.confirmedExpiryLabel,
                        signalDirection = "${order.mappedAction} (${if (order.isDemoMode) "DEMO" else "REAL"})",
                        amountUsd = order.tradeAmountUsd,
                        status = OrderExecutionState.RESULT_NOT_VERIFIED.label,
                        reason = "RESULT NOT VERIFIED ($0.00): ${verification.reason}"
                    )
                )
            }
        }
    }
}
