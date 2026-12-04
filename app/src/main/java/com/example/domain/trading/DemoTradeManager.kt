package com.example.domain.trading

import com.example.data.local.SignalRepository
import com.example.domain.model.PendingDemoTrade
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import java.util.Locale

data class DemoTradeSettlement(
    val outcome: String,
    val pnlDeltaUsd: Double,
    val isWin: Boolean,
    val isLoss: Boolean,
    val verified: Boolean,
    val verificationNote: String
)

object DemoTradeManager {

    fun parseExpiryDurationMillis(expiryLabel: String): Long {
        val clean = expiryLabel.trim().lowercase(Locale.US)
        if (clean.isBlank() || clean.contains("unknown")) return 60_000L

        // Matches HH:MM:SS or MM:SS
        val colonParts = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""").find(clean)
        if (colonParts != null) {
            val a = colonParts.groupValues[1].toLongOrNull() ?: 0L
            val b = colonParts.groupValues[2].toLongOrNull() ?: 0L
            val c = colonParts.groupValues[3].toLongOrNull()
            val totalSeconds = if (c != null) (a * 3600L + b * 60L + c) else (a * 60L + b)
            if (totalSeconds > 0L) return (totalSeconds * 1000L).coerceIn(5_000L, 14_400_000L)
        }

        // Matches 30s, 1m, 5m, 1h
        val unitMatch = Regex("""(\d+)\s*(s|sec|m|min|h|hr)""").find(clean)
        if (unitMatch != null) {
            val value = unitMatch.groupValues[1].toLongOrNull() ?: 1L
            val unit = unitMatch.groupValues[2]
            val seconds = when {
                unit.startsWith("s") -> value
                unit.startsWith("h") -> value * 3600L
                else -> value * 60L
            }
            if (seconds > 0L) return (seconds * 1000L).coerceIn(5_000L, 14_400_000L)
        }

        return 60_000L
    }

    fun buildSignalKey(signal: TradingSignalResult, nowMillis: Long = signal.timestampMillis): String {
        val tf = signal.timeframe?.code ?: signal.detectedTimeframeLabel
        val windowBucket = nowMillis / 45_000L
        return "${signal.assetName}|$tf|${signal.direction.name}|$windowBucket"
    }

    fun createPendingDemoTrade(
        signal: TradingSignalResult,
        amountUsd: Double,
        openedAtMillis: Long = System.currentTimeMillis(),
        orderId: String = "DEMO-${signal.id}-$openedAtMillis",
        verifiedPayoutRate: Double? = signal.verifiedPayoutRate
    ): PendingDemoTrade {
        val entry = signal.entryPrice
            ?: signal.ocrDetectedPrice?.toDoubleOrNull()
            ?: signal.technicalSnapshot.ema9
            ?: 0.0
        val durationMs = parseExpiryDurationMillis(signal.detectedExpiryLabel)
        return PendingDemoTrade(
            id = signal.id,
            orderId = orderId,
            signalKey = buildSignalKey(signal, openedAtMillis),
            assetName = signal.assetName,
            direction = signal.direction,
            mappedAction = if (signal.direction == SignalDirection.BUY_UP) "BUY" else "SELL",
            amountUsd = amountUsd,
            entryPrice = entry,
            expiryLabel = signal.detectedExpiryLabel,
            openedAtMillis = openedAtMillis,
            settleAtMillis = openedAtMillis + durationMs,
            verifiedPayoutRate = verifiedPayoutRate
        )
    }

    /**
     * Never invents profit from an assumed payout percentage.
     * Uses only verified settlement P/L or an explicitly verified payout rate from the supported source.
     * When outcome or payout cannot be verified, returns RESULT NOT VERIFIED with $0.00 P/L.
     */
    fun settleDemoTrade(
        trade: PendingDemoTrade,
        exitPrice: Double?,
        verifiedPayoutRate: Double? = trade.verifiedPayoutRate,
        sourceVerifiedPnlUsd: Double? = null
    ): DemoTradeSettlement {
        if (sourceVerifiedPnlUsd != null && exitPrice != null) {
            return when {
                sourceVerifiedPnlUsd > 0.0 -> DemoTradeSettlement(
                    outcome = "WIN",
                    pnlDeltaUsd = sourceVerifiedPnlUsd,
                    isWin = true,
                    isLoss = false,
                    verified = true,
                    verificationNote = "Settlement P/L verified from supported source"
                )
                sourceVerifiedPnlUsd < 0.0 -> DemoTradeSettlement(
                    outcome = "LOSS",
                    pnlDeltaUsd = sourceVerifiedPnlUsd,
                    isWin = false,
                    isLoss = true,
                    verified = true,
                    verificationNote = "Settlement loss verified from supported source"
                )
                else -> DemoTradeSettlement(
                    outcome = "DRAW",
                    pnlDeltaUsd = 0.0,
                    isWin = false,
                    isLoss = false,
                    verified = true,
                    verificationNote = "Break-even settlement verified from supported source"
                )
            }
        }

        if (exitPrice == null || exitPrice <= 0.0 || trade.entryPrice <= 0.0) {
            return DemoTradeSettlement(
                outcome = "RESULT NOT VERIFIED",
                pnlDeltaUsd = 0.0,
                isWin = false,
                isLoss = false,
                verified = false,
                verificationNote = "Exit or entry price unavailable from supported source — P/L set to $0.00"
            )
        }

        val outcome = SignalRepository.evaluateOutcome(
            direction = trade.direction,
            entryPrice = trade.entryPrice,
            exitPrice = exitPrice
        )
        return when (outcome) {
            "WIN" -> {
                val effectiveRate = verifiedPayoutRate?.takeIf { it > 0.0 && it <= 1.5 }
                if (effectiveRate == null) {
                    DemoTradeSettlement(
                        outcome = "RESULT NOT VERIFIED",
                        pnlDeltaUsd = 0.0,
                        isWin = false,
                        isLoss = false,
                        verified = false,
                        verificationNote = "Payout percentage not verified from supported source — profit not assumed ($0.00)"
                    )
                } else {
                    DemoTradeSettlement(
                        outcome = "WIN",
                        pnlDeltaUsd = trade.amountUsd * effectiveRate,
                        isWin = true,
                        isLoss = false,
                        verified = true,
                        verificationNote = "Win verified with source payout ${(effectiveRate * 100).toInt()}%"
                    )
                }
            }
            "LOSS" -> DemoTradeSettlement(
                outcome = "LOSS",
                pnlDeltaUsd = -trade.amountUsd,
                isWin = false,
                isLoss = true,
                verified = true,
                verificationNote = "Loss verified by confirmed exit price vs entry"
            )
            else -> DemoTradeSettlement(
                outcome = "DRAW",
                pnlDeltaUsd = 0.0,
                isWin = false,
                isLoss = false,
                verified = true,
                verificationNote = "Entry and exit price equal (DRAW)"
            )
        }
    }
}
