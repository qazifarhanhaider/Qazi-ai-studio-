package com.example.ui.viewmodel

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.SignalRepository
import com.example.data.local.TradingVisionDatabase
import com.example.data.preferences.UserPreferencesRepository
import com.example.domain.analysis.TradingSignalEngine
import com.example.domain.model.AiModelProfile
import com.example.domain.model.AnalysisProgress
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ExecutionLogItem
import com.example.domain.model.LaserBeamIntensity
import com.example.domain.model.ScanStage
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.domain.trading.AutoTradeGuard
import com.example.service.SessionCoordinator
import com.example.service.TradingVisionService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PermissionStatus(
    val overlayGranted: Boolean = false,
    val notificationGranted: Boolean = true
)

sealed interface DemoScanUiState {
    data object Idle : DemoScanUiState
    data class Scanning(val progress: AnalysisProgress) : DemoScanUiState
    data class Success(val result: TradingSignalResult) : DemoScanUiState
    data class Error(val message: String) : DemoScanUiState
}

class TradingVisionViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "TradingVisionVM"
    }

    private val prefsRepo = UserPreferencesRepository(application)
    private val signalRepo = run {
        val db = TradingVisionDatabase.getInstance(application)
        SignalRepository(db.signalDao(), db.executionLogDao())
    }
    private val signalEngine = TradingSignalEngine(signalRepo, application)

    val userSettings: StateFlow<UserSettings> = prefsRepo.userSettings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserSettings()
    )

    val signalHistory: StateFlow<List<TradingSignalResult>> = signalRepo.allSignals.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val executionLogs: StateFlow<List<ExecutionLogItem>> = signalRepo.recentExecutionLogs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val isServiceRunning: StateFlow<Boolean> = SessionCoordinator.isServiceRunning
    val isPaused: StateFlow<Boolean> = SessionCoordinator.isPaused
    val isScanning: StateFlow<Boolean> = SessionCoordinator.isScanning
    val analysisProgress: StateFlow<AnalysisProgress> = SessionCoordinator.analysisProgress
    val latestOverlayResult: StateFlow<TradingSignalResult?> = SessionCoordinator.latestResult
    val overlayError: StateFlow<String?> = SessionCoordinator.errorMessage
    val selectedDetailSignalId: StateFlow<Long?> = SessionCoordinator.selectedDetailSignalId

    private val _permissionStatus = MutableStateFlow(PermissionStatus())
    val permissionStatus: StateFlow<PermissionStatus> = _permissionStatus.asStateFlow()

    private val _demoScanState = MutableStateFlow<DemoScanUiState>(DemoScanUiState.Idle)
    val demoScanState: StateFlow<DemoScanUiState> = _demoScanState.asStateFlow()

    init {
        refreshPermissions(application)
    }

    fun refreshPermissions(context: Context = getApplication()) {
        val overlay = Settings.canDrawOverlays(context)
        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        _permissionStatus.value = PermissionStatus(
            overlayGranted = overlay,
            notificationGranted = notifications
        )
    }

    fun startFloatingVisionService(
        context: Context,
        resultCode: Int,
        resultData: Intent
    ) {
        val serviceIntent = Intent(context, TradingVisionService::class.java).apply {
            action = TradingVisionService.ACTION_START
            putExtra(TradingVisionService.EXTRA_RESULT_CODE, resultCode)
            putExtra(TradingVisionService.EXTRA_RESULT_DATA, resultData)
        }
        ContextCompat.startForegroundService(context, serviceIntent)
    }

    fun stopFloatingVisionService(context: Context) {
        val stopIntent = Intent(context, TradingVisionService::class.java).apply {
            action = TradingVisionService.ACTION_STOP
        }
        context.startService(stopIntent)
    }

    fun emergencyStopAll(context: Context) {
        viewModelScope.launch {
            prefsRepo.setAutoTradeEnabled(false)
            signalRepo.logExecutionAttempt(
                ExecutionLogItem(
                    timestampMillis = System.currentTimeMillis(),
                    assetName = "ALL",
                    expiryLabel = "N/A",
                    signalDirection = "STOP",
                    amountUsd = 0.0,
                    status = "EMERGENCY_STOP",
                    reason = "Emergency STOP triggered by user; Auto Trade disabled and capture halted"
                )
            )
            stopFloatingVisionService(context)
        }
    }

    fun analyzeChartBitmapInApp(bitmap: Bitmap) {
        viewModelScope.launch {
            val capturedAt = System.currentTimeMillis()
            _demoScanState.value = DemoScanUiState.Scanning(
                AnalysisProgress(ScanStage.CAPTURING, "Capturing Demo Chart Lab canvas...")
            )
            try {
                val settings = prefsRepo.userSettings.first()
                val result = signalEngine.analyzeChartBitmap(
                    rawBitmap = bitmap,
                    frameCapturedAtMillis = capturedAt,
                    modelProfile = settings.primaryModel,
                    secondaryVerificationEnabled = settings.secondaryVerificationEnabled,
                    isDemoMode = settings.isDemoMode,
                    onProgress = { progress ->
                        _demoScanState.value = DemoScanUiState.Scanning(progress)
                    }
                )
                if (settings.autoTradeEnabled) {
                    val decision = AutoTradeGuard.evaluateExecution(
                        signal = result,
                        settings = settings,
                        todayLossUsd = 0.0,
                        lastOrderTimestampMillis = null,
                        lastOrderAsset = null
                    )
                    when (decision) {
                        is AutoTradeDecision.Blocked -> signalRepo.logExecutionAttempt(decision.logItem)
                        is AutoTradeDecision.ReadyForAuthorizedBroker -> signalRepo.logExecutionAttempt(decision.logItem)
                    }
                }
                _demoScanState.value = DemoScanUiState.Success(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Demo chart AI scan failed", e)
                _demoScanState.value = DemoScanUiState.Error(
                    e.localizedMessage ?: "Chart analysis failed. Verify network & Firebase App Check."
                )
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    fun resetDemoScanState() {
        _demoScanState.value = DemoScanUiState.Idle
    }

    fun applyManualCorrectionInApp(
        manualAsset: String?,
        manualTimeframe: ChartTimeframe?,
        manualExpiry: String?
    ) {
        val currentState = _demoScanState.value as? DemoScanUiState.Success ?: return
        viewModelScope.launch {
            val updated = signalEngine.reEvaluateWithManualCorrection(
                previous = currentState.result,
                context = signalEngine.latestEvaluationContext,
                manualAsset = manualAsset,
                manualTimeframe = manualTimeframe,
                manualExpiry = manualExpiry
            )
            _demoScanState.value = DemoScanUiState.Success(updated)
        }
    }

    fun selectAiModel(model: AiModelProfile) {
        viewModelScope.launch { prefsRepo.setPrimaryModel(model) }
    }

    fun setSecondaryVerification(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setSecondaryVerification(enabled) }
    }

    fun setDemoMode(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDemoMode(enabled) }
    }

    fun setAutoFinalVerify(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoFinalVerify(enabled) }
    }

    fun setSignalNotifications(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setSignalNotifications(enabled) }
    }

    fun setSignalSoundEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setSignalSoundEnabled(enabled) }
    }

    fun setScanningAnimationEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setScanningAnimationEnabled(enabled) }
    }

    fun setLaserIntensity(intensity: LaserBeamIntensity) {
        viewModelScope.launch { prefsRepo.setLaserIntensity(intensity) }
    }

    fun setLaserParticles(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setLaserParticles(enabled) }
    }

    fun setAutoTradeEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoTradeEnabled(enabled) }
    }

    fun setMaxTradeAmount(amount: Double) {
        viewModelScope.launch { prefsRepo.setMaxTradeAmount(amount) }
    }

    fun setDailyLossLimit(limit: Double) {
        viewModelScope.launch { prefsRepo.setDailyLossLimit(limit) }
    }

    fun markBacktestOutcome(signalId: Long, outcome: String) {
        viewModelScope.launch { signalRepo.updateBacktestOutcome(signalId, outcome) }
    }

    fun evaluateSignalPrice(signalId: Long, subsequentPrice: Double) {
        viewModelScope.launch { signalRepo.evaluateAgainstMarketPrice(signalId, subsequentPrice) }
    }

    fun clearAllHistory() {
        viewModelScope.launch { signalRepo.clearAll() }
    }

    fun consumeSelectedDetailSignalId() {
        SessionCoordinator.consumeOpenSignalDetail()
    }
}
