package com.example.data.local

import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ExecutionLogItem
import com.example.domain.model.PriceActionSnapshot
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TradingSignalResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class SignalRepository(
    private val signalDao: SignalDao,
    private val executionLogDao: ExecutionLogDao? = null
) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val allSignals: Flow<List<TradingSignalResult>> = signalDao.observeAllSignals().map { list ->
        list.map { it.toDomain() }
    }

    val recentExecutionLogs: Flow<List<ExecutionLogItem>> =
        executionLogDao?.observeRecentLogs()?.map { list ->
            list.map {
                ExecutionLogItem(
                    id = it.id,
                    timestampMillis = it.timestampMillis,
                    assetName = it.assetName,
                    expiryLabel = it.expiryLabel,
                    signalDirection = it.signalDirection,
                    amountUsd = it.amountUsd,
                    status = it.status,
                    reason = it.reason
                )
            }
        } ?: kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun saveSignal(result: TradingSignalResult): Long {
        val payload = json.encodeToString(result)
        val entity = SignalEntity(
            assetName = result.assetName,
            timeframeCode = result.timeframe?.code ?: result.detectedTimeframeLabel,
            directionName = result.direction.name,
            timestampMillis = result.timestampMillis,
            marketTrend = result.marketTrend,
            marketCondition = result.marketCondition,
            emaSummary = result.emaSummary,
            rsiSummary = result.rsiSummary,
            macdSummary = result.macdSummary,
            priceActionSummary = result.priceActionSummary,
            candlestickPattern = result.candlestickPattern,
            explanation = result.explanation,
            dataQuality = result.dataQuality,
            modelUsed = result.modelUsed,
            secondaryVerificationStatus = result.secondaryVerificationStatus,
            ocrDetectedPrice = result.ocrDetectedPrice,
            countdownAtScan = result.countdownAtScan,
            isDemoMode = result.isDemoMode,
            backtestOutcome = result.backtestOutcome,
            payloadJson = payload
        )
        return signalDao.insertSignal(entity)
    }

    suspend fun logExecutionAttempt(item: ExecutionLogItem) {
        executionLogDao?.insertLog(
            ExecutionLogEntity(
                timestampMillis = item.timestampMillis,
                assetName = item.assetName,
                expiryLabel = item.expiryLabel,
                signalDirection = item.signalDirection,
                amountUsd = item.amountUsd,
                status = item.status,
                reason = item.reason
            )
        )
    }

    suspend fun clearExecutionLogs() {
        executionLogDao?.clearAll()
    }

    suspend fun getValidatedConfidence(direction: SignalDirection): Pair<Int?, Int> {
        val evaluated = signalDao.countEvaluatedByDirection(direction.name)
        if (evaluated < 5) {
            return null to evaluated
        }
        val wins = signalDao.countWinsByDirection(direction.name)
        val pct = ((wins.toDouble() / evaluated.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        return pct to evaluated
    }

    suspend fun updateBacktestOutcome(id: Long, outcome: String) {
        signalDao.updateBacktestOutcome(id, outcome)
    }

    suspend fun evaluateAgainstMarketPrice(id: Long, subsequentMarketPrice: Double): String? {
        val current = signalDao.getSignalById(id)?.toDomain() ?: return null
        val entry = current.entryPrice ?: current.ocrDetectedPrice?.toDoubleOrNull() ?: return null
        val outcome = evaluateOutcome(current.direction, entry, subsequentMarketPrice)
        val updated = current.copy(
            evaluatedExitPrice = subsequentMarketPrice,
            backtestOutcome = outcome
        )
        signalDao.updateOutcomeAndPayload(
            id = id,
            outcome = outcome,
            payloadJson = json.encodeToString(updated)
        )
        return outcome
    }

    suspend fun getById(id: Long): TradingSignalResult? = signalDao.getSignalById(id)?.toDomain()

    suspend fun updateSignalResult(updated: TradingSignalResult) {
        if (updated.id <= 0L) return
        val payload = json.encodeToString(updated)
        signalDao.updateFullSignal(
            id = updated.id,
            assetName = updated.assetName,
            timeframeCode = updated.timeframe?.code ?: updated.detectedTimeframeLabel,
            directionName = updated.direction.name,
            explanation = updated.explanation,
            payloadJson = payload
        )
    }

    companion object {
        fun evaluateOutcome(direction: SignalDirection, entryPrice: Double, exitPrice: Double): String =
            when (direction) {
                SignalDirection.BUY_UP -> when {
                    exitPrice > entryPrice -> "WIN"
                    exitPrice < entryPrice -> "LOSS"
                    else -> "DRAW"
                }
                SignalDirection.SELL_DOWN -> when {
                    exitPrice < entryPrice -> "WIN"
                    exitPrice > entryPrice -> "LOSS"
                    else -> "DRAW"
                }
                SignalDirection.WAIT, SignalDirection.NO_TRADE -> "PENDING"
            }
    }

    suspend fun deleteById(id: Long) = signalDao.deleteSignalById(id)

    suspend fun clearAll() = signalDao.clearAll()

    private fun SignalEntity.toDomain(): TradingSignalResult {
        val decoded = runCatching {
            json.decodeFromString<TradingSignalResult>(payloadJson)
        }.getOrNull()

        return decoded?.copy(
            id = id,
            backtestOutcome = backtestOutcome
        ) ?: TradingSignalResult(
            id = id,
            assetName = assetName,
            detectedTimeframeLabel = timeframeCode,
            timeframe = ChartTimeframe.entries.firstOrNull { it.code == timeframeCode },
            direction = SignalDirection.entries.firstOrNull { it.name == directionName } ?: SignalDirection.WAIT,
            timestampMillis = timestampMillis,
            marketTrend = marketTrend,
            marketCondition = marketCondition,
            emaSummary = emaSummary,
            rsiSummary = rsiSummary,
            macdSummary = macdSummary,
            priceActionSummary = priceActionSummary,
            candlestickPattern = candlestickPattern,
            timeframeAgreement = emptyList(),
            technicalSnapshot = TechnicalSnapshot(candleCount = 0),
            priceAction = PriceActionSnapshot(),
            explanation = explanation,
            dataQuality = dataQuality,
            historicalConfidencePercent = null,
            historicalSampleCount = 0,
            modelUsed = modelUsed,
            secondaryVerificationStatus = secondaryVerificationStatus,
            ocrDetectedPrice = ocrDetectedPrice,
            countdownAtScan = countdownAtScan,
            isDemoMode = isDemoMode,
            backtestOutcome = backtestOutcome
        )
    }
}
