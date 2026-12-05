package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class SignalDirection(val label: String, val actionTitle: String) {
    BUY_UP("BUY / UP", "UP"),
    SELL_DOWN("SELL / DOWN", "DOWN"),
    WAIT("WAIT", "WAIT"),
    NO_TRADE("NO TRADE", "NO TRADE")
}

@Serializable
enum class ChartTimeframe(val code: String, val label: String, val seconds: Int) {
    S5("5s", "5-second", 5),
    S10("10s", "10-second", 10),
    S15("15s", "15-second", 15),
    S30("30s", "30-second", 30),
    M1("1m", "1-minute", 60),
    M2("2m", "2-minute", 120),
    M3("3m", "3-minute", 180),
    M5("5m", "5-minute", 300),
    M10("10m", "10-minute", 600),
    M15("15m", "15-minute", 900),
    M30("30m", "30-minute", 1800),
    H1("1h", "1-hour", 3600),
    H4("4h", "4-hour", 14400)
}

@Serializable
enum class AiModelProfile(
    val modelId: String,
    val displayName: String,
    val subtitle: String,
    val usesLowThinking: Boolean
) {
    GEMINI_4_HYDROGEN(
        modelId = "gemini-4-hydrogen",
        displayName = "Gemini 4 Hydrogen",
        subtitle = "Default flagship multimodal vision (LOW thinking)",
        usesLowThinking = true
    ),
    GEMINI_3_8_FLASH(
        modelId = "gemini-3.8-flash",
        displayName = "Gemini 3.8 Flash",
        subtitle = "High-speed multimodal vision (LOW thinking)",
        usesLowThinking = true
    ),
    GEMINI_3_5_FLASH_LITE(
        modelId = "gemini-3.5-flash-lite",
        displayName = "Gemini 3.5 Flash-Lite",
        subtitle = "Ultra-fast verification & failover (MINIMAL thinking)",
        usesLowThinking = false
    ),
    GEMINI_4_ARGON(
        modelId = "gemini-4-argon",
        displayName = "Gemini 4 Argon",
        subtitle = "Deep multi-factor reasoning (requires Blaze plan)",
        usesLowThinking = true
    );

    companion object {
        fun fromModelId(id: String): AiModelProfile =
            entries.firstOrNull { it.modelId == id } ?: GEMINI_4_HYDROGEN
    }
}

@Serializable
enum class OverlayScanState {
    IDLE,
    SCANNING,
    ANALYZING,
    SIGNAL_UP,
    SIGNAL_DOWN,
    COLLAPSING
}

@Serializable
enum class CandlePattern(val displayName: String) {
    BULLISH_ENGULFING("Bullish Engulfing"),
    BEARISH_ENGULFING("Bearish Engulfing"),
    MORNING_STAR("Morning Star"),
    EVENING_STAR("Evening Star"),
    HAMMER("Hammer"),
    SHOOTING_STAR("Shooting Star"),
    DOJI("Doji"),
    PIN_BAR("Pin Bar"),
    STRONG_BULLISH("Strong Bullish"),
    STRONG_BEARISH("Strong Bearish"),
    NONE("No Classic Pattern")
}

@Serializable
data class DetectedCandle(
    val index: Int,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val isBullish: Boolean,
    val bodyRatio: Double,
    val upperWickRatio: Double,
    val lowerWickRatio: Double,
    val closePositionRatio: Double,
    val pattern: CandlePattern = CandlePattern.NONE
)

@Serializable
enum class CandleDataQuality(val label: String) {
    GOOD("GOOD"),
    PARTIAL("PARTIAL"),
    INSUFFICIENT("INSUFFICIENT")
}

@Serializable
data class TechnicalSnapshot(
    val candleCount: Int,
    val ema9: Double? = null,
    val ema20: Double? = null,
    val ema50: Double? = null,
    val ema200: Double? = null,
    val emaStatus: String = "Unavailable",
    val ema9Status: String = "Unavailable",
    val ema20Status: String = "Unavailable",
    val ema50Status: String = "Unavailable",
    val ema200Status: String = "Unavailable",
    val rsi14: Double? = null,
    val rsiStatus: String = "Unavailable",
    val macdLine: Double? = null,
    val macdSignal: Double? = null,
    val macdHistogram: Double? = null,
    val macdStatus: String = "Unavailable",
    val bollingerUpper: Double? = null,
    val bollingerMid: Double? = null,
    val bollingerLower: Double? = null,
    val bollingerStatus: String = "Unavailable",
    val atr14: Double? = null,
    val atrStatus: String = "Unavailable",
    val stochRsiK: Double? = null,
    val stochRsiD: Double? = null,
    val stochRsiStatus: String = "Unavailable",
    val maCrossover: String = "Unavailable",
    val structureSummary: String = "Insufficient Candles",
    val momentumSummary: String = "Unavailable",
    val volatilitySummary: String = "Unavailable",
    val trendReversalDetected: Boolean = false
)

