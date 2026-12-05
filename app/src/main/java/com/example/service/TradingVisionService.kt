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
import com.example.domain.analysis.TradingSignalEngine
import com.example.domain.model.AnalysisProgress
import com.example.domain.model.OverlayScanState
import com.example.domain.model.ScanStage
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Strictly Analysis-Only Foreground Overlay Service:
 * - Captures fresh unobstructed live screen pixels via MediaProjection on user orb tap
 * - Runs full candlestick + indicator + Gemini analysis bound to a monotonic scanId
 * - Displays clean UP/DOWN result panel and auto-collapses smoothly after exact 2,000 ms
 * - Restores the floating AI orb at its exact original (x, y) coordinates
 * - Shows a compact non-blocking error pill when chart data is inconclusive/unreadable
 */
class TradingVisionService : Service() {

    companion object {
        private const val TAG = "TradingVisionService"
        private const val CHANNEL_ID = "trading_vision_capture_channel"
        private const val SIGNAL_CHANNEL_ID = "trading_vision_signal_alerts"
        private const val NOTIFICATION_ID = 4091
        private const val SIGNAL_NOTIFICATION_ID = 4092

        private const val AUTO_COLLAPSE_DELAY_MS = 2_000L
        private const val COLLAPSE_ANIMATION_MS = 220L
        private const val ERROR_PILL_DURATION_MS = 2_400L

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

    private var errorPillView: ComposeView? = null
    private var errorPillLifecycleOwner: OverlayLifecycleOwner? = null

    private var screenWidth = 1080
    private var screenHeight = 1920
    private var screenDensity = 320

    private var activeScanJob: Job? = null
    private var autoCollapseJob: Job? = null
    private var errorPillJob: Job? = null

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
                    triggerFreshChartScan()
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
        SessionCoordinator.setBackgroundMonitoring(false, null)
        SessionCoordinator.setError(null)

        // Strictly enforce Analysis-Only mode
        serviceScope.launch {
            prefsRepository.setAutoTradeEnabled(false)
        }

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
        activeScanJob = null
        autoCollapseJob?.cancel()
        autoCollapseJob = null
        errorPillJob?.cancel()
        errorPillJob = null

        detachLaserOverlay()
        detachErrorPillOverlay()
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
        if (orbView != null) {
            orbView?.visibility = View.VISIBLE
            return
        }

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
                        when {
                            SessionCoordinator.isScanning.value -> cancelActiveScan()
                            SessionCoordinator.isPanelOpen.value -> collapseImmediatelyToIdle()
                            else -> triggerFreshChartScan()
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
                val errorMessage by SessionCoordinator.errorMessage.collectAsState()
                val overlayState by SessionCoordinator.overlayState.collectAsState()
                val settings by prefsRepository.userSettings.collectAsState(initial = UserSettings())

                FloatingAnalysisPanel(
                    progress = progress,
                    isScanning = isScanning,
                    isPaused = isPaused,
                    latestResult = latestResult,
                    latestDiagnosticResult = latestDiagnosticResult,
                    errorMessage = errorMessage,
                    settings = settings,
                    overlayState = overlayState,
                    // Service owns the 2,000ms autoCollapseJob so COLLAPSING fade-out & WindowManager detach are synchronized
                    autoCollapseMillis = 0L,
                    onCancelScan = { cancelActiveScan() },
                    onMinimize = { collapseImmediatelyToIdle() },
                    onStopService = { stopSelfCleanly() },
                    onViewDetails = { signalId ->
                        autoCollapseJob?.cancel()
                        SessionCoordinator.requestOpenSignalDetail(signalId)
                        collapseImmediatelyToIdle()
                        val openAppIntent = Intent(this@TradingVisionService, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        startActivity(openAppIntent)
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

    private fun detachPanelOverlay() {
        panelView?.let { runCatching { windowManager.removeView(it) } }
        panelLifecycleOwner?.onDestroy()
        panelView = null
        panelLifecycleOwner = null
        panelLayoutParams = null
        SessionCoordinator.setPanelOpen(false)
    }

    private fun showNonBlockingErrorPill(scanId: Long, message: String) {
        errorPillJob?.cancel()
        detachErrorPillOverlay()

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 96
        }

        val owner = OverlayLifecycleOwner().apply { onCreate() }
        val composeView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val activeMessage by SessionCoordinator.nonBlockingError.collectAsState()
                val text = activeMessage ?: message
                NonBlockingErrorPill(message = text)
            }
        }

        errorPillLifecycleOwner = owner
        errorPillView = composeView
        runCatching { windowManager.addView(composeView, params) }
            .onFailure { Log.e(TAG, "Failed to attach non-blocking error pill", it) }

        errorPillJob = serviceScope.launch {
            delay(ERROR_PILL_DURATION_MS)
            detachErrorPillOverlay()
            SessionCoordinator.clearNonBlockingError(scanId)
        }
    }

    private fun detachErrorPillOverlay() {
        errorPillView?.let { runCatching { windowManager.removeView(it) } }
        errorPillLifecycleOwner?.onDestroy()
        errorPillView = null
        errorPillLifecycleOwner = null
    }

    private fun collapseImmediatelyToIdle() {
        autoCollapseJob?.cancel()
        autoCollapseJob = null
        detachLaserOverlay()
        detachPanelOverlay()
        SessionCoordinator.finishCollapseToIdle(SessionCoordinator.currentScanId.value)
        orbView?.visibility = View.VISIBLE
    }

    private fun scheduleAutoCollapse(scanId: Long) {
        autoCollapseJob?.cancel()
        autoCollapseJob = serviceScope.launch {
            delay(AUTO_COLLAPSE_DELAY_MS)
            if (SessionCoordinator.beginCollapsing(scanId)) {
                delay(COLLAPSE_ANIMATION_MS)
                if (SessionCoordinator.currentScanId.value == scanId) {
                    detachPanelOverlay()
                    SessionCoordinator.finishCollapseToIdle(scanId)
                    orbView?.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun cancelActiveScan() {
        activeScanJob?.cancel()
        activeScanJob = null
        autoCollapseJob?.cancel()
        autoCollapseJob = null
        detachLaserOverlay()
        detachPanelOverlay()
        SessionCoordinator.finishCollapseToIdle(SessionCoordinator.currentScanId.value)
        SessionCoordinator.updateProgress(AnalysisProgress(ScanStage.IDLE, "Scan cancelled"))
        orbView?.visibility = View.VISIBLE
    }

    private fun triggerFreshChartScan() {
        if (SessionCoordinator.isPaused.value) {
            showNonBlockingErrorPill(SessionCoordinator.currentScanId.value, "Analysis is paused")
            return
        }
        if (mediaProjection == null || imageReader == null) {
            showNonBlockingErrorPill(
                SessionCoordinator.currentScanId.value,
                "Screen capture inactive — tap START AI in app"
            )
            return
        }

        // Cancel any previous in-flight scan or collapse timer & immediately clear stale results
        activeScanJob?.cancel()
        autoCollapseJob?.cancel()
        errorPillJob?.cancel()
        detachErrorPillOverlay()
        detachPanelOverlay()

        val scanId = SessionCoordinator.beginNewScan()

        activeScanJob = serviceScope.launch {
            var capturedBitmap: Bitmap? = null
            try {
                // Hide all overlay views so live capture contains pure unobstructed broker chart pixels
                panelView?.visibility = View.INVISIBLE
                orbView?.visibility = View.INVISIBLE
                laserView?.visibility = View.INVISIBLE
                errorPillView?.visibility = View.INVISIBLE

                drainStaleImageReaderBuffer()
                delay(180L)

                val frameResult = captureFreshScreenBitmapWithRetry()
                capturedBitmap = frameResult?.first
                val captureTime = frameResult?.second ?: System.currentTimeMillis()

                // Restore floating orb in its exact original (x, y) position
                orbView?.visibility = View.VISIBLE

                if (capturedBitmap == null) {
                    val msg = "No live chart frame available — open chart & tap AI logo"
                    SessionCoordinator.completeInconclusive(scanId, msg)
                    showNonBlockingErrorPill(scanId, msg)
                    return@launch
                }

                val settings = prefsRepository.userSettings.first()
                SessionCoordinator.markAnalyzing(scanId)
                if (settings.scanningAnimationEnabled) {
                    attachLaserOverlay()
                }
                attachPanelOverlay()

                val result = signalEngine.analyzeChartBitmap(
                    rawBitmap = capturedBitmap,
                    frameCapturedAtMillis = captureTime,
                    modelProfile = settings.primaryModel,
                    secondaryVerificationEnabled = settings.secondaryVerificationEnabled,
                    isDemoMode = settings.isDemoMode,
                    scanId = scanId,
                    onProgress = { progress ->
                        if (SessionCoordinator.currentScanId.value == scanId) {
                            SessionCoordinator.updateProgress(progress)
                        }
                    }
                )

                detachLaserOverlay()

                if (SessionCoordinator.currentScanId.value != scanId) {
                    return@launch
                }

                val hasValidatedSignal = SessionCoordinator.completeWithSignal(scanId, result)
                if (hasValidatedSignal) {
                    attachPanelOverlay()
                    if (settings.signalSoundEnabled) {
                        playSignalCompletionChime()
                    }
                    if (settings.signalNotificationsEnabled) {
                        postSignalNotification(result)
                    }
                    scheduleAutoCollapse(scanId)
                } else {
                    detachPanelOverlay()
                    val reason = result.shortDecisionReason.ifBlank {
                        "No clean setup — tap AI logo to re-scan"
                    }
                    showNonBlockingErrorPill(scanId, reason)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Live chart scan failed", e)
                detachLaserOverlay()
                detachPanelOverlay()
                val errMsg = e.localizedMessage?.take(80) ?: "Chart analysis failed"
                SessionCoordinator.completeInconclusive(scanId, errMsg)
                showNonBlockingErrorPill(scanId, errMsg)
            } finally {
                detachLaserOverlay()
                orbView?.visibility = View.VISIBLE
                if (capturedBitmap != null && !capturedBitmap.isRecycled) {
                    capturedBitmap.recycle()
                }
                if (SessionCoordinator.currentScanId.value == scanId &&
                    SessionCoordinator.overlayState.value != OverlayScanState.SIGNAL_UP &&
                    SessionCoordinator.overlayState.value != OverlayScanState.SIGNAL_DOWN &&
                    SessionCoordinator.overlayState.value != OverlayScanState.COLLAPSING
                ) {
                    SessionCoordinator.setScanning(false)
                }
            }
        }
    }

    private suspend fun drainStaleImageReaderBuffer() = withContext(Dispatchers.Default) {
        val reader = imageReader ?: return@withContext
        repeat(3) {
            val stale = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return@withContext
            stale.close()
        }
    }

    private suspend fun captureFreshScreenBitmapWithRetry(): Pair<Bitmap, Long>? {
        repeat(8) { attempt ->
            val bmp = captureFreshScreenBitmap()
            if (bmp != null) return bmp to System.currentTimeMillis()
            if (attempt == 3 && mediaProjection != null && virtualDisplay == null) {
                withContext(Dispatchers.Main.immediate) { setupVirtualDisplay() }
            }
            delay(70L)
        }
        return null
    }

    private suspend fun captureFreshScreenBitmap(): Bitmap? = withContext(Dispatchers.Default) {
        val reader = imageReader ?: return@withContext null
        val image = try {
            reader.acquireLatestImage()
        } catch (e: Exception) {
            Log.w(TAG, "ImageReader acquireLatestImage failed during display transition", e)
            null
        } ?: return@withContext null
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
                description = "Analysis signal alerts when chart scan completes."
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
            .setContentText("Analysis-Only Overlay • Tap floating AI logo over chart")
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
        val dirLabel = if (result.direction == SignalDirection.BUY_UP) "UP" else "DOWN"
        val pct = (result.confidencePercent.takeIf { it > 0 } ?: result.signalScore).coerceIn(0, 100)
        val notification = NotificationCompat.Builder(this, SIGNAL_CHANNEL_ID)
            .setContentTitle("${result.assetName}: $dirLabel ($pct%)")
            .setContentText("${result.detectedTimeframeLabel} • ${result.marketTrend}")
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
