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
import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ExecutionLogItem
import com.example.domain.model.LaserBeamIntensity
import com.example.domain.model.PendingDemoTrade
import com.example.domain.model.ScanStage
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.domain.trading.AutoTradeGuard
import com.example.domain.trading.DemoTradeManager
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

    val autoTradeSession: StateFlow<AutoTradeSessionState> = prefsRepo.autoTradeSession.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AutoTradeSessionState()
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

    private val _inAppPendingDemoTrade = MutableStateFlow<PendingDemoTrade?>(null)
    val inAppPendingDemoTrade: StateFlow<PendingDemoTrade?> = _inAppPendingDemoTrade.asStateFlow()

    private val _inAppManualConfirm = MutableStateFlow<AutoTradeDecision.ManualConfirmationRequired?>(null)
    val inAppManualConfirm: StateFlow<AutoTradeDecision.ManualConfirmationRequired?> = _inAppManualConfirm.asStateFlow()

    private val _inAppStatusNote = MutableStateFlow<String?>(null)
    val inAppStatusNote: StateFlow<String?> = _inAppStatusNote.asStateFlow()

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
            _inAppPendingDemoTrade.value = null
            _inAppManualConfirm.value = null
            _inAppStatusNote.value = "EMERGENCY STOP activated"
            SessionCoordinator.setPendingDemoTrade(null)
            SessionCoordinator.setManualConfirmPrompt(null)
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

    fun stopAutoTradeSessionOnly() {
        viewModelScope.launch {
            prefsRepo.setAutoTradeEnabled(false)
            _inAppPendingDemoTrade.value = null
            _inAppManualConfirm.value = null
            _inAppStatusNote.value = "Auto Trade stopped by user"
            signalRepo.logExecutionAttempt(
                ExecutionLogItem(
                    timestampMillis = System.currentTimeMillis(),
                    assetName = "ALL",
                    expiryLabel = "N/A",
                    signalDirection = "STOP",
                    amountUsd = 0.0,
                    status = "EMERGENCY_STOP",
                    reason = "STOP AUTO TRADE pressed by user"
                )
            )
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
                SessionCoordinator.setLatestDiagnosticResult(result)

                if (settings.autoTradeEnabled &&
                    (result.direction == SignalDirection.BUY_UP || result.direction == SignalDirection.SELL_DOWN)
                ) {
                    val session = prefsRepo.autoTradeSession.first()
                    val decision = AutoTradeGuard.evaluateExecution(
                        signal = result,
                        settings = settings,
                        todayLossUsd = session.cumulativeNetLossUsd,
                        lastOrderTimestampMillis = session.lastOrderTimestampMillis,
                        lastOrderAsset = session.lastOrderAsset,
                        nowMillis = System.currentTimeMillis(),
                        sessionState = session
                    )
                    when (decision) {
                        is AutoTradeDecision.Blocked -> {
                            signalRepo.logExecutionAttempt(decision.logItem)
                            _inAppStatusNote.value = decision.reason
                            if (decision.triggersSessionLossLock) {
                                prefsRepo.setAutoTradeEnabled(false)
                            }
                        }
                        is AutoTradeDecision.ManualConfirmationRequired -> {
                            signalRepo.logExecutionAttempt(decision.logItem)
                            _inAppManualConfirm.value = decision
                            _inAppStatusNote.value = "Manual confirmation required"
                        }
                        is AutoTradeDecision.ReadyForDemoExecution -> {
                            if (_inAppPendingDemoTrade.value == null) {
                                val now = System.currentTimeMillis()
                                val trade = DemoTradeManager.createPendingDemoTrade(
                                    signal = result,
                                    amountUsd = decision.logItem.amountUsd,
                                    openedAtMillis = now
                                )
                                prefsRepo.recordTradeOpened(result.assetName, now)
                                signalRepo.logExecutionAttempt(decision.logItem)
                                _inAppPendingDemoTrade.value = trade
                                _inAppStatusNote.value = "Demo ${result.direction.actionTitle} $${String.format("%.2f", trade.amountUsd)} opened"
                            }
                        }
                        is AutoTradeDecision.ReadyForAuthorizedBroker -> {
                            prefsRepo.recordTradeOpened(result.assetName, System.currentTimeMillis())
                            signalRepo.logExecutionAttempt(decision.logItem)
                            _inAppStatusNote.value = "Authorized broker order dispatched"
                        }
                    }
                } else if (result.direction == SignalDirection.WAIT || result.direction == SignalDirection.NO_TRADE) {
                    _inAppStatusNote.value = "Monitoring chart silently for clean UP / DOWN setup..."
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

    fun settleInAppDemoTrade(exitPrice: Double) {
        val trade = _inAppPendingDemoTrade.value ?: return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val settings = prefsRepo.userSettings.first()
            val settlement = DemoTradeManager.settleDemoTrade(trade, exitPrice)
            if (trade.id > 0L) {
                signalRepo.evaluateAgainstMarketPrice(trade.id, exitPrice)
            }
            val updated = prefsRepo.recordTradeSettled(
                pnlDeltaUsd = settlement.pnlDeltaUsd,
                isWin = settlement.isWin,
                isLoss = settlement.isLoss,
                settledAtMillis = now,
                sessionLossLimitUsd = settings.dailyLossLimitUsd
            )
            signalRepo.logExecutionAttempt(
                ExecutionLogItem(
                    timestampMillis = now,
                    assetName = trade.assetName,
                    expiryLabel = trade.expiryLabel,
                    signalDirection = "${trade.direction.actionTitle} (DEMO)",
                    amountUsd = trade.amountUsd,
                    status = "DEMO_${settlement.outcome}",
                    reason = "Demo trade settled ${settlement.outcome} (${String.format("%+.2f", settlement.pnlDeltaUsd)} USD)"
                )
            )
            _inAppPendingDemoTrade.value = null
            _inAppStatusNote.value = if (updated.sessionLossLimitReached) {
                "SESSION LOSS LIMIT REACHED"
            } else {
                "Demo ${settlement.outcome} (${String.format("%+.2f", settlement.pnlDeltaUsd)})"
            }
        }
    }

    fun confirmInAppManualRealTrade(prompt: AutoTradeDecision.ManualConfirmationRequired) {
        viewModelScope.launch {
            signalRepo.logExecutionAttempt(
                prompt.logItem.copy(
                    status = "MANUAL_REAL_CONFIRMED",
                    reason = "User logged manual confirmation for ${prompt.mappedActionLabel} on ${prompt.logItem.assetName}"
                )
            )
            _inAppManualConfirm.value = null
            _inAppStatusNote.value = "Manual trade confirmation logged"
        }
    }

    fun dismissInAppManualRealTrade() {
        _inAppManualConfirm.value = null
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

    fun setRealMoneyConfirmed(confirmed: Boolean) {
        viewModelScope.launch { prefsRepo.setRealMoneyConfirmed(confirmed) }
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

    fun setMinAutoTradeSignalStrength(score: Int) {
        viewModelScope.launch { prefsRepo.setMinAutoTradeSignalStrength(score) }
    }

    fun startNewAutoTradeSession() {
        viewModelScope.launch {
            prefsRepo.startNewAutoTradeSession()
            _inAppPendingDemoTrade.value = null
            _inAppStatusNote.value = "New session ready ($0.00 P/L)"
        }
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