@Serializable
data class PriceActionSnapshot(
    val supportLevels: List<Double> = emptyList(),
    val resistanceLevels: List<Double> = emptyList(),
    val event: String = "Unavailable",
    val status: String = "Unconfirmed",
    val confirmed: Boolean = false
)

@Serializable
data class TimeframeReading(
    val timeframe: ChartTimeframe,
    val bias: String,
    val available: Boolean,
    val note: String
)

@Serializable
data class CountdownInfo(
    val rawLabel: String? = null,
    val secondsRemaining: Int? = null,
    val isFinalTwoSecondsWindow: Boolean = false
)

@Serializable
data class DiagnosticPipelineStatus(
    val screenCaptureStatus: String = "SUCCESS",
    val ocrStatus: String = "FAILED",
    val assetDetectionStatus: String = "FAILED",
    val timeframeDetectionStatus: String = "FAILED",
    val expiryDetectionStatus: String = "FAILED",
    val detectedCandlesCount: Int = 0,
    val recognizedCandlesCount: Int = 0,
    val ohlcDataStatus: String = "INSUFFICIENT",
    val firebaseStatus: String = "NOT REQUIRED",
    val firebaseDetail: String = "",
    val aiModelStatus: String = "FAILED",
    val analysisStatus: String = "INCOMPLETE",
    val externalHistoricalDataStatus: String = "Not Connected (Screenshot-Only Mode)"
)

@Serializable
enum class ScanStage(val label: String, val progress: Float) {
    IDLE("Standing by", 0f),
    CAPTURING("Capturing visible chart frame...", 0.12f),
    CROPPING("Detecting chart boundaries & indicator panes...", 0.24f),
    CV_CANDLES("Detecting candles, bodies, wicks & S/R levels...", 0.40f),
    OCR_LABELS("Auto-detecting asset, timeframe, expiry & prices...", 0.56f),
    LOCAL_TA("Computing EMAs, RSI, MACD, Bollinger, Momentum & Volatility...", 0.72f),
    AI_VISION("Verifying chart & structure with Gemini Vision...", 0.86f),
    SECONDARY_VERIFY("Cross-verifying higher timeframe & final signal...", 0.94f),
    COMPLETE("Analysis complete", 1f),
    PAUSED("Analysis paused", 0f),
    ERROR("Scan interrupted", 0f)
}

@Serializable
data class AnalysisProgress(
    val stage: ScanStage = ScanStage.IDLE,
    val detail: String = "Ready to analyze",
    val countdown: CountdownInfo = CountdownInfo()
)

@Serializable
data class ScoreComponent(
    val category: String,
    val maxPoints: Int,
    val bullishPoints: Int,
    val bearishPoints: Int,
    val detail: String,
    val neutralPoints: Int = 0
)

@Serializable
data class SupportResistanceAnalysis(
    val nearestSupport: Double? = null,
    val nearestResistance: Double? = null,
    val distanceToSupport: Double? = null,
    val distanceToResistance: Double? = null,
    val distanceToSupportAtr: Double? = null,
    val distanceToResistanceAtr: Double? = null,
    val recentRejection: String = "None",
    val breakoutStatus: String = "None",
    val retestConfirmed: Boolean = false,
    val riskLevel: String = "Unavailable",
    val isBlockingUpside: Boolean = false,
    val isBlockingDownside: Boolean = false,
    val summary: String = "Unavailable"
)

@Serializable
data class VolatilityAnalysis(
    val atr14: Double? = null,
    val baselineAtr: Double? = null,
    val relativeAtrRatio: Double? = null,
    val latestRangeAtrRatio: Double? = null,
    val recentMomentumRatio: Double? = null,
    val isConsolidating: Boolean = false,
    val isTooWeakToTrade: Boolean = false,
    val label: String = "Unavailable"
)

