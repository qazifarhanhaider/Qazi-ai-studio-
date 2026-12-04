package com.example.service

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.RingtoneManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.R
import com.example.ai.FirebaseBootstrap
import com.example.data.local.SignalRepository
import com.example.data.local.TradingVisionDatabase
import com.example.data.preferences.UserPreferencesRepository
import com.example.domain.analysis.ChartOcrAnalyzer
import com.example.domain.analysis.TradingSignalEngine
import com.example.domain.model.AnalysisProgress
import com.example.domain.model.AutoTradeSessionState
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ExecutionLogItem
import com.example.domain.model.ScanStage
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.domain.trading.AutoTradeGuard
import com.example.domain.trading.DemoTradeManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TradingVisionService : Service() {

    companion object {
        private const val TAG = "TradingVisionService"
        private const val CHANNEL_ID = "trading_vision_capture_channel"
        private const val SIGNAL_CHANNEL_ID = "trading_vision_signal_alerts"
        private const val NOTIFICATION_ID = 4091
        private const val SIGNAL_NOTIFICATION_ID = 4092
        private const val SILENT_RESCAN_INTERVAL_MS = 3_600L

        const val ACTION_START = "com.example.action.START_FLOATING_VISION"
        const val ACTION_STOP = "com.example.action.STOP_FLOATING_VISION"
        const val ACTION_TRIGGER_SCAN = "com.example.action.TRIGGER_SCAN"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private lateinit var prefsRepository: UserPreferencesRepository
    private lateinit var signalRepository: SignalRepository
    private lateinit var signalEngine: TradingSignalEngine
    private val ocrMonitor = ChartOcrAnalyzer()

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var orbView: ComposeView? = null
    private var orbLayoutParams: WindowManager.LayoutParams? = null
    private var orbLifecycleOwner: OverlayLifecycleOwner? = null

    private var laserView: ComposeView? = null
    private var laserLifecycleOwner: OverlayLifecycleOwner? = null

    private var panelView: ComposeView? = null
    private var panelLayoutParams: WindowManager.LayoutParams? = null
    private var panelLifecycleOwner: OverlayLifecycleOwner? = null

    private var screenWidth = 1080
    private var screenHeight = 1920
    private var screenDensity = 320

    private var activeScanJob: Job? = null
    private var monitorLoopJob: Job? = null
    private var lastCountdownVerifyTimestamp = 0L
    private var lastSilentScanTimestamp = 0L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.w(TAG, "MediaProjection stopped by Android system")
            SessionCoordinator.setError("Screen capture stopped by system.")
            stopSelfCleanly()
        }
    }

    override fun onCreate() {
        super.onCreate()
        FirebaseBootstrap.ensureFirebaseInitialized(applicationContext)
        FirebaseBootstrap.ensureAppCheckConfiguredIfNeeded(applicationContext)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        prefsRepository = UserPreferencesRepository(applicationContext)
        val db = TradingVisionDatabase.getInstance(applicationContext)
        signalRepository = SignalRepository(db.signalDao(), db.executionLogDao())
        signalEngine = TradingSignalEngine(signalRepository, applicationContext)
        createNotificationChannels()
        updateDisplayMetrics()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            ACTION_TRIGGER_SCAN -> {
                if (mediaProjection != null) {
                    openPanelAndScan()
                } else {
                    SessionCoordinator.setError("Screen capture session expired. Open AI Trading Vision and tap START AI.")
                }
                return START_NOT_STICKY
            }
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            Log.e(TAG, "Missing valid MediaProjection consent; refusing to start foreground service")
            SessionCoordinator.setServiceRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildForegroundNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Foreground service start rejected by OS", e)
            SessionCoordinator.setError("Screen capture permission expired. Please restart AI.")
            SessionCoordinator.setServiceRunning(false)
            stopSelf()
            return START_NOT_STICKY
        }

        val projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, resultData)
        if (projection == null) {
            SessionCoordinator.setError("Unable to obtain MediaProjection session.")
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        mediaProjection?.unregisterCallback(projectionCallback)
        mediaProjection = projection
        projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

        setupVirtualDisplay()
        attachOrbOverlay()
        SessionCoordinator.setServiceRunning(true)
        SessionCoordinator.setError(null)
        startBackgroundMonitorLoop()

        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateDisplayMetrics()
        if (mediaProjection != null) {
            setupVirtualDisplay()
        }
    }

    override fun onDestroy() {
        cleanupOverlaysAndProjection()
        SessionCoordinator.setServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopSelfCleanly() {
        cleanupOverlaysAndProjection()
        SessionCoordinator.setServiceRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanupOverlaysAndProjection() {
        activeScanJob?.cancel()
        monitorLoopJob?.cancel()
        detachLaserOverlay()
        detachPanelOverlay()
        detachOrbOverlay()
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.unregisterCallback(projectionCallback)
        mediaProjection?.stop()
        mediaProjection = null
    }

    private fun updateDisplayMetrics() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            screenWidth = bounds.width().coerceAtLeast(360)
            screenHeight = bounds.height().coerceAtLeast(640)
            screenDensity = resources.configuration.densityDpi
        } else {
            val metrics = resources.displayMetrics
            screenWidth = metrics.widthPixels.coerceAtLeast(360)
            screenHeight = metrics.heightPixels.coerceAtLeast(640)
            screenDensity = metrics.densityDpi
        }
    }

    private fun setupVirtualDisplay() {
        virtualDisplay?.release()
        imageReader?.close()

        val maxDim = 1080
        val scale = if (screenWidth > maxDim) maxDim.toFloat() / screenWidth.toFloat() else 1f
        val capW = (screenWidth * scale).toInt().coerceAtLeast(360)
        val capH = (screenHeight * scale).toInt().coerceAtLeast(640)

        val reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "AITradingVisionCapture",
            capW,
            capH,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            Handler(Looper.getMainLooper())
        )
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun attachOrbOverlay() {
        if (orbView != null) return

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenWidth * 0.78f).toInt()
            y = (screenHeight * 0.25f).toInt()
        }

        val owner = OverlayLifecycleOwner().apply { onCreate() }
        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val isScanning by SessionCoordinator.isScanning.collectAsState()
                val isPaused by SessionCoordinator.isPaused.collectAsState()
                val countdownLabel by SessionCoordinator.countdownMonitorLabel.collectAsState()
                FloatingOrbLogo(
                    isScanning = isScanning,
                    isPaused = isPaused,
                    countdownLabel = countdownLabel,
                    onDrag = { dx, dy ->
                        params.x = (params.x + dx.toInt()).coerceIn(0, (screenWidth - 120).coerceAtLeast(0))
                        params.y = (params.y + dy.toInt()).coerceIn(48, (screenHeight - 160).coerceAtLeast(48))
                        runCatching { windowManager.updateViewLayout(this, params) }
                    },
                    onTap = {
                        if (SessionCoordinator.isPanelOpen.value) {
                            minimizePanel()
                        } else {
                            openPanelAndScan()
                        }
                    }
                )
            }
        }

        orbLayoutParams = params
        orbLifecycleOwner = owner
        orbView = composeView
        runCatching { windowManager.addView(composeView, params) }
            .onFailure { Log.e(TAG, "Failed to attach orb overlay", it) }
    }

    private fun detachOrbOverlay() {
        orbView?.let { runCatching { windowManager.removeView(it) } }
        orbLifecycleOwner?.onDestroy()
        orbView = null
        orbLifecycleOwner = null
        orbLayoutParams = null
    }

    private fun attachLaserOverlay() {
        if (laserView != null) {
            laserView?.visibility = View.VISIBLE
            return
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        val owner = OverlayLifecycleOwner().apply { onCreate() }
        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val progress by SessionCoordinator.analysisProgress.collectAsState()
                val settings by prefsRepository.userSettings.collectAsState(initial = UserSettings())
                if (settings.scanningAnimationEnabled) {
                    ChartLaserScanningOverlay(
                        progress = progress,
                        beamIntensity = settings.laserBeamIntensity,
                        particlesEnabled = settings.laserParticlesEnabled
                    )
                }
            }
        }

        laserLifecycleOwner = owner
        laserView = composeView
        runCatching { windowManager.addView(composeView, params) }
            .onFailure { Log.e(TAG, "Failed to attach full-chart laser overlay", it) }
    }

    private fun detachLaserOverlay() {
        laserView?.let { runCatching { windowManager.removeView(it) } }
        laserLifecycleOwner?.onDestroy()
        laserView = null
        laserLifecycleOwner = null
    }

    private fun attachPanelOverlay() {
        if (panelView != null) {
            panelView?.visibility = View.VISIBLE
            SessionCoordinator.setPanelOpen(true)
            return
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 48
        }

        val owner = OverlayLifecycleOwner().apply { onCreate() }
        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val progress by SessionCoordinator.analysisProgress.collectAsState()
                val isScanning by SessionCoordinator.isScanning.collectAsState()
                val isPaused by SessionCoordinator.isPaused.collectAsState()
                val latestResult by SessionCoordinator.latestResult.collectAsState()
                val latestDiagnosticResult by SessionCoordinator.latestDiagnosticResult.collectAsState()
                val isBackgroundMonitoring by SessionCoordinator.isBackgroundMonitoring.collectAsState()
                val monitoringMessage by SessionCoordinator.monitoringStatusMessage.collectAsState()
                val pendingDemoTrade by SessionCoordinator.pendingDemoTrade.collectAsState()
                val manualConfirmPrompt by SessionCoordinator.manualConfirmPrompt.collectAsState()
                val autoTradeStatusNote by SessionCoordinator.autoTradeStatusNote.collectAsState()
                val currentAsset by SessionCoordinator.currentDetectedAsset.collectAsState()
                val currentTimeframe by SessionCoordinator.currentDetectedTimeframe.collectAsState()
                val currentExpiry by SessionCoordinator.currentDetectedExpiry.collectAsState()
                val errorMessage by SessionCoordinator.errorMessage.collectAsState()
                val settings by prefsRepository.userSettings.collectAsState(initial = UserSettings())
                val rawSession by prefsRepository.autoTradeSession.collectAsState(initial = AutoTradeSessionState())
                val enrichedSession = rawSession.copy(
                    currentAsset = currentAsset,
                    currentTimeframe = currentTimeframe,
                    currentExpiry = currentExpiry,
                    nextSignalStatus = autoTradeStatusNote ?: monitoringMessage ?: "Monitoring chart..."
                )

                FloatingAnalysisPanel(
                    progress = progress,
                    isScanning = isScanning,
                    isPaused = isPaused,
                    latestResult = latestResult,
                    latestDiagnosticResult = latestDiagnosticResult,
                    isBackgroundMonitoring = isBackgroundMonitoring,
                    monitoringMessage = monitoringMessage,
                    pendingDemoTrade = pendingDemoTrade,
                    manualConfirmPrompt = manualConfirmPrompt,
                    errorMessage = errorMessage,
                    settings = settings,
                    sessionState = enrichedSession,
                    onTryAgain = {
                        SessionCoordinator.setLatestResult(null)
                        SessionCoordinator.setBackgroundMonitoring(false, null)
                        triggerChartScan(silentBackground = false)
                    },
                    onCancelScan = { cancelActiveScan() },
                    onTogglePause = {
                        SessionCoordinator.setPaused(!SessionCoordinator.isPaused.value)
                    },
                    onMinimize = { minimizePanel() },
                    onStopService = { stopSelfCleanly() },
                    onViewDetails = { signalId ->
                        SessionCoordinator.requestOpenSignalDetail(signalId)
                        updatePanelFocusability(false)
                        minimizePanel()
                        val openAppIntent = Intent(this@TradingVisionService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        startActivity(openAppIntent)
                    },
                    onUpdateTradeAmount = { amount ->
                        serviceScope.launch { prefsRepository.setMaxTradeAmount(amount) }
                    },
                    onUpdateLossLimit = { limit ->
                        serviceScope.launch { prefsRepository.setDailyLossLimit(limit) }
                    },
                    onToggleAutoTrade = { enabled ->
                        serviceScope.launch {
                            prefsRepository.setAutoTradeEnabled(enabled)
                            if (!enabled) {
                                SessionCoordinator.setManualConfirmPrompt(null)
                                SessionCoordinator.setAutoTradeStatusNote("Auto Trade turned OFF")
                            } else {
                                SessionCoordinator.setAutoTradeStatusNote("Auto Trade active — monitoring setups")
                            }
                        }
                    },
                    onConfirmRealMoney = { confirmed ->
                        serviceScope.launch { prefsRepository.setRealMoneyConfirmed(confirmed) }
                    },
                    onUpdateMinSignalStrength = { score ->
                        serviceScope.launch { prefsRepository.setMinAutoTradeSignalStrength(score) }
                    },
                    onStartNewAutoTradeSession = {
                        serviceScope.launch {
                            prefsRepository.startNewAutoTradeSession()
                            SessionCoordinator.setAutoTradeStatusNote("New session started ($0.00 P/L)")
                        }
                    },
                    onEmergencyStopAutoTrade = {
                        serviceScope.launch {
                            prefsRepository.setAutoTradeEnabled(false)
                            SessionCoordinator.setPendingDemoTrade(null)
                            SessionCoordinator.setManualConfirmPrompt(null)
                            SessionCoordinator.setAutoTradeStatusNote("STOPPED by user")
                            signalRepository.logExecutionAttempt(
                                ExecutionLogItem(
                                    timestampMillis = System.currentTimeMillis(),
                                    assetName = currentAsset,
                                    expiryLabel = currentExpiry,
                                    signalDirection = "STOP",
                                    amountUsd = 0.0,
                                    status = "EMERGENCY_STOP",
                                    reason = "STOP AUTO TRADE triggered from floating overlay"
                                )
                            )
                        }
                    },
                    onConfirmManualRealTrade = { prompt ->
                        serviceScope.launch {
                            signalRepository.logExecutionAttempt(
                                prompt.logItem.copy(
                                    status = "MANUAL_REAL_CONFIRMED",
                                    reason = "User confirmed manual execution alert: ${prompt.mappedActionLabel} on ${prompt.logItem.assetName}"
                                )
                            )
                            SessionCoordinator.setManualConfirmPrompt(null)
                            SessionCoordinator.setAutoTradeStatusNote("Manual confirmation logged — place trade in broker app")
                        }
                    },
                    onDismissManualRealTrade = {
                        SessionCoordinator.setManualConfirmPrompt(null)
                    },
                    onSetPanelFocusable = { focusable ->
                        updatePanelFocusability(focusable)
                    }
                )
            }
        }

        panelLayoutParams = params
        panelLifecycleOwner = owner
        panelView = composeView
        runCatching { windowManager.addView(composeView, params) }
            .onFailure { Log.e(TAG, "Failed to attach analysis panel overlay", it) }
        SessionCoordinator.setPanelOpen(true)
    }

    private fun minimizePanel() {
        updatePanelFocusability(false)
        panelView?.visibility = View.GONE
        SessionCoordinator.setPanelOpen(false)
    }

    private fun updatePanelFocusability(focusable: Boolean) {
        val params = panelLayoutParams ?: return
        val view = panelView ?: return
        val targetFlags = if (focusable) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (params.flags != targetFlags) {
            params.flags = targetFlags
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun detachPanelOverlay() {
        panelView?.let { runCatching { windowManager.removeView(it) } }
        panelLifecycleOwner?.onDestroy()
        panelView = null
        panelLifecycleOwner = null
        panelLayoutParams = null
        SessionCoordinator.setPanelOpen(false)
    }

    private fun openPanelAndScan() {
        attachPanelOverlay()
        if (!SessionCoordinator.isPaused.value && !SessionCoordinator.isScanning.value) {
            triggerChartScan(silentBackground = false)
        }
    }

    private fun cancelActiveScan() {
        activeScanJob?.cancel()
        detachLaserOverlay()
        SessionCoordinator.setScanning(false)
        SessionCoordinator.updateProgress(AnalysisProgress(ScanStage.IDLE, "Scan cancelled by user"))
    }

    private fun triggerChartScan(silentBackground: Boolean = false) {
        if (SessionCoordinator.isScanning.value || SessionCoordinator.isPaused.value) return
        if (mediaProjection == null || imageReader == null) {
            SessionCoordinator.setError("Screen capture session not active. Tap START AI in AI Trading Vision to re-authorize.")
            return
        }
        activeScanJob?.cancel()
        activeScanJob = serviceScope.launch {
            SessionCoordinator.setScanning(!silentBackground)
            SessionCoordinator.setError(null)
            if (!silentBackground) {
                SessionCoordinator.updateProgress(
                    AnalysisProgress(ScanStage.CAPTURING, "Capturing clean chart frame...")
                )
            }
            var capturedBitmap: Bitmap? = null
            try {
                // Temporarily hide overlays to grab unobstructed trading chart pixels
                panelView?.visibility = View.INVISIBLE
                orbView?.visibility = View.INVISIBLE
                laserView?.visibility = View.INVISIBLE
                delay(if (silentBackground) 90L else 140L)
                capturedBitmap = captureLatestScreenBitmapWithRetry()
                val captureTime = System.currentTimeMillis()
                lastSilentScanTimestamp = captureTime

                orbView?.visibility = View.VISIBLE
                if (SessionCoordinator.isPanelOpen.value) {
                    panelView?.visibility = View.VISIBLE
                }
                val settings = prefsRepository.userSettings.first()
                if (!silentBackground && settings.scanningAnimationEnabled) {
                    attachLaserOverlay()
                }

                if (capturedBitmap == null) {
                    if (!silentBackground) {
                        SessionCoordinator.setError("No screen frame ready yet. Open your chart in Chrome/broker app and tap RETRY SCAN.")
                    }
                    return@launch
                }

                val result = signalEngine.analyzeChartBitmap(
                    rawBitmap = capturedBitmap,
                    frameCapturedAtMillis = captureTime,
                    modelProfile = settings.primaryModel,
                    secondaryVerificationEnabled = settings.secondaryVerificationEnabled,
                    isDemoMode = settings.isDemoMode,
                    onProgress = { progress ->
                        if (!silentBackground) {
                            SessionCoordinator.updateProgress(progress)
                        }
                    }
                )

                // Always store full diagnostic snapshot silently for hidden VIEW DETAILS
                SessionCoordinator.setLatestDiagnosticResult(result)

                // Clean main result panel displays ONLY valid directional UP / DOWN signals
                if (result.direction == SignalDirection.BUY_UP || result.direction == SignalDirection.SELL_DOWN) {
                    SessionCoordinator.setLatestResult(result)
                    evaluateAndHandleAutoTrade(result, settings)
                } else {
                    // Never fabricate signals and do not pop a large WAIT card; continue silent monitoring
                    if (!silentBackground || SessionCoordinator.latestResult.value == null) {
                        SessionCoordinator.setLatestResult(null)
                        SessionCoordinator.setBackgroundMonitoring(
                            monitoring = true,
                            message = "Monitoring chart silently for clean UP / DOWN setup..."
                        )
                    }
                }

                if (settings.signalSoundEnabled &&
                    result.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN)
                ) {
                    playSignalCompletionChime()
                }
                if (settings.signalNotificationsEnabled &&
                    result.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN)
                ) {
                    postSignalNotification(result)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Live chart scan failed", e)
                if (!silentBackground) {
                    SessionCoordinator.setError(e.localizedMessage ?: "Chart analysis failed. Check connectivity.")
                }
            } finally {
                detachLaserOverlay()
                orbView?.visibility = View.VISIBLE
                if (SessionCoordinator.isPanelOpen.value) {
                    panelView?.visibility = View.VISIBLE
                }
                if (capturedBitmap != null && !capturedBitmap.isRecycled) {
                    capturedBitmap.recycle()
                }
                SessionCoordinator.setScanning(false)
            }
        }
    }

    private suspend fun evaluateAndHandleAutoTrade(
        result: TradingSignalResult,
        settings: UserSettings
    ) {
        if (!settings.autoTradeEnabled) return
        val session = prefsRepository.autoTradeSession.first()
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
                signalRepository.logExecutionAttempt(decision.logItem)
                SessionCoordinator.setAutoTradeStatusNote(decision.reason)
                if (decision.triggersSessionLossLock) {
                    prefsRepository.setAutoTradeEnabled(false)
                    SessionCoordinator.setAutoTradeStatusNote("SESSION LOSS LIMIT REACHED")
                }
            }
            is AutoTradeDecision.ManualConfirmationRequired -> {
                signalRepository.logExecutionAttempt(decision.logItem)
                SessionCoordinator.setManualConfirmPrompt(decision)
                SessionCoordinator.setAutoTradeStatusNote("Manual confirmation required for Real Money order")
            }
            is AutoTradeDecision.ReadyForDemoExecution -> {
                if (SessionCoordinator.pendingDemoTrade.value != null) {
                    SessionCoordinator.setAutoTradeStatusNote("Demo trade already open — awaiting expiry")
                    return
                }
                val now = System.currentTimeMillis()
                val trade = DemoTradeManager.createPendingDemoTrade(
                    signal = result,
                    amountUsd = decision.logItem.amountUsd,
                    openedAtMillis = now
                )
                prefsRepository.recordTradeOpened(result.assetName, now)
                signalRepository.logExecutionAttempt(decision.logItem)
                SessionCoordinator.setPendingDemoTrade(trade)
                SessionCoordinator.setAutoTradeStatusNote(
                    "DEMO ${result.direction.actionTitle} $${String.format("%.2f", trade.amountUsd)} opened (${trade.expiryLabel})"
                )
            }
            is AutoTradeDecision.ReadyForAuthorizedBroker -> {
                prefsRepository.recordTradeOpened(result.assetName, System.currentTimeMillis())
                signalRepository.logExecutionAttempt(decision.logItem)
                SessionCoordinator.setAutoTradeStatusNote("Authorized broker order dispatched")
            }
        }
    }

    private fun startBackgroundMonitorLoop() {
        monitorLoopJob?.cancel()
        monitorLoopJob = serviceScope.launch {
            while (isActive) {
                delay(2200L)
                if (SessionCoordinator.isPaused.value || SessionCoordinator.isScanning.value) continue
                val settings = prefsRepository.userSettings.first()
                val now = System.currentTimeMillis()

                // 1. Settle any active Demo Trade whose expiry has elapsed using live OCR screen price
                val pending = SessionCoordinator.pendingDemoTrade.value
                if (pending != null && now >= pending.settleAtMillis) {
                    val settleFrame = captureLatestScreenBitmap()
                    var exitPrice: Double? = null
                    if (settleFrame != null) {
                        try {
                            val ocr = ocrMonitor.extractLabels(settleFrame)
                            exitPrice = ocr.visiblePrices.lastOrNull()
                        } catch (_: Exception) {
                        } finally {
                            if (!settleFrame.isRecycled) settleFrame.recycle()
                        }
                    }
                    val resolvedExit = exitPrice ?: pending.entryPrice
                    val settlement = DemoTradeManager.settleDemoTrade(pending, resolvedExit)
                    if (pending.id > 0L) {
                        signalRepository.evaluateAgainstMarketPrice(pending.id, resolvedExit)
                    }
                    val updatedSession = prefsRepository.recordTradeSettled(
                        pnlDeltaUsd = settlement.pnlDeltaUsd,
                        isWin = settlement.isWin,
                        isLoss = settlement.isLoss,
                        settledAtMillis = now,
                        sessionLossLimitUsd = settings.dailyLossLimitUsd
                    )
                    signalRepository.logExecutionAttempt(
                        ExecutionLogItem(
                            timestampMillis = now,
                            assetName = pending.assetName,
                            expiryLabel = pending.expiryLabel,
                            signalDirection = "${pending.direction.actionTitle} (DEMO)",
                            amountUsd = pending.amountUsd,
                            status = "DEMO_${settlement.outcome}",
                            reason = "Demo trade settled ${settlement.outcome} (${String.format("%+.2f", settlement.pnlDeltaUsd)} USD)"
                        )
                    )
                    SessionCoordinator.setPendingDemoTrade(null)
                    if (updatedSession.sessionLossLimitReached) {
                        SessionCoordinator.setAutoTradeStatusNote("SESSION LOSS LIMIT REACHED")
                    } else {
                        SessionCoordinator.setAutoTradeStatusNote(
                            "Demo ${settlement.outcome} (${String.format("%+.2f", settlement.pnlDeltaUsd)}) • P/L ${String.format("%+.2f", updatedSession.cumulativeSessionPnlUsd)}"
                        )
                    }
                    continue
                }

                // 2. Countdown 2s monitor + Silent Background Monitoring loop
                val shouldSilentRescan = (settings.autoTradeEnabled || SessionCoordinator.isBackgroundMonitoring.value) &&
                    (now - lastSilentScanTimestamp) >= SILENT_RESCAN_INTERVAL_MS

                if (shouldSilentRescan) {
                    triggerChartScan(silentBackground = true)
                    continue
                }

                if (!settings.autoFinalVerifyAtTwoSeconds) continue

                val frame = captureLatestScreenBitmap() ?: continue
                try {
                    val ocr = ocrMonitor.extractLabels(frame)
                    val countdown = ocr.countdown
                    SessionCoordinator.setCountdownMonitorLabel(countdown.rawLabel)
                    if (countdown.isFinalTwoSecondsWindow && (now - lastCountdownVerifyTimestamp) > 8_000L) {
                        lastCountdownVerifyTimestamp = now
                        openPanelAndScan()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, "Countdown monitor tick skipped: ${e.message}")
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            }
        }
    }

    private suspend fun captureLatestScreenBitmapWithRetry(): Bitmap? {
        repeat(8) { attempt ->
            val bmp = captureLatestScreenBitmap()
            if (bmp != null) return bmp
            if (attempt == 3 && mediaProjection != null && virtualDisplay == null) {
                withContext(Dispatchers.Main.immediate) { setupVirtualDisplay() }
            }
            delay(65)
        }
        return null
    }

    private suspend fun captureLatestScreenBitmap(): Bitmap? = withContext(Dispatchers.Default) {
        val reader = imageReader ?: return@withContext null
        val image = reader.acquireLatestImage() ?: return@withContext null
        try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val raw = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            raw.copyPixelsFromBuffer(buffer)
            if (raw.width != image.width) {
                val cropped = Bitmap.createBitmap(raw, 0, 0, image.width, image.height)
                raw.recycle()
                cropped
            } else {
                raw
            }
        } finally {
            image.close()
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val fgChannel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
            }
            val alertChannel = NotificationChannel(
                SIGNAL_CHANNEL_ID,
                "Trading Signal Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Manual trading signal alerts when chart analysis completes."
            }
            manager.createNotificationChannel(fgChannel)
            manager.createNotificationChannel(alertChannel)
        }
    }

    private fun buildForegroundNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TradingVisionService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Floating AI active • Tap orb over chart to scan")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.stop_scanning), stopIntent)
            .build()
    }

    private fun postSignalNotification(result: TradingSignalResult) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val openIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(this, SIGNAL_CHANNEL_ID)
            .setContentTitle("${result.assetName}: ${result.signalStrengthLabel}")
            .setContentText("${result.detectedTimeframeLabel} • Score ${result.signalScore}/100 • ${result.marketTrend}")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(SIGNAL_NOTIFICATION_ID, notification)
    }

    private fun playSignalCompletionChime() {
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) ?: return
            RingtoneManager.getRingtone(applicationContext, uri)?.play()
        }
    }
}
