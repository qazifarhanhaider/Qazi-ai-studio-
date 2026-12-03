package com.example.domain.analysis

import com.example.domain.model.TradingSignalResult

data class AccuracyBucket(
    val key: String,
    val totalSignals: Int,
    val wins: Int,
    val losses: Int,
    val draws: Int,
    val pending: Int
) {
    val evaluatedCount: Int get() = wins + losses
    val accuracyPercent: Int?
        get() = if (evaluatedCount > 0) ((wins.toDouble() / evaluatedCount.toDouble()) * 100.0).toInt() else null
}

data class SignalPerformanceSummary(
    val totalSignals: Int,
    val evaluatedCount: Int,
    val wins: Int,
    val losses: Int,
    val overallAccuracyPercent: Int?,
    val byAsset: List<AccuracyBucket>,
    val byExpiry: List<AccuracyBucket>
)

object SignalPerformanceTracker {

    fun summarize(signals: List<TradingSignalResult>): SignalPerformanceSummary {
        val evaluated = signals.filter { it.backtestOutcome == "WIN" || it.backtestOutcome == "LOSS" }
        val wins = evaluated.count { it.backtestOutcome == "WIN" }
        val losses = evaluated.count { it.backtestOutcome == "LOSS" }
        val overallPct = if (evaluated.isNotEmpty()) {
            ((wins.toDouble() / evaluated.size.toDouble()) * 100.0).toInt()
        } else {
            null
        }

        val byAsset = buildBuckets(signals) { it.assetName }
        val byExpiry = buildBuckets(signals) { it.detectedExpiryLabel }

        return SignalPerformanceSummary(
            totalSignals = signals.size,
            evaluatedCount = evaluated.size,
            wins = wins,
            losses = losses,
            overallAccuracyPercent = overallPct,
            byAsset = byAsset,
            byExpiry = byExpiry
        )
    }

    private fun buildBuckets(
        signals: List<TradingSignalResult>,
        keySelector: (TradingSignalResult) -> String
    ): List<AccuracyBucket> {
        return signals
            .groupBy { keySelector(it).ifBlank { "UNKNOWN" } }
            .map { (key, list) ->
                AccuracyBucket(
                    key = key,
                    totalSignals = list.size,
                    wins = list.count { it.backtestOutcome == "WIN" },
                    losses = list.count { it.backtestOutcome == "LOSS" },
                    draws = list.count { it.backtestOutcome == "DRAW" },
                    pending = list.count { it.backtestOutcome == "PENDING" }
                )
            }
            .sortedWith(compareByDescending<AccuracyBucket> { it.evaluatedCount }.thenByDescending { it.totalSignals })
    }
}
