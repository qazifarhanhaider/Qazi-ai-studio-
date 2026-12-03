package com.example.domain.analysis

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.ai.AiChartAnalysisException
import com.example.ai.AiVisionAnalysisOutput
import com.example.ai.GeminiChartAnalyzer
import com.example.data.local.SignalRepository
import com.example.domain.model.AiModelProfile
import com.example.domain.model.AnalysisProgress
import com.example.domain.model.CandlePattern
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.ScanStage
import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TradingSignalEngine(
    private val signalRepository: SignalRepository,
    context: Context? = null,
    private val ocrAnalyzer: ChartOcrAnalyzer = ChartOcrAnalyzer(),
    private val geminiAnalyzer: GeminiChartAnalyzer = GeminiChartAnalyzer(context?.applicationContext)
) {

    companion object {
        private const val TAG = "TradingSignalEngine"
    }

    suspend fun analyzeChartBitmap(
        rawBitmap: Bitmap,
        frameCapturedAtMillis: Long = System.currentTimeMillis(),
        modelProfile: AiModelProfile,
        secondaryVerificationEnabled: Boolean,
        isDemoMode: Boolean,
        onProgress: (AnalysisProgress) -> Unit
    ): TradingSignalResult {
        onProgress(AnalysisProgress(ScanStage.CROPPING, "Detecting chart boundaries & isolating panes..."))

        val vision = withContext(Dispatchers.Default) {
            ChartVisionProcessor.processBitmap(rawBitmap)
        }

        onProgress(
            AnalysisProgress(
                ScanStage.CV_CANDLES,
                "Detected ${vision.candles.size} candles (${vision.greenCandleCount} green / ${vision.redCandleCount} red)"
            )
        )

        onProgress(
            AnalysisProgress(
                ScanStage.OCR_LABELS,
                "Auto-detecting asset pair, timeframe, expiry & price axis..."
            )
        )
        val ocr = ocrAnalyzer.extractLabels(vision.croppedChartBitmap)

        val calibratedVision = if (ocr.visiblePrices.size >= 2) {
            withContext(Dispatchers.Default) {
                ChartVisionProcessor.processBitmap(
                    source = rawBitmap,
                    priceMinHint = ocr.visiblePrices.first(),
                    priceMaxHint = ocr.visiblePrices.last()
                )
            }
        } else {
            vision
        }

        onProgress(
            AnalysisProgress(
                stage = ScanStage.LOCAL_TA,
                detail = "Computing EMAs, RSI, MACD, Bollinger, Momentum & Volatility...",
                countdown = ocr.countdown
            )
        )

        val technicalSnapshot = withContext(Dispatchers.Default) {
            TechnicalAnalysisEngine.buildTechnicalSnapshot(calibratedVision.candles)
        }
        val priceActionSnapshot = withContext(Dispatchers.Default) {
            TechnicalAnalysisEngine.buildPriceActionSnapshot(calibratedVision.candles)
        }
        val detectedPattern = withContext(Dispatchers.Default) {
            TechnicalAnalysisEngine.detectCandlePattern(calibratedVision.candles)
        }

        onProgress(
            AnalysisProgress(
                stage = ScanStage.AI_VISION,
                detail = "Analyzing chart & structure with ${modelProfile.displayName}...",
                countdown = ocr.countdown
            )
        )

        val preliminaryTf = ocr.detectedTimeframe
        val preliminaryMultiTf = if (preliminaryTf != null) {
            withContext(Dispatchers.Default) {
                TechnicalAnalysisEngine.evaluateMultiTimeframes(calibratedVision.candles, preliminaryTf)
            }
        } else {
            emptyList()
        }

        val aiOutput: AiVisionAnalysisOutput = try {
            geminiAnalyzer.analyzeChart(
                chartBitmap = calibratedVision.croppedChartBitmap,
                modelProfile = modelProfile,
                vision = calibratedVision,
                ocr = ocr,
                technical = technicalSnapshot,
                priceAction = priceActionSnapshot,
                runSecondaryVerification = secondaryVerificationEnabled
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Safe local processing fallback: never terminate scanning if Firebase/AI is unavailable.
            val aiError = if (e is AiChartAnalysisException) {
                "${e.category.label}: ${e.userMessage}"
            } else {
                e.localizedMessage ?: "AI Vision unavailable"
            }
            Log.e(TAG, "Gemini AI unavailable; falling back to verified local OHLC/CV pipeline -> $aiError", e)

            onProgress(
                AnalysisProgress(
                    stage = ScanStage.LOCAL_TA,
                    detail = "AI unavailable (${e.localizedMessage?.take(42) ?: "fallback"}); completing local technical analysis...",
                    countdown = ocr.countdown
                )
            )

            val local = withContext(Dispatchers.Default) {
                TechnicalAnalysisEngine.synthesizeLocalSignal(
                    candles = calibratedVision.candles,
                    technical = technicalSnapshot,
                    priceAction = priceActionSnapshot,
                    detectedPattern = detectedPattern,
                    multiTimeframes = preliminaryMultiTf,
                    countdownIsFinalTwoSeconds = ocr.countdown.isFinalTwoSecondsWindow
                )
            }

            AiVisionAnalysisOutput(
                detectedAsset = ocr.headerAssetCandidate ?: ocr.detectedAsset ?: "UNKNOWN ASSET",
                detectedChartTimeframe = ocr.detectedTimeframeLabel ?: "UNKNOWN TIMEFRAME",
                detectedTradeExpiry = ocr.detectedExpiryLabel ?: "UNKNOWN EXPIRY",
                direction = local.direction,
                marketTrend = local.marketDirection,
                marketCondition = local.marketCondition,
                candlestickPattern = local.candlestickPattern,
                momentumSummary = technicalSnapshot.momentumSummary,
                volatilitySummary = technicalSnapshot.volatilitySummary,
                priceActionNote = local.priceActionNote,
                higherTimeframeConfirmation = local.higherTimeframeConfirmation,
                explanation = "${local.rationale} [AI Cloud Fallback Reason: $aiError]",
                modelUsed = "Local CV + Technical Engine",
                secondaryVerificationStatus = aiError
            )
        } finally {
            if (!calibratedVision.croppedChartBitmap.isRecycled) {
                calibratedVision.croppedChartBitmap.recycle()
            }
            if (vision.croppedChartBitmap !== calibratedVision.croppedChartBitmap && !vision.croppedChartBitmap.isRecycled) {
                vision.croppedChartBitmap.recycle()
            }
        }

        // Fuse Asset Detection (Never guess!)
        val (resolvedAsset, assetSource, needsAssetVerify) = resolveAssetDetection(
            ocrAsset = ocr.headerAssetCandidate ?: ocr.detectedAsset,
            aiAsset = aiOutput.detectedAsset
        )

        // Fuse Chart Timeframe Detection (Never confuse with expiry!)
        val (resolvedTimeframe, resolvedTimeframeLabel) = resolveTimeframeDetection(
            ocrTf = ocr.detectedTimeframe,
            ocrLabel = ocr.detectedTimeframeLabel,
            aiLabel = aiOutput.detectedChartTimeframe
        )

        // Fuse Trade Expiry Detection
        val resolvedExpiryLabel = resolveExpiryDetection(
            ocrExpiry = ocr.detectedExpiryLabel,
            aiExpiry = aiOutput.detectedTradeExpiry
        )

        val multiTimeframes = if (resolvedTimeframe != null) {
            withContext(Dispatchers.Default) {
                TechnicalAnalysisEngine.evaluateMultiTimeframes(calibratedVision.candles, resolvedTimeframe)
            }
        } else {
            emptyList()
        }

        val higherTfSummary = multiTimeframes
            .filter { resolvedTimeframe != null && it.timeframe.seconds > resolvedTimeframe.seconds && it.available }
            .joinToString(" • ") { "${it.timeframe.code}: ${it.bias}" }
            .ifBlank { aiOutput.higherTimeframeConfirmation }

        if (secondaryVerificationEnabled) {
            onProgress(
                AnalysisProgress(
                    stage = ScanStage.SECONDARY_VERIFY,
                    detail = "Higher TF & verification: ${aiOutput.secondaryVerificationStatus}",
                    countdown = ocr.countdown
                )
            )
        }

        // Check data freshness & candle closure rules
        val frameAgeMillis = System.currentTimeMillis() - frameCapturedAtMillis
        val isDataStale = frameAgeMillis > 35_000L
        val safeDirection = when {
            calibratedVision.candles.size < 3 -> SignalDirection.NO_TRADE
            isDataStale -> SignalDirection.WAIT
            ocr.countdown.isFinalTwoSecondsWindow && (needsAssetVerify || calibratedVision.candles.size < 8) -> SignalDirection.WAIT
            else -> aiOutput.direction
        }

        val srSummary = buildString {
            if (priceActionSnapshot.supportLevels.isNotEmpty()) {
                append("S: ${priceActionSnapshot.supportLevels.joinToString("/") { String.format("%.4f", it) }}")
            }
            if (priceActionSnapshot.resistanceLevels.isNotEmpty()) {
                if (isNotEmpty()) append(" • ")
                append("R: ${priceActionSnapshot.resistanceLevels.joinToString("/") { String.format("%.4f", it) }}")
            }
            if (isEmpty()) append("Unavailable")
        }

        val dataQuality = when {
            isDataStale -> "Stale Frame (${frameAgeMillis / 1000}s old)"
            calibratedVision.candles.size >= 35 && ocr.visiblePrices.size >= 2 && !needsAssetVerify -> "Verified (Full OHLC + OCR)"
            calibratedVision.candles.size >= 15 -> "Partial (${calibratedVision.candles.size} candles)"
            calibratedVision.candles.size >= 3 -> "Limited (${calibratedVision.candles.size} candles)"
            else -> "Insufficient Chart Data"
        }

        val (confidencePct, sampleCount) = signalRepository.getValidatedConfidence(safeDirection)

        val patternSummary = if (detectedPattern != CandlePattern.NONE) {
            detectedPattern.displayName
        } else {
            aiOutput.candlestickPattern
        }

        val ocrNote = if (!ocr.ocrError.isNullOrBlank()) {
            " (OCR note: ${ocr.ocrError})"
        } else {
            ""
        }

        val result = TradingSignalResult(
            assetName = resolvedAsset,
            assetNeedsVerification = needsAssetVerify,
            assetDetectionSource = assetSource,
            detectedTimeframeLabel = resolvedTimeframeLabel,
            timeframe = resolvedTimeframe,
            detectedExpiryLabel = resolvedExpiryLabel,
            direction = safeDirection,
            timestampMillis = System.currentTimeMillis(),
            marketTrend = aiOutput.marketTrend,
            marketCondition = aiOutput.marketCondition,
            emaSummary = technicalSnapshot.emaStatus,
            rsiSummary = technicalSnapshot.rsiStatus,
            macdSummary = technicalSnapshot.macdStatus,
            bollingerSummary = technicalSnapshot.bollingerStatus,
            priceActionSummary = aiOutput.priceActionNote,
            supportResistanceSummary = srSummary,
            candlestickPattern = patternSummary,
            momentumSummary = technicalSnapshot.momentumSummary.takeIf { !it.startsWith("Unavailable") } ?: aiOutput.momentumSummary,
            volatilitySummary = technicalSnapshot.volatilitySummary.takeIf { !it.startsWith("Unavailable") } ?: aiOutput.volatilitySummary,
            higherTimeframeSummary = higherTfSummary,
            timeframeAgreement = multiTimeframes,
            technicalSnapshot = technicalSnapshot,
            priceAction = priceActionSnapshot,
            explanation = buildString {
                append(aiOutput.explanation)
                if (needsAssetVerify) {
                    append(" Note: Asset pair could not be verified with certainty—please verify chart header.")
                }
                if (calibratedVision.candles.size < 3) {
                    append(" Unsupported chart layout or fewer than 3 candles detected.")
                }
                append(ocrNote)
            },
            dataQuality = dataQuality,
            historicalConfidencePercent = confidencePct,
            historicalSampleCount = sampleCount,
            modelUsed = aiOutput.modelUsed,
            secondaryVerificationStatus = aiOutput.secondaryVerificationStatus,
            ocrDetectedPrice = ocr.latestPriceLabel,
            countdownAtScan = ocr.countdown.rawLabel,
            isDemoMode = isDemoMode,
            backtestOutcome = "PENDING"
        )

        val savedId = signalRepository.saveSignal(result)
        val persistedResult = result.copy(id = savedId)

        onProgress(
            AnalysisProgress(
                stage = ScanStage.COMPLETE,
                detail = "Analysis complete (${persistedResult.direction.actionTitle})",
                countdown = ocr.countdown
            )
        )

        return persistedResult
    }

    internal fun resolveAssetDetection(
        ocrAsset: String?,
        aiAsset: String?
    ): Triple<String, String, Boolean> {
        val cleanOcr = ocrAsset?.trim()?.takeIf { it.isNotBlank() && !it.contains("UNKNOWN", ignoreCase = true) }
        val cleanAi = aiAsset?.trim()?.takeIf { it.isNotBlank() && !it.contains("UNKNOWN", ignoreCase = true) }

        return when {
            cleanOcr != null && cleanAi != null -> {
                val normOcr = cleanOcr.replace(" (OTC)", "").replace(" ", "")
                val normAi = cleanAi.replace(" (OTC)", "").replace(" ", "")
                if (normOcr.equals(normAi, ignoreCase = true)) {
                    Triple(cleanOcr, "Verified (OCR + Vision)", false)
                } else {
                    Triple("UNKNOWN ASSET", "Conflict: OCR($cleanOcr) vs AI($cleanAi)", true)
                }
            }
            cleanOcr != null -> Triple(cleanOcr, "OCR Header", false)
            cleanAi != null -> Triple(cleanAi, "Vision AI", false)
            else -> Triple("UNKNOWN ASSET", "Unreadable — Please verify", true)
        }
    }

    internal fun resolveTimeframeDetection(
        ocrTf: ChartTimeframe?,
        ocrLabel: String?,
        aiLabel: String?
    ): Pair<ChartTimeframe?, String> {
        if (ocrTf != null) {
            return ocrTf to "${ocrTf.label} (${ocrTf.code})"
        }
        val cleanAi = aiLabel?.trim()?.takeIf { it.isNotBlank() && !it.contains("UNKNOWN", ignoreCase = true) }
        if (cleanAi != null) {
            val matched = ChartTimeframe.entries.firstOrNull {
                it.code.equals(cleanAi, ignoreCase = true) || it.label.equals(cleanAi, ignoreCase = true)
            }
            return if (matched != null) {
                matched to "${matched.label} (${matched.code})"
            } else {
                null to cleanAi
            }
        }
        if (!ocrLabel.isNullOrBlank()) {
            return null to ocrLabel
        }
        return null to "UNKNOWN TIMEFRAME"
    }

    internal fun resolveExpiryDetection(
        ocrExpiry: String?,
        aiExpiry: String?
    ): String {
        val cleanOcr = ocrExpiry?.trim()?.takeIf { it.isNotBlank() && !it.contains("UNKNOWN", ignoreCase = true) }
        if (cleanOcr != null) return cleanOcr
        val cleanAi = aiExpiry?.trim()?.takeIf { it.isNotBlank() && !it.contains("UNKNOWN", ignoreCase = true) }
        if (cleanAi != null) return cleanAi
        return "UNKNOWN EXPIRY"
    }
}