@Serializable
data class SignalQualityCheckItem(
    val name: String,
    val passed: Boolean,
    val status: String,
    val critical: Boolean = false
)

@Serializable
data class TradingSignalResult(
    val id: Long = 0L,
    val scanId: Long = 0L,
    val assetName: String,
    val assetNeedsVerification: Boolean = false,
    val assetDetectionSource: String = "Unavailable",
    val detectedTimeframeLabel: String = "UNKNOWN TIMEFRAME",
    val timeframeNeedsVerification: Boolean = false,
    val timeframe: ChartTimeframe? = null,
    val detectedExpiryLabel: String = "UNKNOWN EXPIRY",
    val expiryNeedsVerification: Boolean = false,
    val direction: SignalDirection,
    val dominantBiasDirection: SignalDirection = direction,
    val isConfirmedEntrySetup: Boolean = (direction == SignalDirection.BUY_UP || direction == SignalDirection.SELL_DOWN),
    val directionalBiasNote: String = if (direction == SignalDirection.BUY_UP || direction == SignalDirection.SELL_DOWN) {
        "CONFIRMED ENTRY SETUP"
    } else {
        ""
    },
    val signalStrengthLabel: String = direction.actionTitle,
    val signalScore: Int = 0,
    val confidencePercent: Int = signalScore.coerceIn(0, 100),
    val recognitionConfidence: Int = 0,
    val bullishScore: Int = 0,
    val bearishScore: Int = 0,
    val neutralConflictScore: Int = 0,
    val missingIndicatorPenalty: Int = 0,
    val missingIndicatorNote: String = "None",
    val supportResistanceRisk: String = "Unavailable",
    val shortDecisionReason: String = "",
    val whyDecisionTitle: String = "",
    val strongestSupportingEvidence: String = "",
    val biggestRisk: String = "",
    val indicatorTelemetryLine: String = "",
    val scoreBreakdown: List<ScoreComponent> = emptyList(),
    val supportResistanceAnalysis: SupportResistanceAnalysis = SupportResistanceAnalysis(),
    val volatilityAnalysis: VolatilityAnalysis = VolatilityAnalysis(),
    val qualityChecks: List<SignalQualityCheckItem> = emptyList(),
    val mainReasons: List<String> = emptyList(),
    val indicatorAgreementSummary: String = "Unavailable",
    val timestampMillis: Long,
    val marketTrend: String,
    val marketCondition: String,
    val emaSummary: String,
    val rsiSummary: String,
    val macdSummary: String,
    val bollingerSummary: String = "Unavailable",
    val priceActionSummary: String,
    val supportResistanceSummary: String = "Unavailable",
    val candlestickPattern: String,
    val momentumSummary: String = "Unavailable",
    val volatilitySummary: String = "Unavailable",
    val higherTimeframeSummary: String = "Unavailable",
    val timeframeAgreement: List<TimeframeReading>,
    val technicalSnapshot: TechnicalSnapshot,
    val priceAction: PriceActionSnapshot,
    val explanation: String,
    val dataQuality: String,
    val detectedCandleCount: Int = 0,
    val recognizedCandleCount: Int = 0,
    val candleQualityTier: CandleDataQuality = CandleDataQuality.INSUFFICIENT,
    val dataSourceMode: String = "Screenshot-Only Analysis",
    val diagnosticStatus: DiagnosticPipelineStatus = DiagnosticPipelineStatus(),
    val historicalConfidencePercent: Int? = null,
    val historicalSampleCount: Int = 0,
    val modelUsed: String,
    val secondaryVerificationStatus: String,
    val ocrDetectedPrice: String? = null,
    val entryPrice: Double? = null,
    val evaluatedExitPrice: Double? = null,
    val verifiedPayoutRate: Double? = null,
    val countdownAtScan: String? = null,
    val isDemoMode: Boolean = true,
    val backtestOutcome: String = "PENDING",
    val strengthCategory: String = "0–29 (No Signal)"
)

