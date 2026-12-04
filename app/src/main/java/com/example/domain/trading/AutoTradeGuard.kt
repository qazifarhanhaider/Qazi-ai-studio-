package com.example.domain.trading

import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.CandleDataQuality
import com.example.domain.model.ExecutionLogItem
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings

sealed interface AutoTradeDecision {
    data class Blocked(
        val reason: String,
        val logItem: ExecutionLogItem,
        val triggersSessionLossLock: Boolean = false
    ) : AutoTradeDecision

    data class ManualConfirmationRequired(
        val reason: String,
        val mappedActionLabel: String,
        val logItem: ExecutionLogItem
    ) : AutoTradeDecision

    data class ReadyForDemoExecution(val logItem: ExecutionLogItem) : AutoTradeDecision
    data class ReadyForAuthorizedBroker(val logItem: ExecutionLogItem) : AutoTradeDecision
}

object AutoTradeGuard {

    private const val DUPLICATE_WINDOW_MS = 45_000L
    private const val MAX_FRAME_AGE_MS = 5_000L
    private const val HARD_REAL_MONEY_MIN_SCORE = 65
    private const val HARD_DEMO_MIN_SCORE = 60

    fun evaluateExecution(
        signal: TradingSignalResult,
        settings: UserSettings,
        todayLossUsd: Double,
        lastOrderTimestampMillis: Long?,
        lastOrderAsset: String?,
        nowMillis: Long = System.currentTimeMillis(),
        sessionState: AutoTradeSessionState = AutoTradeSessionState(
            cumulativeSessionPnlUsd = -todayLossUsd.coerceAtLeast(0.0),
            lastOrderTimestampMillis = lastOrderTimestampMillis,
            lastOrderAsset = lastOrderAsset
        )
    ): AutoTradeDecision {
        // Strictly fixed amount — NO Martingale doubling after any loss!
        val fixedTradeAmount = settings.maxTradeAmountUsd.coerceIn(1.0, 10000.0)
        val mappedAction = when (signal.direction) {
            SignalDirection.BUY_UP -> "BUY"
            SignalDirection.SELL_DOWN -> "SELL"
            else -> signal.direction.actionTitle
        }
        val signalKey = DemoTradeManager.buildSignalKey(signal, nowMillis)

        val baseLog = ExecutionLogItem(
            timestampMillis = nowMillis,
            assetName = signal.assetName,
            expiryLabel = signal.detectedExpiryLabel,
            signalDirection = "$mappedAction (${if (settings.isDemoMode) "DEMO" else "REAL"})",
            amountUsd = fixedTradeAmount,
            status = "BLOCKED",
            reason = ""
        )

        fun block(reason: String, lockLossLimit: Boolean = false): AutoTradeDecision.Blocked =
            AutoTradeDecision.Blocked(
                reason = reason,
                logItem = baseLog.copy(status = if (lockLossLimit) "SESSION_LOSS_LIMIT_REACHED" else "BLOCKED", reason = reason),
                triggersSessionLossLock = lockLossLimit
            )

        if (sessionState.sessionLossLimitReached) {
            return block("SESSION LOSS LIMIT REACHED — start a new session manually to continue", lockLossLimit = true)
        }

        val effectiveNetLoss = maxOf(todayLossUsd, sessionState.cumulativeNetLossUsd)
        if (effectiveNetLoss >= settings.dailyLossLimitUsd - 1e-6) {
            return block(
                "SESSION LOSS LIMIT REACHED ($${String.format("%.2f", effectiveNetLoss)} / $${String.format("%.2f", settings.dailyLossLimitUsd)} limit)",
                lockLossLimit = true
            )
        }

        if (!settings.autoTradeEnabled) {
            return block("Auto Trade is OFF (Analysis-only mode)")
        }
        if (sessionState.activeExecution != null) {
            return block("Active order already open (${sessionState.activeExecution.orderId}) — duplicate order prevented")
        }
        if (signal.assetNeedsVerification || signal.assetName == "UNKNOWN ASSET") {
            return block("Asset pair is UNKNOWN ASSET — verification required")
        }
        if (signal.timeframeNeedsVerification || signal.detectedTimeframeLabel.contains("UNKNOWN", ignoreCase = true)) {
            return block("Chart timeframe is UNKNOWN — verification required")
        }
        if (signal.expiryNeedsVerification || signal.detectedExpiryLabel == "UNKNOWN EXPIRY") {
            return block("Trade expiry is UNKNOWN EXPIRY — cannot dispatch order")
        }
        if (!signal.isConfirmedEntrySetup) {
            return block("Directional bias only (${signal.dominantBiasDirection.actionTitle}) — not a confirmed trading entry")
        }
        if (signal.direction != SignalDirection.BUY_UP && signal.direction != SignalDirection.SELL_DOWN) {
            return block("Signal is ${signal.direction.actionTitle} — no directional order")
        }
        if (signal.candleQualityTier == CandleDataQuality.INSUFFICIENT || signal.technicalSnapshot.candleCount < 15) {
            return block("Insufficient validated candles (${signal.technicalSnapshot.candleCount}/15 minimum)")
        }

        val effectiveMinScore = if (settings.isDemoMode) {
            maxOf(HARD_DEMO_MIN_SCORE, settings.minAutoTradeSignalStrength)
        } else {
            maxOf(HARD_REAL_MONEY_MIN_SCORE, settings.minAutoTradeSignalStrength)
        }
        if (signal.signalScore < effectiveMinScore) {
            return block("Signal strength ${signal.signalScore}/100 is below auto-trade threshold ($effectiveMinScore/100)")
        }
        if (nowMillis - signal.timestampMillis > MAX_FRAME_AGE_MS) {
            return block("Chart data stale (>5s old) — execution prevented")
        }

        if (sessionState.consecutiveLosses >= settings.maxConsecutiveLosses) {
            return block("Max consecutive losses (${sessionState.consecutiveLosses}/${settings.maxConsecutiveLosses}) reached")
        }
        if (sessionState.tradesExecuted >= settings.maxTradesPerSession) {
            return block("Max trades per session (${sessionState.tradesExecuted}/${settings.maxTradesPerSession}) reached")
        }

        val lastLossTs = sessionState.lastLossTimestampMillis
        val cooldownMs = settings.lossCooldownSeconds * 1000L
        if (lastLossTs != null && (nowMillis - lastLossTs) < cooldownMs) {
            val remainSec = ((cooldownMs - (nowMillis - lastLossTs)) / 1000L).coerceAtLeast(1L)
            return block("Post-loss cooldown active (${remainSec}s remaining)")
        }

        if (sessionState.lastOrderSignalKey != null && sessionState.lastOrderSignalKey == signalKey) {
            return block("Duplicate order prevented for signal setup $signalKey")
        }

        val effectiveLastOrderTs = lastOrderTimestampMillis ?: sessionState.lastOrderTimestampMillis
        val effectiveLastAsset = lastOrderAsset ?: sessionState.lastOrderAsset
        if (effectiveLastAsset == signal.assetName &&
            effectiveLastOrderTs != null &&
            (nowMillis - effectiveLastOrderTs) < DUPLICATE_WINDOW_MS
        ) {
            return block("Duplicate order prevented for ${signal.assetName}")
        }

        val platformVerification = BrokerInteractionController.verifyBeforeExecution(
            signal = signal,
            settings = settings
        )

        // Demo Mode -> Verified Simulated Demo Trade Execution Adapter
        if (settings.isDemoMode) {
            return AutoTradeDecision.ReadyForDemoExecution(
                baseLog.copy(
                    status = "ORDER REQUESTED",
                    reason = "Demo $mappedAction requested on ${signal.assetName} (${signal.detectedExpiryLabel}, $${String.format("%.2f", fixedTradeAmount)}, score ${signal.signalScore}/100)"
                )
            )
        }

        // Real Money Mode checks: explicit user confirmation + authorized broker API
        if (!settings.realMoneyConfirmed) {
            return block("Real Money mode requires explicit user confirmation")
        }
        if (!platformVerification.isSupportedTarget || platformVerification.requiresManualConfirmation || !settings.authorizedBrokerConnected) {
            val msg = "ORDER NOT EXECUTED: ${platformVerification.verificationNote} ($mappedAction on ${signal.assetName}, ${signal.detectedExpiryLabel}, $${String.format("%.2f", fixedTradeAmount)})"
            return AutoTradeDecision.ManualConfirmationRequired(
                reason = msg,
                mappedActionLabel = mappedAction,
                logItem = baseLog.copy(status = "ORDER REJECTED", reason = msg)
            )
        }

        return AutoTradeDecision.ReadyForAuthorizedBroker(
            baseLog.copy(
                status = "ORDER REQUESTED",
                reason = "Authorized API $mappedAction requested on ${signal.assetName} (${signal.detectedExpiryLabel})"
            )
        )
    }
}
