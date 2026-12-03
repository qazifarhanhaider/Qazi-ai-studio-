package com.example.domain.trading

import com.example.domain.model.ExecutionLogItem
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings

sealed interface AutoTradeDecision {
    data class Blocked(val reason: String, val logItem: ExecutionLogItem) : AutoTradeDecision
    data class ReadyForAuthorizedBroker(val logItem: ExecutionLogItem) : AutoTradeDecision
}

object AutoTradeGuard {

    private const val DUPLICATE_WINDOW_MS = 45_000L
    private const val MAX_FRAME_AGE_MS = 5_000L

    fun evaluateExecution(
        signal: TradingSignalResult,
        settings: UserSettings,
        todayLossUsd: Double,
        lastOrderTimestampMillis: Long?,
        lastOrderAsset: String?,
        nowMillis: Long = System.currentTimeMillis()
    ): AutoTradeDecision {
        val amount = settings.maxTradeAmountUsd
        val baseLog = ExecutionLogItem(
            timestampMillis = nowMillis,
            assetName = signal.assetName,
            expiryLabel = signal.detectedExpiryLabel,
            signalDirection = signal.direction.actionTitle,
            amountUsd = amount,
            status = "BLOCKED",
            reason = ""
        )

        fun block(reason: String): AutoTradeDecision.Blocked =
            AutoTradeDecision.Blocked(reason, baseLog.copy(status = "BLOCKED", reason = reason))

        if (!settings.autoTradeEnabled) {
            return block("Auto Trade is OFF (Analysis-only mode)")
        }
        if (!settings.authorizedBrokerConnected) {
            return block("No authorized broker API connected — manual signal notification only")
        }
        if (signal.assetNeedsVerification || signal.assetName == "UNKNOWN ASSET") {
            return block("Asset pair is UNKNOWN ASSET — verification required")
        }
        if (signal.detectedExpiryLabel == "UNKNOWN EXPIRY") {
            return block("Trade expiry is UNKNOWN EXPIRY — cannot dispatch order")
        }
        if (signal.direction != SignalDirection.BUY_UP && signal.direction != SignalDirection.SELL_DOWN) {
            return block("Signal is ${signal.direction.actionTitle} — no directional order")
        }
        if (nowMillis - signal.timestampMillis > MAX_FRAME_AGE_MS) {
            return block("Chart data delayed (>5s) — order prevented")
        }
        if (todayLossUsd >= settings.dailyLossLimitUsd) {
            return block("Daily loss limit ($${settings.dailyLossLimitUsd}) reached")
        }
        if (lastOrderAsset == signal.assetName &&
            lastOrderTimestampMillis != null &&
            (nowMillis - lastOrderTimestampMillis) < DUPLICATE_WINDOW_MS
        ) {
            return block("Duplicate order prevented for ${signal.assetName}")
        }

        return AutoTradeDecision.ReadyForAuthorizedBroker(
            baseLog.copy(status = "DISPATCHED_TO_API", reason = "Authorized API order verified")
        )
    }
}
