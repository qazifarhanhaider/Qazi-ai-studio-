package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "execution_logs")
data class ExecutionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMillis: Long,
    val assetName: String,
    val expiryLabel: String,
    val signalDirection: String,
    val amountUsd: Double,
    val status: String,
    val reason: String
)
