package com.example.service

import com.example.domain.model.AnalysisProgress
import com.example.domain.model.OverlayScanState
import com.example.domain.model.PendingDemoTrade
import com.example.domain.model.ScanStage
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradeExecutionRecord
import com.example.domain.model.TradingSignalResult
import com.example.domain.trading.AutoTradeDecision
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

object SessionCoordinator {
    private val scanIdSequence = AtomicLong(0L)

    private val _overlayState = MutableStateFlow(OverlayScanState.IDLE)
    val overlayState: StateFlow<OverlayScanState> = _overlayState.asStateFlow()

    private val _currentScanId = MutableStateFlow(0L)
    val currentScanId: StateFlow<Long> = _currentScanId.asStateFlow()

    private val _nonBlockingError = MutableStateFlow<String?>(null)
    val nonBlockingError: StateFlow<String?> = _nonBlockingError.asStateFlow()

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

    // Stores ONLY validated directional UP / DOWN signals for the clean main display
    private val _latestResult = MutableStateFlow<TradingSignalResult?>(null)
    val latestResult: StateFlow<TradingSignalResult?> = _latestResult.asStateFlow()

    // Stores ALL scan results silently in the background for VIEW ANALYSIS / Diagnostics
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

    /**
     * Immediately resets any stale previous signal/error and starts a fresh scan with a unique scanId.
     */
    fun beginNewScan(): Long {
        val nextId = scanIdSequence.incrementAndGet()
        _currentScanId.value = nextId
        _overlayState.value = OverlayScanState.SCANNING
        _isScanning.value = true
        _latestResult.value = null
        _errorMessage.value = null
        _nonBlockingError.value = null
        _manualConfirmPrompt.value = null
        _analysisProgress.value = AnalysisProgress(ScanStage.CAPTURING, "Capturing clean live chart...")
        return nextId
    }

    fun markAnalyzing(scanId: Long) {
        if (_currentScanId.value != scanId) return
        _overlayState.value = OverlayScanState.ANALYZING
    }

    fun completeWithSignal(scanId: Long, result: TradingSignalResult): Boolean {
        if (_currentScanId.value != scanId) return false
        _latestDiagnosticResult.value = result
        _currentDetectedAsset.value = result.assetName
        _currentDetectedTimeframe.value = result.timeframe?.code ?: result.detectedTimeframeLabel
        _currentDetectedExpiry.value = result.detectedExpiryLabel
        _isScanning.value = false
        _isBackgroundMonitoring.value = false
        _monitoringStatusMessage.value = null

        val isValidatedSignal = result.isConfirmedEntrySetup &&
            (result.direction == SignalDirection.BUY_UP || result.direction == SignalDirection.SELL_DOWN)

        return if (isValidatedSignal) {
            _errorMessage.value = null
            _nonBlockingError.value = null
            _latestResult.value = result
            _overlayState.value = if (result.direction == SignalDirection.BUY_UP) {
                OverlayScanState.SIGNAL_UP
            } else {
                OverlayScanState.SIGNAL_DOWN
            }
            _isPanelOpen.value = true
            true
        } else {
            _latestResult.value = null
            val reason = result.shortDecisionReason.ifBlank {
                "No clean setup — tap logo to scan again"
            }
            _errorMessage.value = reason
            _nonBlockingError.value = reason
            _overlayState.value = OverlayScanState.IDLE
            _isPanelOpen.value = false
            false
        }
    }

    fun completeInconclusive(scanId: Long, reason: String, diagnosticResult: TradingSignalResult? = null) {
        if (_currentScanId.value != scanId) return
        if (diagnosticResult != null) {
            setLatestDiagnosticResult(diagnosticResult)
        }
        _latestResult.value = null
        _isScanning.value = false
        _isPanelOpen.value = false
        _errorMessage.value = reason
        _nonBlockingError.value = reason
        _overlayState.value = OverlayScanState.IDLE
    }

    fun beginCollapsing(scanId: Long): Boolean {
        if (_currentScanId.value != scanId) return false
        if (_overlayState.value != OverlayScanState.SIGNAL_UP && _overlayState.value != OverlayScanState.SIGNAL_DOWN) {
            return false
        }
        _overlayState.value = OverlayScanState.COLLAPSING
        return true
    }

    fun finishCollapseToIdle(scanId: Long): Boolean {
        if (_currentScanId.value != scanId) return false
        _latestResult.value = null
        _isPanelOpen.value = false
        _isScanning.value = false
        _overlayState.value = OverlayScanState.IDLE
        _analysisProgress.value = AnalysisProgress(ScanStage.IDLE, "Ready to scan")
        return true
    }

    fun clearNonBlockingError(scanId: Long) {
        if (_currentScanId.value == scanId) {
            _nonBlockingError.value = null
        }
    }

    fun setServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
        if (!running) {
            scanIdSequence.incrementAndGet()
            _currentScanId.value = scanIdSequence.get()
            _overlayState.value = OverlayScanState.IDLE
            _isScanning.value = false
            _isPanelOpen.value = false
            _isPaused.value = false
            _latestResult.value = null
            _nonBlockingError.value = null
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
        if (!scanning && (_overlayState.value == OverlayScanState.SCANNING || _overlayState.value == OverlayScanState.ANALYZING)) {
            if (_latestResult.value == null) {
                _overlayState.value = OverlayScanState.IDLE
            }
        }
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
            _nonBlockingError.value = null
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
        _nonBlockingError.value = message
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
