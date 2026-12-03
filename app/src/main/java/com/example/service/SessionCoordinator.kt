package com.example.service

import com.example.domain.model.AnalysisProgress
import com.example.domain.model.ScanStage
import com.example.domain.model.TradingSignalResult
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

    private val _latestResult = MutableStateFlow<TradingSignalResult?>(null)
    val latestResult: StateFlow<TradingSignalResult?> = _latestResult.asStateFlow()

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
            _countdownMonitorLabel.value = null
            _analysisProgress.value = AnalysisProgress(ScanStage.IDLE, "Capture session stopped")
        }
    }

    fun setPaused(paused: Boolean) {
        _isPaused.value = paused
        if (paused) {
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
        }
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
