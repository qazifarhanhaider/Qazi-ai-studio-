package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SignalDao {
    @Query("SELECT * FROM signal_history ORDER BY timestampMillis DESC")
    fun observeAllSignals(): Flow<List<SignalEntity>>

    @Query("SELECT * FROM signal_history WHERE id = :id LIMIT 1")
    suspend fun getSignalById(id: Long): SignalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSignal(entity: SignalEntity): Long

    @Query("UPDATE signal_history SET backtestOutcome = :outcome WHERE id = :id")
    suspend fun updateBacktestOutcome(id: Long, outcome: String)

    @Query("UPDATE signal_history SET backtestOutcome = :outcome, payloadJson = :payloadJson WHERE id = :id")
    suspend fun updateOutcomeAndPayload(id: Long, outcome: String, payloadJson: String)

    @Query(
        "UPDATE signal_history SET assetName = :assetName, timeframeCode = :timeframeCode, " +
            "directionName = :directionName, explanation = :explanation, payloadJson = :payloadJson WHERE id = :id"
    )
    suspend fun updateFullSignal(
        id: Long,
        assetName: String,
        timeframeCode: String,
        directionName: String,
        explanation: String,
        payloadJson: String
    )

    @Query("SELECT COUNT(*) FROM signal_history WHERE directionName = :direction AND backtestOutcome IN ('WIN', 'LOSS')")
    suspend fun countEvaluatedByDirection(direction: String): Int

    @Query("SELECT COUNT(*) FROM signal_history WHERE directionName = :direction AND backtestOutcome = 'WIN'")
    suspend fun countWinsByDirection(direction: String): Int

    @Query("DELETE FROM signal_history WHERE id = :id")
    suspend fun deleteSignalById(id: Long)

    @Query("DELETE FROM signal_history")
    suspend fun clearAll()
}
