package com.example.service

import com.example.domain.model.AnalysisProgress
import com.example.domain.model.PendingDemoTrade
import com.example.domain.model.ScanStage
import com.example.domain.model.TradeExecutionRecord
import com.example.domain.model.TradingSignalResult
import com.example.domain.trading.AutoTradeDecision
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object SessionCoordinator {
    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _isPanelOpen = MutableStateFlow(false)
    val isPanelOpen: StateFlow<Boolean> = _isPanelOpen.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _analysisProgress = MutableStateFlow(AnalysisProgress())
    val analysisProgress: StateFlow<AnalysisProgress> = _analysisProgress.asStateFlow()

    // Stores ONLY valid directional UP / DOWN signals for the clean main display
    private val _latestResult = MutableStateFlow<TradingSignalResult?>(null)
    val latestResult: StateFlow<TradingSignalResult?> = _latestResult.asStateFlow()

    // Stores ALL scan results silently in the background (including WAIT / NO_TRADE) for hidden VIEW DETAILS
    private val _latestDiagnosticResult = MutableStateFlow<TradingSignalResult?>(null)
    val latestDiagnosticResult: StateFlow<TradingSignalResult?> = _latestDiagnosticResult.asStateFlow()

    private val _isBackgroundMonitoring = MutableStateFlow(false)
    val isBackgroundMonitoring: StateFlow<Boolean> = _isBackgroundMonitoring.asStateFlow()

    private val _monitoringStatusMessage = MutableStateFlow<String?>(null)
    val monitoringStatusMessage: StateFlow<String?> = _monitoringStatusMessage.asStateFlow()

    private val _pendingDemoTrade = MutableStateFlow<PendingDemoTrade?>(null)
    val pendingDemoTrade: StateFlow<PendingDemoTrade?> = _pendingDemoTrade.asStateFlow()

    private val _latestExecutionRecord = MutableStateFlow<TradeExecutionRecord?>(null)
    val latestExecutionRecord: StateFlow<TradeExecutionRecord?> = _latestExecutionRecord.asStateFlow()

    private val _manualConfirmPrompt = MutableStateFlow<AutoTradeDecision.ManualConfirmationRequired?>(null)
    val manualConfirmPrompt: StateFlow<AutoTradeDecision.ManualConfirmationRequired?> = _manualConfirmPrompt.asStateFlow()

    private val _autoTradeStatusNote = MutableStateFlow<String?>(null)
    val autoTradeStatusNote: StateFlow<String?> = _autoTradeStatusNote.asStateFlow()

    private val _currentDetectedAsset = MutableStateFlow("Scanning...")
    val currentDetectedAsset: StateFlow<String> = _currentDetectedAsset.asStateFlow()

    private val _currentDetectedTimeframe = MutableStateFlow("--")
    val currentDetectedTimeframe: StateFlow<String> = _currentDetectedTimeframe.asStateFlow()

    private val _currentDetectedExpiry = MutableStateFlow("--")
    val currentDetectedExpiry: StateFlow<String> = _currentDetectedExpiry.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _countdownMonitorLabel = MutableStateFlow<String?>(null)
    val countdownMonitorLabel: StateFlow<String?> = _countdownMonitorLabel.asStateFlow()

    private val _selectedDetailSignalId = MutableStateFlow<Long?>(null)
    val selectedDetailSignalId: StateFlow<Long?> = _selectedDetailSignalId.asStateFlow()

    fun setServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
        if (!running) {
            _isScanning.value = false
            _isPanelOpen.value = false
            _isPaused.value = false
            _isBackgroundMonitoring.value = false
            _monitoringStatusMessage.value = null
            _countdownMonitorLabel.value = null
            _manualConfirmPrompt.value = null
            _analysisProgress.value = AnalysisProgress(ScanStage.IDLE, "Capture session stopped")
        }
    }

    fun setPaused(paused: Boolean) {
        _isPaused.value = paused
        if (paused) {
            _isBackgroundMonitoring.value = false
            _analysisProgress.value = AnalysisProgress(ScanStage.PAUSED, "Analysis paused by user")
        } else if (!_isScanning.value) {
            _analysisProgress.value = AnalysisProgress(ScanStage.IDLE, "Ready to scan")
        }
    }

    fun setPanelOpen(open: Boolean) {
        _isPanelOpen.value = open
    }

    fun setScanning(scanning: Boolean) {
        _isScanning.value = scanning
    }

    fun updateProgress(progress: AnalysisProgress) {
        _analysisProgress.value = progress
        if (progress.countdown.rawLabel != null) {
            _countdownMonitorLabel.value = progress.countdown.rawLabel
        }
    }

    fun setCountdownMonitorLabel(label: String?) {
        _countdownMonitorLabel.value = label
    }

    fun setLatestResult(result: TradingSignalResult?) {
        _latestResult.value = result
        if (result != null) {
            _errorMessage.value = null
            _isBackgroundMonitoring.value = false
            _monitoringStatusMessage.value = null
        }
    }

    fun setLatestDiagnosticResult(result: TradingSignalResult?) {
        _latestDiagnosticResult.value = result
        if (result != null) {
            _currentDetectedAsset.value = result.assetName
            _currentDetectedTimeframe.value = result.timeframe?.code ?: result.detectedTimeframeLabel
            _currentDetectedExpiry.value = result.detectedExpiryLabel
            _errorMessage.value = null
        }
    }

    fun setBackgroundMonitoring(monitoring: Boolean, message: String? = null) {
        _isBackgroundMonitoring.value = monitoring
        _monitoringStatusMessage.value = message
    }

    fun setPendingDemoTrade(trade: PendingDemoTrade?) {
        _pendingDemoTrade.value = trade
    }

    fun setLatestExecutionRecord(record: TradeExecutionRecord?) {
        _latestExecutionRecord.value = record
    }

    fun setManualConfirmPrompt(prompt: AutoTradeDecision.ManualConfirmationRequired?) {
        _manualConfirmPrompt.value = prompt
    }

    fun setAutoTradeStatusNote(note: String?) {
        _autoTradeStatusNote.value = note
    }

    fun setError(message: String?) {
        _errorMessage.value = message
        if (message != null) {
            _analysisProgress.value = AnalysisProgress(ScanStage.ERROR, message)
        }
    }

    fun requestOpenSignalDetail(signalId: Long) {
        _selectedDetailSignalId.value = signalId
    }

    fun consumeOpenSignalDetail() {
        _selectedDetailSignalId.value = null
    }
}
