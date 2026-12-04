package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ai.configureAppCheck
import com.example.ui.navigation.DemoChartLabRoute
import com.example.ui.navigation.HistoryRoute
import com.example.ui.navigation.HomeRoute
import com.example.ui.navigation.PermissionSetupRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.navigation.SignalDetailRoute
import com.example.ui.screens.DemoChartLabScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PermissionSetupScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SignalDetailScreen
import com.example.ui.theme.TradingVisionTheme
import com.example.ui.viewmodel.TradingVisionViewModel

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            TradingVisionTheme {
                val viewModel: TradingVisionViewModel = viewModel()
                val navController = rememberNavController()

                val settings by viewModel.userSettings.collectAsStateWithLifecycle()
                val sessionState by viewModel.autoTradeSession.collectAsStateWithLifecycle()
                val pendingDemoTrade by viewModel.inAppPendingDemoTrade.collectAsStateWithLifecycle()
                val manualConfirmPrompt by viewModel.inAppManualConfirm.collectAsStateWithLifecycle()
                val inAppStatusNote by viewModel.inAppStatusNote.collectAsStateWithLifecycle()
                val isServiceRunning by viewModel.isServiceRunning.collectAsStateWithLifecycle()
                val history by viewModel.signalHistory.collectAsStateWithLifecycle()
                val executionLogs by viewModel.executionLogs.collectAsStateWithLifecycle()
                val permissions by viewModel.permissionStatus.collectAsStateWithLifecycle()
                val demoScanState by viewModel.demoScanState.collectAsStateWithLifecycle()
                val selectedDetailSignalId by viewModel.selectedDetailSignalId.collectAsStateWithLifecycle()

                LaunchedEffect(selectedDetailSignalId) {
                    val id = selectedDetailSignalId
                    if (id != null) {
                        viewModel.consumeSelectedDetailSignalId()
                        navController.navigate(SignalDetailRoute(id))
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = HomeRoute
                ) {
                    composable<HomeRoute> {
                        HomeScreen(
                            settings = settings,
                            isServiceRunning = isServiceRunning,
                            signalCount = history.size,
                            onStartAiClick = {
                                viewModel.refreshPermissions(this@MainActivity)
                                navController.navigate(PermissionSetupRoute)
                            },
                            onStopAiClick = {
                                viewModel.stopFloatingVisionService(this@MainActivity)
                            },
                            onOpenDemoLab = {
                                navController.navigate(DemoChartLabRoute)
                            },
                            onOpenHistory = {
                                navController.navigate(HistoryRoute)
                            },
                            onOpenSettings = {
                                navController.navigate(SettingsRoute)
                            }
                        )
                    }

                    composable<PermissionSetupRoute> {
                        PermissionSetupScreen(
                            permissionStatus = permissions,
                            onRefreshPermissions = { viewModel.refreshPermissions(this@MainActivity) },
                            onMediaProjectionGranted = { resultCode, data ->
                                viewModel.startFloatingVisionService(
                                    context = this@MainActivity,
                                    resultCode = resultCode,
                                    resultData = data
                                )
                                navController.popBackStack(HomeRoute, inclusive = false)
                                moveTaskToBack(true)
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<DemoChartLabRoute> {
                        DemoChartLabScreen(
                            settings = settings,
                            sessionState = sessionState,
                            pendingDemoTrade = pendingDemoTrade,
                            manualConfirmPrompt = manualConfirmPrompt,
                            statusNote = inAppStatusNote,
                            scanState = demoScanState,
                            onRunScan = { bmp -> viewModel.analyzeChartBitmapInApp(bmp) },
                            onResetScan = { viewModel.resetDemoScanState() },
                            onUpdateTradeAmount = { viewModel.setMaxTradeAmount(it) },
                            onUpdateLossLimit = { viewModel.setDailyLossLimit(it) },
                            onToggleAutoTrade = { viewModel.setAutoTradeEnabled(it) },
                            onConfirmRealMoney = { viewModel.setRealMoneyConfirmed(it) },
                            onUpdateMinSignalStrength = { viewModel.setMinAutoTradeSignalStrength(it) },
                            onStartNewAutoTradeSession = { viewModel.startNewAutoTradeSession() },
                            onStopAutoTrade = { viewModel.stopAutoTradeSessionOnly() },
                            onSettleDemoTrade = { viewModel.settleInAppDemoTrade(it) },
                            onConfirmManualRealTrade = { viewModel.confirmInAppManualRealTrade(it) },
                            onDismissManualRealTrade = { viewModel.dismissInAppManualRealTrade() },
                            onOpenSignalDetail = { id -> navController.navigate(SignalDetailRoute(id)) },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<HistoryRoute> {
                        HistoryScreen(
                            signals = history,
                            onMarkOutcome = { id, outcome -> viewModel.markBacktestOutcome(id, outcome) },
                            onEvaluatePrice = { id, exitPrice -> viewModel.evaluateSignalPrice(id, exitPrice) },
                            onOpenDetail = { id -> navController.navigate(SignalDetailRoute(id)) },
                            onClearAll = { viewModel.clearAllHistory() },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<SignalDetailRoute> { backStackEntry ->
                        val route = backStackEntry.toRoute<SignalDetailRoute>()
                        val signal = history.firstOrNull { it.id == route.signalId }
                        SignalDetailScreen(
                            signal = signal,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable<SettingsRoute> {
                        SettingsScreen(
                            settings = settings,
                            sessionState = sessionState,
                            isServiceRunning = isServiceRunning,
                            executionLogs = executionLogs,
                            onSelectModel = { viewModel.selectAiModel(it) },
                            onToggleSecondaryVerification = { viewModel.setSecondaryVerification(it) },
                            onToggleAutoFinalVerify = { viewModel.setAutoFinalVerify(it) },
                            onConfirmRealMoney = { viewModel.setRealMoneyConfirmed(it) },
                            onToggleSignalNotifications = { viewModel.setSignalNotifications(it) },
                            onToggleSignalSound = { viewModel.setSignalSoundEnabled(it) },
                            onToggleScanningAnimation = { viewModel.setScanningAnimationEnabled(it) },
                            onSelectLaserIntensity = { viewModel.setLaserIntensity(it) },
                            onToggleLaserParticles = { viewModel.setLaserParticles(it) },
                            onSetAutoTradeEnabled = { viewModel.setAutoTradeEnabled(it) },
                            onSetMaxTradeAmount = { viewModel.setMaxTradeAmount(it) },
                            onSetDailyLossLimit = { viewModel.setDailyLossLimit(it) },
                            onSetMinAutoTradeSignalStrength = { viewModel.setMinAutoTradeSignalStrength(it) },
                            onStartNewAutoTradeSession = { viewModel.startNewAutoTradeSession() },
                            onStartCaptureFlow = {
                                viewModel.refreshPermissions(this@MainActivity)
                                navController.navigate(PermissionSetupRoute)
                            },
                            onStopCapture = { viewModel.stopFloatingVisionService(this@MainActivity) },
                            onEmergencyStop = { viewModel.emergencyStopAll(this@MainActivity) },
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureAppCheck(this, intent)
    }
}
