package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "signal_history")
data class SignalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val assetName: String,
    val timeframeCode: String,
    val directionName: String,
    val timestampMillis: Long,
    val marketTrend: String,
    val marketCondition: String,
    val emaSummary: String,
    val rsiSummary: String,
    val macdSummary: String,
    val priceActionSummary: String,
    val candlestickPattern: String,
    val explanation: String,
    val dataQuality: String,
    val modelUsed: String,
    val secondaryVerificationStatus: String,
    val ocrDetectedPrice: String?,
    val countdownAtScan: String?,
    val isDemoMode: Boolean,
    val backtestOutcome: String,
    val payloadJson: String
)
