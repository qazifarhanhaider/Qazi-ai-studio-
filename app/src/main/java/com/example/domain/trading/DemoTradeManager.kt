package com.example.domain.trading

import com.example.data.local.SignalRepository
import com.example.domain.model.PendingDemoTrade
import com.example.domain.model.TradingSignalResult
import java.util.Locale

data class DemoTradeSettlement(
    val outcome: String,
    val pnlDeltaUsd: Double,
    val isWin: Boolean,
    val isLoss: Boolean
)

object DemoTradeManager {

    private const val DEFAULT_PAYOUT_RATE = 0.82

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

    fun createPendingDemoTrade(
        signal: TradingSignalResult,
        amountUsd: Double,
        openedAtMillis: Long = System.currentTimeMillis()
    ): PendingDemoTrade {
        val entry = signal.entryPrice
            ?: signal.ocrDetectedPrice?.toDoubleOrNull()
            ?: signal.technicalSnapshot.ema9
            ?: 1.0
        val durationMs = parseExpiryDurationMillis(signal.detectedExpiryLabel)
        return PendingDemoTrade(
            id = signal.id,
            assetName = signal.assetName,
            direction = signal.direction,
            amountUsd = amountUsd,
            entryPrice = entry,
            expiryLabel = signal.detectedExpiryLabel,
            openedAtMillis = openedAtMillis,
            settleAtMillis = openedAtMillis + durationMs
        )
    }

    fun settleDemoTrade(
        trade: PendingDemoTrade,
        exitPrice: Double,
        payoutRate: Double = DEFAULT_PAYOUT_RATE
    ): DemoTradeSettlement {
        val outcome = SignalRepository.evaluateOutcome(
            direction = trade.direction,
            entryPrice = trade.entryPrice,
            exitPrice = exitPrice
        )
        return when (outcome) {
            "WIN" -> DemoTradeSettlement(
                outcome = "WIN",
                pnlDeltaUsd = trade.amountUsd * payoutRate,
                isWin = true,
                isLoss = false
            )
            "LOSS" -> DemoTradeSettlement(
                outcome = "LOSS",
                pnlDeltaUsd = -trade.amountUsd,
                isWin = false,
                isLoss = true
            )
            else -> DemoTradeSettlement(
                outcome = "DRAW",
                pnlDeltaUsd = 0.0,
                isWin = false,
                isLoss = false
            )
        }
    }
}
