package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [SignalEntity::class, ExecutionLogEntity::class],
    version = 2,
    exportSchema = false
)
abstract class TradingVisionDatabase : RoomDatabase() {
    abstract fun signalDao(): SignalDao
    abstract fun executionLogDao(): ExecutionLogDao

    companion object {
        @Volatile
        private var INSTANCE: TradingVisionDatabase? = null

        fun getInstance(context: Context): TradingVisionDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TradingVisionDatabase::class.java,
                    "trading_vision_db"
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
