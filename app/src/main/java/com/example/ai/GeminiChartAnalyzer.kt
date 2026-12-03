package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.domain.analysis.OcrChartExtraction
import com.example.domain.analysis.VisionChartExtraction
import com.example.domain.model.AiModelProfile
import com.example.domain.model.PriceActionSnapshot
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class AiVisionAnalysisOutput(
    val detectedAsset: String,
    val detectedChartTimeframe: String,
    val detectedTradeExpiry: String,
    val direction: SignalDirection,
    val marketTrend: String,
    val marketCondition: String,
    val candlestickPattern: String,
    val momentumSummary: String,
    val volatilitySummary: String,
    val priceActionNote: String,
    val higherTimeframeConfirmation: String,
    val explanation: String,
    val modelUsed: String,
    val secondaryVerificationStatus: String
)

class GeminiChartAnalyzer {

    companion object {
        private const val TAG = "GeminiChartAnalyzer"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )
    }

    private val chartSchema = Schema.obj(
        properties = mapOf(
            "detectedAsset" to Schema.string(
                description = "Exact currency pair or asset visibly shown in the chart header/selector (e.g. USD/JPY, EUR/USD, USD/INR), or UNKNOWN ASSET if unreadable. Never guess."
            ),
            "detectedChartTimeframe" to Schema.string(
                description = "Exact candle timeframe interval visibly shown on the chart (e.g. 15s, 30s, 1m, 5m, 15m, 1h), or UNKNOWN TIMEFRAME if unreadable."
            ),
            "detectedTradeExpiry" to Schema.string(
                description = "Exact visible trade expiry duration if shown in an order panel (separate from candle timeframe), or UNKNOWN EXPIRY if not visibly present."
            ),
            "signal" to Schema.enumeration(
                values = listOf("BUY_UP", "SELL_DOWN", "WAIT", "NO_TRADE"),
                description = "Recommended trading signal based strictly on visible chart evidence"
            ),
            "marketTrend" to Schema.string(description = "Bullish, Bearish, or Sideways"),
            "marketCondition" to Schema.string(description = "Strong Trend, Weak Trend, High Volatility, Low Volatility, Sideways, or Insufficient Data"),
            "candlestickPattern" to Schema.string(description = "Primary visible candlestick formation or No Classic Pattern"),
            "momentumSummary" to Schema.string(description = "Momentum assessment from candle bodies/wicks"),
            "volatilitySummary" to Schema.string(description = "Volatility assessment from candle spread/ATR"),
            "priceActionSummary" to Schema.string(description = "Support/resistance, breakout, false breakout, retest, or rejection summary"),
            "higherTimeframeConfirmation" to Schema.string(description = "Whether higher timeframe structure confirms direction, or Unavailable"),
            "explanation" to Schema.string(description = "Concise evidence-backed explanation referencing only observed chart data and never inventing missing indicators")
        )
    )

    private val verificationSchema = Schema.obj(
        properties = mapOf(
            "verifiedSignal" to Schema.enumeration(
                values = listOf("BUY_UP", "SELL_DOWN", "WAIT", "NO_TRADE"),
                description = "Independent verification signal"
            ),
            "agreesWithPrimary" to Schema.boolean(description = "True if independent check agrees with primary bias"),
            "reason" to Schema.string(description = "Short verification note")
        )
    )

    private fun buildModel(profile: AiModelProfile, schema: Schema): GenerativeModel {
        val level = if (profile.usesLowThinking) ThinkingLevel.LOW else ThinkingLevel.MINIMAL
        return Firebase.ai.generativeModel(
            modelName = profile.modelId,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )
    }

    private val fallbackVisionModel by lazy {
        buildModel(AiModelProfile.GEMINI_3_5_FLASH_LITE, chartSchema)
    }

    private val verificationModel by lazy {
        buildModel(AiModelProfile.GEMINI_3_5_FLASH_LITE, verificationSchema)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel, String) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) {
                block(primary, "primary")
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient failure; failing over to gemini-3.5-flash-lite", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) {
            block(fallback, "fallback")
        }
    }

    suspend fun analyzeChart(
        chartBitmap: Bitmap,
        modelProfile: AiModelProfile,
        vision: VisionChartExtraction,
        ocr: OcrChartExtraction,
        technical: TechnicalSnapshot,
        priceAction: PriceActionSnapshot,
        runSecondaryVerification: Boolean
    ): AiVisionAnalysisOutput {
        val primaryModel = buildModel(modelProfile, chartSchema)

        val promptText = buildString {
            appendLine("You are an institutional technical chart vision system.")
            appendLine("Analyze the attached cropped trading chart image together with local computer-vision and OCR readings.")
            appendLine("STRICT RULES:")
            appendLine("1. Read the asset/currency pair from the visible chart header/selector. NEVER guess; if not clearly readable, output 'UNKNOWN ASSET'.")
            appendLine("2. Read the chart candle timeframe separately from any trade expiry duration. If expiry duration is not visibly labeled, output 'UNKNOWN EXPIRY'.")
            appendLine("3. Never invent indicator values that are unavailable or unreadable.")
            appendLine("4. If the image is NOT a valid trading chart or has <3 visible candles, return signal = NO_TRADE.")
            appendLine("5. If evidence is conflicting/insufficient or candle countdown is <= 2s without clear confirmation, return WAIT.")
            appendLine()
            appendLine("ON-DEVICE CV & OCR READINGS:")
            appendLine("- OCR Header Asset Candidate: ${ocr.headerAssetCandidate ?: ocr.detectedAsset ?: "None"}")
            appendLine("- OCR Chart Timeframe Candidate: ${ocr.detectedTimeframeLabel ?: "None"}")
            appendLine("- OCR Trade Expiry Candidate: ${ocr.detectedExpiryLabel ?: "None"}")
            appendLine("- Visible Candle Countdown: ${ocr.countdown.rawLabel ?: "Unavailable"}")
            appendLine("- Detected Candles: ${vision.candles.size} (${vision.greenCandleCount} green, ${vision.redCandleCount} red)")
            appendLine("- Indicator Sub-Pane Present: ${vision.hasIndicatorPane}")
            appendLine("- Visible Price Labels: ${if (ocr.visiblePrices.isEmpty()) "Unavailable" else ocr.visiblePrices.joinToString(", ")}")
            appendLine("- Local EMA: ${technical.emaStatus}")
            appendLine("- Local RSI(14): ${technical.rsiStatus}")
            appendLine("- Local MACD(12,26,9): ${technical.macdStatus}")
            appendLine("- Local Bollinger Bands: ${technical.bollingerStatus}")
            appendLine("- Local Momentum: ${technical.momentumSummary}")
            appendLine("- Local Volatility: ${technical.volatilitySummary}")
            appendLine("- Market Structure: ${technical.structureSummary}")
            appendLine("- Price Action: ${priceAction.status}")
        }

        val multimodalPrompt = content {
            image(chartBitmap)
            text(promptText)
        }

        val (jsonString, usedModelName) = runWithFallback(
            primary = primaryModel,
            fallback = fallbackVisionModel
        ) { model, tier ->
            val buffer = StringBuilder()
            model.generateContentStream(multimodalPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            val actualName = if (tier == "primary") modelProfile.modelId else AiModelProfile.GEMINI_3_5_FLASH_LITE.modelId
            buffer.toString() to actualName
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Gemini Vision returned an empty response.")
        }

        val obj = JSONObject(jsonString)
        var finalDirection = runCatching {
            SignalDirection.valueOf(obj.optString("signal", "WAIT"))
        }.getOrDefault(SignalDirection.WAIT)

        val detectedAsset = obj.optString("detectedAsset", "UNKNOWN ASSET").ifBlank { "UNKNOWN ASSET" }
        val detectedChartTf = obj.optString("detectedChartTimeframe", "UNKNOWN TIMEFRAME").ifBlank { "UNKNOWN TIMEFRAME" }
        val detectedExpiry = obj.optString("detectedTradeExpiry", "UNKNOWN EXPIRY").ifBlank { "UNKNOWN EXPIRY" }
        val marketTrend = obj.optString("marketTrend", "Sideways")
        val marketCondition = obj.optString("marketCondition", "Insufficient Data")
        val candlePattern = obj.optString("candlestickPattern", "No Classic Pattern")
        val momentum = obj.optString("momentumSummary", technical.momentumSummary)
        val volatility = obj.optString("volatilitySummary", technical.volatilitySummary)
        val priceActionNote = obj.optString("priceActionSummary", priceAction.status)
        val higherTf = obj.optString("higherTimeframeConfirmation", "Unavailable")
        var explanation = obj.optString("explanation", "Analysis derived from visible chart structure.")

        var secondaryStatus = "Disabled"
        if (runSecondaryVerification && finalDirection != SignalDirection.NO_TRADE) {
            secondaryStatus = runCatching {
                val verifyPrompt = content {
                    image(chartBitmap)
                    text(
                        "Independent verification pass. Primary assessment was ${finalDirection.label} " +
                            "for $detectedAsset ($detectedChartTf) with trend '$marketTrend' and pattern '$candlePattern'. " +
                            "Verify from the chart image and ${vision.candles.size} candles. " +
                            "Return verifiedSignal (BUY_UP/SELL_DOWN/WAIT/NO_TRADE), agreesWithPrimary, and short reason."
                    )
                }
                val verifyBuffer = StringBuilder()
                withTimeout(20_000L) {
                    verificationModel.generateContentStream(verifyPrompt).collect { chunk ->
                        chunk.text?.let { verifyBuffer.append(it) }
                    }
                }
                val vJson = JSONObject(verifyBuffer.toString())
                val agrees = vJson.optBoolean("agreesWithPrimary", true)
                val vSignal = runCatching {
                    SignalDirection.valueOf(vJson.optString("verifiedSignal", finalDirection.name))
                }.getOrDefault(finalDirection)
                val vReason = vJson.optString("reason", "")

                if (!agrees && finalDirection != vSignal && finalDirection != SignalDirection.WAIT) {
                    finalDirection = SignalDirection.WAIT
                    explanation = "$explanation Secondary verification flagged conflict ($vReason); downgraded to WAIT."
                    "Conflict -> Downgraded to WAIT"
                } else {
                    "Verified (${vSignal.actionTitle})"
                }
            }.getOrElse { e ->
                if (e is CancellationException) throw e
                Log.w(TAG, "Secondary verification skipped due to transient issue", e)
                "Unavailable (${e.localizedMessage?.take(32) ?: "timeout"})"
            }
        }

        return AiVisionAnalysisOutput(
            detectedAsset = detectedAsset,
            detectedChartTimeframe = detectedChartTf,
            detectedTradeExpiry = detectedExpiry,
            direction = finalDirection,
            marketTrend = marketTrend,
            marketCondition = marketCondition,
            candlestickPattern = candlePattern,
            momentumSummary = momentum,
            volatilitySummary = volatility,
            priceActionNote = priceActionNote,
            higherTimeframeConfirmation = higherTf,
            explanation = explanation,
            modelUsed = usedModelName,
            secondaryVerificationStatus = secondaryStatus
        )
    }
}
