package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AiModelProfile
import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.LaserBeamIntensity
import com.example.domain.model.TradeExecutionRecord
import com.example.domain.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "trading_vision_prefs")

class UserPreferencesRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val PRIMARY_MODEL = stringPreferencesKey("primary_model")
        val SECONDARY_VERIFY = booleanPreferencesKey("secondary_verification")
        val DEMO_MODE = booleanPreferencesKey("demo_mode")
        val REAL_MONEY_CONFIRMED = booleanPreferencesKey("real_money_confirmed")
        val AUTO_FINAL_VERIFY = booleanPreferencesKey("auto_final_verify")
        val SIGNAL_NOTIFICATIONS = booleanPreferencesKey("signal_notifications")
        val SIGNAL_SOUND = booleanPreferencesKey("signal_sound")
        val SCANNING_ANIMATION = booleanPreferencesKey("scanning_animation")
        val LASER_INTENSITY = stringPreferencesKey("laser_intensity")
        val LASER_PARTICLES = booleanPreferencesKey("laser_particles")
        val AUTO_TRADE_ENABLED = booleanPreferencesKey("auto_trade_enabled")
        val MAX_TRADE_AMOUNT = doublePreferencesKey("max_trade_amount")
        val DAILY_LOSS_LIMIT = doublePreferencesKey("daily_loss_limit")
        val MIN_SIGNAL_STRENGTH = intPreferencesKey("min_auto_trade_signal_strength")
        val MAX_CONSECUTIVE_LOSSES = intPreferencesKey("max_consecutive_losses")
        val MAX_TRADES_PER_SESSION = intPreferencesKey("max_trades_per_session")
        val LOSS_COOLDOWN_SEC = intPreferencesKey("loss_cooldown_sec")

        // Persisted Session Recovery Keys (Section 9 & App Restart Recovery)
        val SESSION_TRADES_EXECUTED = intPreferencesKey("session_trades_executed")
        val SESSION_WINS = intPreferencesKey("session_wins")
        val SESSION_LOSSES = intPreferencesKey("session_losses")
        val SESSION_CONSECUTIVE_LOSSES = intPreferencesKey("session_consecutive_losses")
        val SESSION_CUMULATIVE_PNL = doublePreferencesKey("session_cumulative_pnl")
        val SESSION_LOSS_LIMIT_REACHED = booleanPreferencesKey("session_loss_limit_reached")
        val SESSION_LAST_ORDER_TS = longPreferencesKey("session_last_order_ts")
        val SESSION_LAST_ORDER_ASSET = stringPreferencesKey("session_last_order_asset")
        val SESSION_LAST_ORDER_SIGNAL_KEY = stringPreferencesKey("session_last_order_signal_key")
        val SESSION_LAST_LOSS_TS = longPreferencesKey("session_last_loss_ts")
        val ACTIVE_EXECUTION_JSON = stringPreferencesKey("active_execution_json")
        val LATEST_EXECUTION_JSON = stringPreferencesKey("latest_execution_json")
    }

    val userSettings: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        val limitReached = prefs[Keys.SESSION_LOSS_LIMIT_REACHED] ?: false
        val isDemo = prefs[Keys.DEMO_MODE] ?: true
        val realConfirmed = prefs[Keys.REAL_MONEY_CONFIRMED] ?: false
        UserSettings(
            primaryModel = AiModelProfile.fromModelId(
                prefs[Keys.PRIMARY_MODEL] ?: AiModelProfile.GEMINI_4_HYDROGEN.modelId
            ),
            secondaryVerificationEnabled = prefs[Keys.SECONDARY_VERIFY] ?: true,
            isDemoMode = isDemo || !realConfirmed,
            realMoneyConfirmed = realConfirmed,
            autoFinalVerifyAtTwoSeconds = prefs[Keys.AUTO_FINAL_VERIFY] ?: true,
            signalNotificationsEnabled = prefs[Keys.SIGNAL_NOTIFICATIONS] ?: true,
            signalSoundEnabled = prefs[Keys.SIGNAL_SOUND] ?: true,
            scanningAnimationEnabled = prefs[Keys.SCANNING_ANIMATION] ?: true,
            laserBeamIntensity = LaserBeamIntensity.entries.firstOrNull {
                it.name == prefs[Keys.LASER_INTENSITY]
            } ?: LaserBeamIntensity.HIGH,
            laserParticlesEnabled = prefs[Keys.LASER_PARTICLES] ?: true,
            // Enforce hard session loss-limit lock across restarts until user manually starts a new session
            autoTradeEnabled = !limitReached && (prefs[Keys.AUTO_TRADE_ENABLED] ?: false),
            maxTradeAmountUsd = (prefs[Keys.MAX_TRADE_AMOUNT] ?: 1.0).coerceIn(1.0, 10000.0),
            dailyLossLimitUsd = (prefs[Keys.DAILY_LOSS_LIMIT] ?: 2.0).coerceIn(1.0, 50000.0),
            minAutoTradeSignalStrength = (prefs[Keys.MIN_SIGNAL_STRENGTH] ?: 65).coerceIn(60, 95),
            maxConsecutiveLosses = (prefs[Keys.MAX_CONSECUTIVE_LOSSES] ?: 3).coerceIn(1, 10),
            maxTradesPerSession = (prefs[Keys.MAX_TRADES_PER_SESSION] ?: 10).coerceIn(1, 50),
            lossCooldownSeconds = (prefs[Keys.LOSS_COOLDOWN_SEC] ?: 90).coerceIn(15, 600),
            authorizedBrokerConnected = false
        )
    }

    val autoTradeSession: Flow<AutoTradeSessionState> = context.dataStore.data.map { prefs ->
        val activeExec = prefs[Keys.ACTIVE_EXECUTION_JSON]?.let { raw ->
            runCatching { json.decodeFromString<TradeExecutionRecord>(raw) }.getOrNull()
        }
        val latestExec = prefs[Keys.LATEST_EXECUTION_JSON]?.let { raw ->
            runCatching { json.decodeFromString<TradeExecutionRecord>(raw) }.getOrNull()
        }
        AutoTradeSessionState(
            tradesExecuted = prefs[Keys.SESSION_TRADES_EXECUTED] ?: 0,
            wins = prefs[Keys.SESSION_WINS] ?: 0,
            losses = prefs[Keys.SESSION_LOSSES] ?: 0,
            consecutiveLosses = prefs[Keys.SESSION_CONSECUTIVE_LOSSES] ?: 0,
            cumulativeSessionPnlUsd = prefs[Keys.SESSION_CUMULATIVE_PNL] ?: 0.0,
            sessionLossLimitReached = prefs[Keys.SESSION_LOSS_LIMIT_REACHED] ?: false,
            lastOrderTimestampMillis = prefs[Keys.SESSION_LAST_ORDER_TS],
            lastOrderAsset = prefs[Keys.SESSION_LAST_ORDER_ASSET],
            lastOrderSignalKey = prefs[Keys.SESSION_LAST_ORDER_SIGNAL_KEY],
            lastLossTimestampMillis = prefs[Keys.SESSION_LAST_LOSS_TS],
            activeExecution = activeExec,
            latestExecution = latestExec ?: activeExec
        )
    }

    suspend fun setPrimaryModel(model: AiModelProfile) {
        context.dataStore.edit { it[Keys.PRIMARY_MODEL] = model.modelId }
    }

    suspend fun setSecondaryVerification(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SECONDARY_VERIFY] = enabled }
    }

    suspend fun setDemoMode(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.DEMO_MODE] = enabled
            if (enabled) {
                it[Keys.REAL_MONEY_CONFIRMED] = false
            }
        }
    }

    suspend fun setRealMoneyConfirmed(confirmed: Boolean) {
        context.dataStore.edit {
            it[Keys.REAL_MONEY_CONFIRMED] = confirmed
            it[Keys.DEMO_MODE] = !confirmed
        }
    }

    suspend fun setAutoFinalVerify(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_FINAL_VERIFY] = enabled }
    }

    suspend fun setSignalNotifications(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SIGNAL_NOTIFICATIONS] = enabled }
    }

    suspend fun setSignalSoundEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SIGNAL_SOUND] = enabled }
    }

    suspend fun setScanningAnimationEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SCANNING_ANIMATION] = enabled }
    }

    suspend fun setLaserIntensity(intensity: LaserBeamIntensity) {
        context.dataStore.edit { it[Keys.LASER_INTENSITY] = intensity.name }
    }

    suspend fun setLaserParticles(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LASER_PARTICLES] = enabled }
    }

    suspend fun setAutoTradeEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val locked = prefs[Keys.SESSION_LOSS_LIMIT_REACHED] ?: false
            prefs[Keys.AUTO_TRADE_ENABLED] = if (locked) false else enabled
        }
    }

    suspend fun setMaxTradeAmount(amount: Double) {
        context.dataStore.edit { it[Keys.MAX_TRADE_AMOUNT] = amount.coerceIn(1.0, 10000.0) }
    }

    suspend fun setDailyLossLimit(limit: Double) {
        context.dataStore.edit { it[Keys.DAILY_LOSS_LIMIT] = limit.coerceIn(1.0, 50000.0) }
    }

    suspend fun setMinAutoTradeSignalStrength(score: Int) {
        context.dataStore.edit { it[Keys.MIN_SIGNAL_STRENGTH] = score.coerceIn(60, 95) }
    }

    suspend fun recordTradeOpened(
        asset: String,
        timestampMillis: Long,
        signalKey: String? = null,
        executionRecord: TradeExecutionRecord? = null
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SESSION_TRADES_EXECUTED] = (prefs[Keys.SESSION_TRADES_EXECUTED] ?: 0) + 1
            prefs[Keys.SESSION_LAST_ORDER_TS] = timestampMillis
            prefs[Keys.SESSION_LAST_ORDER_ASSET] = asset
            if (signalKey != null) {
                prefs[Keys.SESSION_LAST_ORDER_SIGNAL_KEY] = signalKey
            }
            if (executionRecord != null) {
                val encoded = json.encodeToString(executionRecord)
                prefs[Keys.ACTIVE_EXECUTION_JSON] = encoded
                prefs[Keys.LATEST_EXECUTION_JSON] = encoded
            }
        }
    }

    suspend fun recordOrderRejected(executionRecord: TradeExecutionRecord) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LATEST_EXECUTION_JSON] = json.encodeToString(executionRecord)
        }
    }

    suspend fun clearActiveExecutionForEmergencyStop() {
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTO_TRADE_ENABLED] = false
            prefs.remove(Keys.ACTIVE_EXECUTION_JSON)
        }
    }

    suspend fun recordTradeSettled(
        pnlDeltaUsd: Double,
        isWin: Boolean,
        isLoss: Boolean,
        settledAtMillis: Long,
        sessionLossLimitUsd: Double,
        settledRecord: TradeExecutionRecord? = null
    ): AutoTradeSessionState {
        var updatedState = AutoTradeSessionState()
        context.dataStore.edit { prefs ->
            val newPnl = (prefs[Keys.SESSION_CUMULATIVE_PNL] ?: 0.0) + pnlDeltaUsd
            val newWins = (prefs[Keys.SESSION_WINS] ?: 0) + if (isWin) 1 else 0
            val newLosses = (prefs[Keys.SESSION_LOSSES] ?: 0) + if (isLoss) 1 else 0
            val newConsec = if (isWin) 0 else if (isLoss) (prefs[Keys.SESSION_CONSECUTIVE_LOSSES] ?: 0) + 1 else (prefs[Keys.SESSION_CONSECUTIVE_LOSSES] ?: 0)
            val netLoss = (-newPnl).coerceAtLeast(0.0)
            val limitHit = netLoss >= sessionLossLimitUsd - 1e-6

            prefs[Keys.SESSION_CUMULATIVE_PNL] = newPnl
            prefs[Keys.SESSION_WINS] = newWins
            prefs[Keys.SESSION_LOSSES] = newLosses
            prefs[Keys.SESSION_CONSECUTIVE_LOSSES] = newConsec
            if (isLoss) {
                prefs[Keys.SESSION_LAST_LOSS_TS] = settledAtMillis
            }
            if (limitHit) {
                prefs[Keys.SESSION_LOSS_LIMIT_REACHED] = true
                prefs[Keys.AUTO_TRADE_ENABLED] = false
            }
            prefs.remove(Keys.ACTIVE_EXECUTION_JSON)
            if (settledRecord != null) {
                prefs[Keys.LATEST_EXECUTION_JSON] = json.encodeToString(settledRecord)
            }

            val latestDecoded = settledRecord ?: prefs[Keys.LATEST_EXECUTION_JSON]?.let {
                runCatching { json.decodeFromString<TradeExecutionRecord>(it) }.getOrNull()
            }

            updatedState = AutoTradeSessionState(
                tradesExecuted = prefs[Keys.SESSION_TRADES_EXECUTED] ?: 0,
                wins = newWins,
                losses = newLosses,
                consecutiveLosses = newConsec,
                cumulativeSessionPnlUsd = newPnl,
                sessionLossLimitReached = limitHit,
                lastOrderTimestampMillis = prefs[Keys.SESSION_LAST_ORDER_TS],
                lastOrderAsset = prefs[Keys.SESSION_LAST_ORDER_ASSET],
                lastOrderSignalKey = prefs[Keys.SESSION_LAST_ORDER_SIGNAL_KEY],
                lastLossTimestampMillis = prefs[Keys.SESSION_LAST_LOSS_TS],
                activeExecution = null,
                latestExecution = latestDecoded
            )
        }
        return updatedState
    }

    suspend fun startNewAutoTradeSession() {
        context.dataStore.edit { prefs ->
            prefs[Keys.SESSION_TRADES_EXECUTED] = 0
            prefs[Keys.SESSION_WINS] = 0
            prefs[Keys.SESSION_LOSSES] = 0
            prefs[Keys.SESSION_CONSECUTIVE_LOSSES] = 0
            prefs[Keys.SESSION_CUMULATIVE_PNL] = 0.0
            prefs[Keys.SESSION_LOSS_LIMIT_REACHED] = false
            prefs.remove(Keys.SESSION_LAST_ORDER_TS)
            prefs.remove(Keys.SESSION_LAST_ORDER_ASSET)
            prefs.remove(Keys.SESSION_LAST_ORDER_SIGNAL_KEY)
            prefs.remove(Keys.SESSION_LAST_LOSS_TS)
            prefs.remove(Keys.ACTIVE_EXECUTION_JSON)
            prefs.remove(Keys.LATEST_EXECUTION_JSON)
        }
    }
}