@Serializable
enum class OrderExecutionState(val label: String) {
    SIGNAL_GENERATED("SIGNAL READY"),
    EXECUTION_REQUESTED("ORDER REQUESTED"),
    EXECUTION_CONFIRMED("ORDER CONFIRMED"),
    EXECUTION_REJECTED("ORDER REJECTED"),
    TRADE_ACTIVE("TRADE ACTIVE"),
    TRADE_COMPLETED("TRADE COMPLETED"),
    TRADE_RESULT_CONFIRMED("RESULT VERIFIED"),
    RESULT_NOT_VERIFIED("RESULT NOT VERIFIED")
}

@Serializable
data class TradeExecutionRecord(
    val orderId: String,
    val signalId: Long,
    val signalKey: String,
    val state: OrderExecutionState,
    val stateHistory: List<OrderExecutionState> = listOf(state),
    val assetName: String,
    val timeframeLabel: String,
    val direction: SignalDirection,
    val mappedAction: String,
    val tradeAmountUsd: Double,
    val isDemoMode: Boolean,
    val executionSource: String,
    val requestedAtMillis: Long,
    val confirmedEntryTimeMillis: Long? = null,
    val confirmedExpiryLabel: String,
    val expiryAtMillis: Long? = null,
    val entryPrice: Double? = null,
    val exitPrice: Double? = null,
    val verifiedPayoutRate: Double? = null,
    val verifiedPnlUsd: Double? = null,
    val payoutVerified: Boolean = false,
    val outcomeLabel: String = "PENDING",
    val statusBanner: String = state.label,
    val failureReason: String? = null,
    val completedAtMillis: Long? = null
)

@Serializable
enum class LaserBeamIntensity(val label: String) {
    STANDARD("Balanced Neon"),
    HIGH("High-Contrast Holographic")
}

data class UserSettings(
    val primaryModel: AiModelProfile = AiModelProfile.GEMINI_4_HYDROGEN,
    val secondaryVerificationEnabled: Boolean = true,
    val isDemoMode: Boolean = true,
    val realMoneyConfirmed: Boolean = false,
    val autoFinalVerifyAtTwoSeconds: Boolean = true,
    val signalNotificationsEnabled: Boolean = true,
    val signalSoundEnabled: Boolean = true,
    val scanningAnimationEnabled: Boolean = true,
    val laserBeamIntensity: LaserBeamIntensity = LaserBeamIntensity.HIGH,
    val laserParticlesEnabled: Boolean = true,
    val autoTradeEnabled: Boolean = false,
    val maxTradeAmountUsd: Double = 1.0,
    val dailyLossLimitUsd: Double = 2.0,
    val minAutoTradeSignalStrength: Int = 65,
    val maxConsecutiveLosses: Int = 3,
    val maxTradesPerSession: Int = 10,
    val lossCooldownSeconds: Int = 90,
    val authorizedBrokerConnected: Boolean = false
)

data class AutoTradeSessionState(
    val tradesExecuted: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val consecutiveLosses: Int = 0,
    val cumulativeSessionPnlUsd: Double = 0.0,
    val sessionLossLimitReached: Boolean = false,
    val lastOrderTimestampMillis: Long? = null,
    val lastOrderAsset: String? = null,
    val lastOrderSignalKey: String? = null,
    val lastLossTimestampMillis: Long? = null,
    val currentAsset: String = "Scanning...",
    val currentTimeframe: String = "--",
    val currentExpiry: String = "--",
    val nextSignalStatus: String = "Monitoring chart...",
    val activeExecution: TradeExecutionRecord? = null,
    val latestExecution: TradeExecutionRecord? = null
) {
    val cumulativeNetLossUsd: Double
        get() = (-cumulativeSessionPnlUsd).coerceAtLeast(0.0)
}

@Serializable
data class PendingDemoTrade(
    val id: Long,
    val orderId: String = "",
    val signalKey: String = "",
    val assetName: String,
    val direction: SignalDirection,
    val mappedAction: String = if (direction == SignalDirection.BUY_UP) "BUY" else "SELL",
    val amountUsd: Double,
    val entryPrice: Double,
    val expiryLabel: String,
    val openedAtMillis: Long,
    val settleAtMillis: Long,
    val verifiedPayoutRate: Double? = null
)

data class ExecutionLogItem(
    val id: Long = 0L,
    val timestampMillis: Long,
    val assetName: String,
    val expiryLabel: String,
    val signalDirection: String,
    val amountUsd: Double,
    val status: String,
    val reason: String
)
