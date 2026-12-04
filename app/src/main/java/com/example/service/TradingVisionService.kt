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
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ScanStage
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import com.example.domain.trading.AutoTradeDecision
import com.example.domain.trading.AutoTradeGuard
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
    private var countdownJob: Job? = null
    private var lastCountdownVerifyTimestamp = 0L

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
        startCountdownMonitorLoop()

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
        countdownJob?.cancel()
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
                val errorMessage by SessionCoordinator.errorMessage.collectAsState()
                val settings by prefsRepository.userSettings.collectAsState(initial = UserSettings())

                FloatingAnalysisPanel(
                    progress = progress,
                    isScanning = isScanning,
                    isPaused = isPaused,
                    latestResult = latestResult,
                    errorMessage = errorMessage,
                    settings = settings,
                    onScanNow = { triggerChartScan() },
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
                    onDismissResultOk = {
                        updatePanelFocusability(false)
                        minimizePanel()
                    },
                    onManualCorrection = { asset, tf, expiry ->
                        applyManualCorrection(asset, tf, expiry)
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

    private fun applyManualCorrection(
        manualAsset: String?,
        manualTimeframe: ChartTimeframe?,
        manualExpiry: String?
    ) {
        val current = SessionCoordinator.latestResult.value ?: return
        serviceScope.launch {
            val updated = signalEngine.reEvaluateWithManualCorrection(
                previous = current,
                context = signalEngine.latestEvaluationContext,
                manualAsset = manualAsset,
                manualTimeframe = manualTimeframe,
                manualExpiry = manualExpiry
            )
            SessionCoordinator.setLatestResult(updated)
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
            triggerChartScan()
        }
    }

    private fun cancelActiveScan() {
        activeScanJob?.cancel()
        detachLaserOverlay()
        SessionCoordinator.setScanning(false)
        SessionCoordinator.updateProgress(AnalysisProgress(ScanStage.IDLE, "Scan cancelled by user"))
    }

    private fun triggerChartScan() {
        if (SessionCoordinator.isScanning.value || SessionCoordinator.isPaused.value) return
        if (mediaProjection == null || imageReader == null) {
            SessionCoordinator.setError("Screen capture session not active. Tap START AI in AI Trading Vision to re-authorize.")
            return
        }
        activeScanJob?.cancel()
        activeScanJob = serviceScope.launch {
            SessionCoordinator.setScanning(true)
            SessionCoordinator.setError(null)
            SessionCoordinator.updateProgress(
                AnalysisProgress(ScanStage.CAPTURING, "Capturing clean chart frame...")
            )
            var capturedBitmap: Bitmap? = null
            try {
                // Temporarily hide overlays to grab unobstructed trading chart pixels
                panelView?.visibility = View.INVISIBLE
                orbView?.visibility = View.INVISIBLE
                laserView?.visibility = View.INVISIBLE
                delay(140)
                capturedBitmap = captureLatestScreenBitmapWithRetry()
                val captureTime = System.currentTimeMillis()

                // Show orb, compact HUD panel, AND full-chart colorful neon laser animation immediately
                orbView?.visibility = View.VISIBLE
                panelView?.visibility = View.VISIBLE
                val settings = prefsRepository.userSettings.first()
                if (settings.scanningAnimationEnabled) {
                    attachLaserOverlay()
                }

                if (capturedBitmap == null) {
                    SessionCoordinator.setError("No screen frame ready yet. Open your chart in Chrome/broker app and tap RETRY SCAN.")
                    return@launch
                }

                val result = signalEngine.analyzeChartBitmap(
                    rawBitmap = capturedBitmap,
                    frameCapturedAtMillis = captureTime,
                    modelProfile = settings.primaryModel,
                    secondaryVerificationEnabled = settings.secondaryVerificationEnabled,
                    isDemoMode = settings.isDemoMode,
                    onProgress = { progress ->
                        SessionCoordinator.updateProgress(progress)
                    }
                )
                SessionCoordinator.setLatestResult(result)

                // Evaluate Auto Trade safety gate & log attempt (never executes without verified authorized broker API)
                if (settings.autoTradeEnabled) {
                    val decision = AutoTradeGuard.evaluateExecution(
                        signal = result,
                        settings = settings,
                        todayLossUsd = 0.0,
                        lastOrderTimestampMillis = null,
                        lastOrderAsset = null
                    )
                    when (decision) {
                        is AutoTradeDecision.Blocked -> signalRepository.logExecutionAttempt(decision.logItem)
                        is AutoTradeDecision.ReadyForAuthorizedBroker -> signalRepository.logExecutionAttempt(decision.logItem)
                    }
                }

                if (settings.signalSoundEnabled &&
                    result.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN)
                ) {
                    playSignalCompletionChime()
                }
                if (settings.signalNotificationsEnabled) {
                    postSignalNotification(result)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Live chart scan failed", e)
                SessionCoordinator.setError(e.localizedMessage ?: "Chart analysis failed. Check connectivity.")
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

    private fun startCountdownMonitorLoop() {
        countdownJob?.cancel()
        countdownJob = serviceScope.launch {
            while (isActive) {
                delay(2200L)
                if (SessionCoordinator.isPaused.value || SessionCoordinator.isScanning.value) continue
                val settings = prefsRepository.userSettings.first()
                if (!settings.autoFinalVerifyAtTwoSeconds) continue

                val frame = captureLatestScreenBitmap() ?: continue
                try {
                    val ocr = ocrMonitor.extractLabels(frame)
                    val countdown = ocr.countdown
                    SessionCoordinator.setCountdownMonitorLabel(countdown.rawLabel)
                    val now = System.currentTimeMillis()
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
