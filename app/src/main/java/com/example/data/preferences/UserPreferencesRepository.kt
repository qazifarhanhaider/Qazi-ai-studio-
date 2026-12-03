package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AiModelProfile
import com.example.domain.model.LaserBeamIntensity
import com.example.domain.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "trading_vision_prefs")

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val PRIMARY_MODEL = stringPreferencesKey("primary_model")
        val SECONDARY_VERIFY = booleanPreferencesKey("secondary_verification")
        val DEMO_MODE = booleanPreferencesKey("demo_mode")
        val AUTO_FINAL_VERIFY = booleanPreferencesKey("auto_final_verify")
        val SIGNAL_NOTIFICATIONS = booleanPreferencesKey("signal_notifications")
        val SIGNAL_SOUND = booleanPreferencesKey("signal_sound")
        val SCANNING_ANIMATION = booleanPreferencesKey("scanning_animation")
        val LASER_INTENSITY = stringPreferencesKey("laser_intensity")
        val LASER_PARTICLES = booleanPreferencesKey("laser_particles")
        val AUTO_TRADE_ENABLED = booleanPreferencesKey("auto_trade_enabled")
        val MAX_TRADE_AMOUNT = doublePreferencesKey("max_trade_amount")
        val DAILY_LOSS_LIMIT = doublePreferencesKey("daily_loss_limit")
    }

    val userSettings: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            primaryModel = AiModelProfile.fromModelId(
                prefs[Keys.PRIMARY_MODEL] ?: AiModelProfile.GEMINI_4_HYDROGEN.modelId
            ),
            secondaryVerificationEnabled = prefs[Keys.SECONDARY_VERIFY] ?: true,
            isDemoMode = prefs[Keys.DEMO_MODE] ?: true,
            autoFinalVerifyAtTwoSeconds = prefs[Keys.AUTO_FINAL_VERIFY] ?: true,
            signalNotificationsEnabled = prefs[Keys.SIGNAL_NOTIFICATIONS] ?: true,
            signalSoundEnabled = prefs[Keys.SIGNAL_SOUND] ?: true,
            scanningAnimationEnabled = prefs[Keys.SCANNING_ANIMATION] ?: true,
            laserBeamIntensity = LaserBeamIntensity.entries.firstOrNull {
                it.name == prefs[Keys.LASER_INTENSITY]
            } ?: LaserBeamIntensity.HIGH,
            laserParticlesEnabled = prefs[Keys.LASER_PARTICLES] ?: true,
            // Auto Trade is strictly OFF unless authorized broker integration is verified + user opts in
            autoTradeEnabled = prefs[Keys.AUTO_TRADE_ENABLED] ?: false,
            maxTradeAmountUsd = (prefs[Keys.MAX_TRADE_AMOUNT] ?: 10.0).coerceIn(1.0, 10000.0),
            dailyLossLimitUsd = (prefs[Keys.DAILY_LOSS_LIMIT] ?: 50.0).coerceIn(5.0, 50000.0),
            authorizedBrokerConnected = false
        )
    }

    suspend fun setPrimaryModel(model: AiModelProfile) {
        context.dataStore.edit { it[Keys.PRIMARY_MODEL] = model.modelId }
    }

    suspend fun setSecondaryVerification(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SECONDARY_VERIFY] = enabled }
    }

    suspend fun setDemoMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DEMO_MODE] = enabled }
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
        context.dataStore.edit { it[Keys.AUTO_TRADE_ENABLED] = enabled }
    }

    suspend fun setMaxTradeAmount(amount: Double) {
        context.dataStore.edit { it[Keys.MAX_TRADE_AMOUNT] = amount.coerceIn(1.0, 10000.0) }
    }

    suspend fun setDailyLossLimit(limit: Double) {
        context.dataStore.edit { it[Keys.DAILY_LOSS_LIMIT] = limit.coerceIn(5.0, 50000.0) }
    }
}
