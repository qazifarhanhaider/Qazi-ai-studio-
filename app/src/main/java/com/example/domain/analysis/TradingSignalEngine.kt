package com.example.domain.analysis

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.ai.AiChartAnalysisException
import com.example.ai.AiVisionAnalysisOutput
import com.example.ai.FirebaseBootstrap
import com.example.ai.FirebaseInitStatus
import com.example.ai.GeminiChartAnalyzer
import com.example.data.local.SignalRepository
import com.example.domain.model.AiModelProfile
import com.example.domain.model.AnalysisProgress
import com.example.domain.model.CandleDataQuality
import com.example.domain.model.CandlePattern
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.DetectedCandle
import com.example.domain.model.DiagnosticPipelineStatus
import com.example.domain.model.PriceActionSnapshot
import com.example.domain.model.ScanStage
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TradingSignalResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LastScanEvaluationContext(
    val candles: List<DetectedCandle>,
    val technicalSnapshot: TechnicalSnapshot,
    val priceActionSnapshot: PriceActionSnapshot,
    val detectedPattern: CandlePattern,
    val countdownIsFinalTwoSeconds: Boolean,
    val aiConnected: Boolean,
    val aiOutput: AiVisionAnalysisOutput?,
    val isDataStale: Boolean
)

class TradingSignalEngine(
    private val signalRepository: SignalRepository,
    context: Context? = null,
    private val ocrAnalyzer: ChartOcrAnalyzer = ChartOcrAnalyzer(),
    private val geminiAnalyzer: GeminiChartAnalyzer = GeminiChartAnalyzer(context?.applicationContext)
) {

    private val appContext: Context? = context?.applicationContext ?: context

    companion object {
        private const val TAG = "TradingSignalEngine"
    }

    suspend fun analyzeChartBitmap(
        rawBitmap: Bitmap,
        scanId: Long = System.currentTimeMillis(),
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
                "Detected ${vision.detectedCandlesCount} / Recognized ${vision.recognizedCandlesCount} candles (${vision.greenCandleCount} green / ${vision.redCandleCount} red)"
            )
        )

        onProgress(
            AnalysisProgress(
                ScanStage.OCR_LABELS,
                "Running multi-region OCR for asset pair, timeframe, expiry & price axis..."
            )
        )
        // Run OCR on the full raw screenshot so top headers, bottom trade panels, and right price scales are all readable!
        val ocr = ocrAnalyzer.extractLabels(rawBitmap)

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

        if (calibratedVision !== vision && !vision.croppedChartBitmap.isRecycled) {
            vision.croppedChartBitmap.recycle()
        }

        onProgress(
            AnalysisProgress(
                stage = ScanStage.LOCAL_TA,
                detail = "Computing EMAs, RSI, MACD, Bollinger, ATR, Momentum & Volatility...",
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

        val frameAgeMillis = System.currentTimeMillis() - frameCapturedAtMillis
        val isDataStale = frameAgeMillis > 35_000L
        val preliminaryAssetFound = !(ocr.headerAssetCandidate ?: ocr.detectedAsset).isNullOrBlank()
        val preliminaryTfFound = ocr.detectedTimeframe != null

        val localSynthesis = withContext(Dispatchers.Default) {
            TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = calibratedVision.candles,
                technical = technicalSnapshot,
                priceAction = priceActionSnapshot,
                detectedPattern = detectedPattern,
                multiTimeframes = preliminaryMultiTf,
                countdownIsFinalTwoSeconds = ocr.countdown.isFinalTwoSecondsWindow,
                assetVerified = preliminaryAssetFound,
                timeframeVerified = preliminaryTfFound,
                isDataStale = isDataStale
            )
        }

        var aiConnected = false
        val aiOutput: AiVisionAnalysisOutput = try {
            val out = geminiAnalyzer.analyzeChart(
                chartBitmap = calibratedVision.croppedChartBitmap,
                modelProfile = modelProfile,
                vision = calibratedVision,
                ocr = ocr,
                technical = technicalSnapshot,
                priceAction = priceActionSnapshot,
                runSecondaryVerification = secondaryVerificationEnabled
            )
            aiConnected = true
            out
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Safe local processing fallback: Firebase/AI failures never prevent local CV + OCR + OHLC analysis.
            val aiError = if (e is AiChartAnalysisException) {
                "${e.category.label}: ${e.userMessage}"
            } else {
                e.localizedMessage ?: "AI Vision unavailable"
            }
            Log.w(TAG, "Gemini AI unavailable; completing independent local OHLC/CV/OCR pipeline -> $aiError")

            onProgress(
                AnalysisProgress(
                    stage = ScanStage.LOCAL_TA,
                    detail = "Local OHLC/CV mode active (${calibratedVision.recognizedCandlesCount} candles); finalizing signal...",
                    countdown = ocr.countdown
                )
            )

            AiVisionAnalysisOutput(
                detectedAsset = ocr.headerAssetCandidate ?: ocr.detectedAsset ?: "UNKNOWN ASSET",
                detectedChartTimeframe = ocr.detectedTimeframeLabel ?: "UNKNOWN TIMEFRAME",
                detectedTradeExpiry = ocr.detectedExpiryLabel ?: "UNKNOWN EXPIRY",
                direction = localSynthesis.direction,
                marketTrend = localSynthesis.marketDirection,
                marketCondition = localSynthesis.marketCondition,
                candlestickPattern = localSynthesis.candlestickPattern,
                momentumSummary = technicalSnapshot.momentumSummary,
                volatilitySummary = technicalSnapshot.volatilitySummary,
                priceActionNote = localSynthesis.priceActionNote,
                higherTimeframeConfirmation = localSynthesis.higherTimeframeConfirmation,
                explanation = "${localSynthesis.rationale} [Local Analysis Mode: $aiError]",
                modelUsed = "Local CV + OCR + Technical Engine",
                secondaryVerificationStatus = aiError
            )
        } finally {
            if (!calibratedVision.croppedChartBitmap.isRecycled) {
                calibratedVision.croppedChartBitmap.recycle()
            }
        }

        // Fuse Asset Detection (Never guess!)
        val (resolvedAsset, assetSource, needsAssetVerify) = resolveAssetDetection(
            ocrAsset = ocr.headerAssetCandidate ?: ocr.detectedAsset,
            aiAsset = aiOutput.detectedAsset
        )

        // Fuse Chart Timeframe Detection (Never treat expiry as chart timeframe!)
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
                    detail = "Verification: ${aiOutput.secondaryVerificationStatus}",
                    countdown = ocr.countdown
                )
            )
        }

        // Re-evaluate final weighted synthesis with fused OCR+AI asset/timeframe verification flags
        val recognizedCount = calibratedVision.recognizedCandlesCount
        val detectedCount = calibratedVision.detectedCandlesCount.coerceAtLeast(recognizedCount)
        val timeframeFound = resolvedTimeframe != null || !resolvedTimeframeLabel.contains("UNKNOWN", ignoreCase = true)
        val expiryFound = !resolvedExpiryLabel.contains("UNKNOWN", ignoreCase = true)
        val finalWeightedSynthesis = withContext(Dispatchers.Default) {
            TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = calibratedVision.candles,
                technical = technicalSnapshot,
                priceAction = priceActionSnapshot,
                detectedPattern = detectedPattern,
                multiTimeframes = multiTimeframes,
                countdownIsFinalTwoSeconds = ocr.countdown.isFinalTwoSecondsWindow,
                assetVerified = !needsAssetVerify,
                timeframeVerified = timeframeFound,
                isDataStale = isDataStale
            )
        }

        // Fused signal gate: combine weighted OHLC engine with AI Vision without forcing weak/unsafe entries
        val safeDirection = when {
            recognizedCount < 6 -> SignalDirection.NO_TRADE
            needsAssetVerify && !timeframeFound -> SignalDirection.NO_TRADE
            aiConnected && aiOutput.direction == SignalDirection.NO_TRADE -> SignalDirection.NO_TRADE
            isDataStale -> SignalDirection.WAIT
            recognizedCount < 15 -> SignalDirection.WAIT
            needsAssetVerify || !timeframeFound -> SignalDirection.WAIT
            finalWeightedSynthesis.volatilityAnalysis.isTooWeakToTrade -> SignalDirection.WAIT
            finalWeightedSynthesis.direction == SignalDirection.WAIT &&
                (finalWeightedSynthesis.supportResistanceAnalysis.isBlockingUpside &&
                    finalWeightedSynthesis.bullishScore >= finalWeightedSynthesis.bearishScore) -> SignalDirection.WAIT
            finalWeightedSynthesis.direction == SignalDirection.WAIT &&
                (finalWeightedSynthesis.supportResistanceAnalysis.isBlockingDownside &&
                    finalWeightedSynthesis.bearishScore >= finalWeightedSynthesis.bullishScore) -> SignalDirection.WAIT
            // If AI & Weighted Engine point in directly opposite directional ways, hold WAIT for safety
            aiConnected &&
                aiOutput.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN) &&
                finalWeightedSynthesis.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN) &&
                aiOutput.direction != finalWeightedSynthesis.direction -> SignalDirection.WAIT
            // Honor weighted engine directional decision once all quality checks & thresholds pass
            finalWeightedSynthesis.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN) ->
                finalWeightedSynthesis.direction
            // Otherwise honor AI directional bias only if effective score reaches >= 60 with clear margin and S/R clearance
            aiConnected && aiOutput.direction == SignalDirection.BUY_UP &&
                !finalWeightedSynthesis.supportResistanceAnalysis.isBlockingUpside &&
                (finalWeightedSynthesis.bullishScore - finalWeightedSynthesis.missingIndicatorPenalty) >= 60 &&
                finalWeightedSynthesis.bullishScore > finalWeightedSynthesis.bearishScore + 15 -> SignalDirection.BUY_UP
            aiConnected && aiOutput.direction == SignalDirection.SELL_DOWN &&
                !finalWeightedSynthesis.supportResistanceAnalysis.isBlockingDownside &&
                (finalWeightedSynthesis.bearishScore - finalWeightedSynthesis.missingIndicatorPenalty) >= 60 &&
                finalWeightedSynthesis.bearishScore > finalWeightedSynthesis.bullishScore + 15 -> SignalDirection.SELL_DOWN
            else -> SignalDirection.WAIT
        }

        val finalStrengthLabel = when (safeDirection) {
            SignalDirection.BUY_UP ->
                if (finalWeightedSynthesis.signalStrengthLabel == "Strong UP") "Strong UP" else "UP"
            SignalDirection.SELL_DOWN ->
                if (finalWeightedSynthesis.signalStrengthLabel == "Strong DOWN") "Strong DOWN" else "DOWN"
            SignalDirection.WAIT -> "WAIT"
            SignalDirection.NO_TRADE -> "NO TRADE"
        }

        val shortDecisionText = when {
            safeDirection == SignalDirection.WAIT &&
                aiConnected &&
                aiOutput.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN) &&
                finalWeightedSynthesis.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN) &&
                aiOutput.direction != finalWeightedSynthesis.direction ->
                "Held at WAIT: Gemini Vision (${aiOutput.direction.actionTitle}) and OHLC weighted engine (${finalWeightedSynthesis.direction.actionTitle}) disagreed."
            else -> finalWeightedSynthesis.shortDecisionReason
        }

        val srLevelsText = buildString {
            if (priceActionSnapshot.supportLevels.isNotEmpty()) {
                append("S: ${priceActionSnapshot.supportLevels.joinToString("/") { String.format("%.4f", it) }}")
            }
            if (priceActionSnapshot.resistanceLevels.isNotEmpty()) {
                if (isNotEmpty()) append(" • ")
                append("R: ${priceActionSnapshot.resistanceLevels.joinToString("/") { String.format("%.4f", it) }}")
            }
        }
        val srSummary = if (srLevelsText.isNotEmpty()) {
            "$srLevelsText (${finalWeightedSynthesis.supportResistanceAnalysis.summary})"
        } else {
            finalWeightedSynthesis.supportResistanceAnalysis.summary
        }

        val qualityTier = when {
            recognizedCount >= 20 && !isDataStale -> CandleDataQuality.GOOD
            recognizedCount >= 10 -> CandleDataQuality.PARTIAL
            else -> CandleDataQuality.INSUFFICIENT
        }

        val dataQualityLabel = when (qualityTier) {
            CandleDataQuality.GOOD ->
                if (ocr.visiblePrices.size >= 2 && !needsAssetVerify) {
                    "GOOD ($recognizedCount candles • OHLC + OCR)"
                } else {
                    "GOOD ($recognizedCount candles)"
                }
            CandleDataQuality.PARTIAL -> "PARTIAL ($recognizedCount candles)"
            CandleDataQuality.INSUFFICIENT -> "INSUFFICIENT ($recognizedCount candles)"
        }

        val (confidencePct, sampleCount) = signalRepository.getValidatedConfidence(safeDirection)

        val patternSummary = if (detectedPattern != CandlePattern.NONE) {
            detectedPattern.displayName
        } else {
            aiOutput.candlestickPattern
        }

        val ocrSucceeded = ocr.rawLinesCount > 0 && ocr.ocrError == null
        val (firebaseStatus, firebaseDetail) = if (appContext != null) {
            when (val status = FirebaseBootstrap.diagnose(appContext)) {
                is FirebaseInitStatus.Ready ->
                    "CONNECTED" to "Project: ${status.projectId ?: "configured"} • App Check=${if (status.appCheckConfigured) "active" else "pending"}"
                is FirebaseInitStatus.Unavailable ->
                    if (status.missingConfigResource) {
                        "NOT REQUIRED" to "Local analysis independent • ${status.reason}"
                    } else {
                        "FAILED" to status.reason
                    }
            }
        } else {
            "NOT REQUIRED" to "Headless/test context without Android Firebase resources"
        }

        val diagnostics = DiagnosticPipelineStatus(
            screenCaptureStatus = "SUCCESS",
            ocrStatus = if (ocrSucceeded) "SUCCESS (${ocr.rawLinesCount} lines)" else if (ocr.rawLinesCount > 0) "PARTIAL (${ocr.ocrError})" else "FAILED",
            assetDetectionStatus = if (!needsAssetVerify) "SUCCESS ($resolvedAsset)" else "FAILED",
            timeframeDetectionStatus = if (timeframeFound) "SUCCESS ($resolvedTimeframeLabel)" else "FAILED",
            expiryDetectionStatus = if (expiryFound) "SUCCESS ($resolvedExpiryLabel)" else "FAILED",
            detectedCandlesCount = detectedCount,
            recognizedCandlesCount = recognizedCount,
            ohlcDataStatus = if (recognizedCount >= 15) "AVAILABLE ($recognizedCount candles)" else "INSUFFICIENT ($recognizedCount candles)",
            firebaseStatus = firebaseStatus,
            firebaseDetail = firebaseDetail,
            aiModelStatus = if (aiConnected) "CONNECTED (${aiOutput.modelUsed})" else "FAILED (Local Fallback Active)",
            analysisStatus = if (recognizedCount >= 6) "COMPLETE" else "INCOMPLETE (Insufficient Candles)",
            externalHistoricalDataStatus = "Not Connected (Screenshot-Only Mode)"
        )

        val ocrNote = if (!ocr.ocrError.isNullOrBlank()) {
            " (OCR note: ${ocr.ocrError})"
        } else {
            ""
        }

        val entryPriceNumeric = ocr.visiblePrices.lastOrNull() ?: calibratedVision.candles.lastOrNull()?.close

        val isConfirmedEntrySetup = safeDirection == SignalDirection.BUY_UP || safeDirection == SignalDirection.SELL_DOWN
        // NEVER fabricate UP/DOWN dominantBiasDirection when chart evidence is inconclusive or data is insufficient
        val resolvedDominantBias = safeDirection
        val resolvedBiasNote = when {
            safeDirection == SignalDirection.NO_TRADE -> shortDecisionText
            isConfirmedEntrySetup -> "VALIDATED SIGNAL"
            else -> shortDecisionText
        }

        val recognitionConf = calibratedVision.recognitionConfidence
        val calibratedConfidencePct = if (isConfirmedEntrySetup) {
            val taConf = finalWeightedSynthesis.confidencePercent.takeIf { it > 0 } ?: finalWeightedSynthesis.signalScore
            val aiBoost = if (aiConnected && aiOutput.direction == safeDirection) 5 else 0
            (((taConf * 0.78) + (recognitionConf * 0.22)) + aiBoost).toInt().coerceIn(50, 96)
        } else {
            0
        }

        val result = TradingSignalResult(
            scanId = scanId,
            assetName = resolvedAsset,
            assetNeedsVerification = needsAssetVerify,
            assetDetectionSource = assetSource,
            detectedTimeframeLabel = resolvedTimeframeLabel,
            timeframeNeedsVerification = !timeframeFound,
            timeframe = resolvedTimeframe,
            detectedExpiryLabel = resolvedExpiryLabel,
            expiryNeedsVerification = !expiryFound,
            direction = safeDirection,
            dominantBiasDirection = resolvedDominantBias,
            isConfirmedEntrySetup = isConfirmedEntrySetup,
            directionalBiasNote = resolvedBiasNote,
            signalStrengthLabel = finalStrengthLabel,
            signalScore = finalWeightedSynthesis.signalScore,
            confidencePercent = calibratedConfidencePct,
            recognitionConfidence = recognitionConf,
            bullishScore = finalWeightedSynthesis.bullishScore,
            bearishScore = finalWeightedSynthesis.bearishScore,
            neutralConflictScore = finalWeightedSynthesis.neutralConflictScore,
            missingIndicatorPenalty = finalWeightedSynthesis.missingIndicatorPenalty,
            missingIndicatorNote = finalWeightedSynthesis.missingIndicatorNote,
            supportResistanceRisk = finalWeightedSynthesis.supportResistanceRisk,
            shortDecisionReason = shortDecisionText,
            whyDecisionTitle = finalWeightedSynthesis.whyDecisionTitle,
            strongestSupportingEvidence = finalWeightedSynthesis.strongestSupportingEvidence,
            biggestRisk = finalWeightedSynthesis.biggestRisk,
            indicatorTelemetryLine = finalWeightedSynthesis.indicatorTelemetryLine,
            scoreBreakdown = finalWeightedSynthesis.scoreBreakdown,
            supportResistanceAnalysis = finalWeightedSynthesis.supportResistanceAnalysis,
            volatilityAnalysis = finalWeightedSynthesis.volatilityAnalysis,
            qualityChecks = finalWeightedSynthesis.qualityChecks,
            mainReasons = finalWeightedSynthesis.mainReasons,
            indicatorAgreementSummary = finalWeightedSynthesis.indicatorAgreementSummary,
            timestampMillis = System.currentTimeMillis(),
            marketTrend = finalWeightedSynthesis.marketDirection,
            marketCondition = finalWeightedSynthesis.marketCondition,
            emaSummary = technicalSnapshot.emaStatus,
            rsiSummary = technicalSnapshot.rsiStatus,
            macdSummary = technicalSnapshot.macdStatus,
            bollingerSummary = technicalSnapshot.bollingerStatus,
            priceActionSummary = aiOutput.priceActionNote,
            supportResistanceSummary = srSummary,
            candlestickPattern = patternSummary,
            momentumSummary = technicalSnapshot.momentumSummary.takeIf { !it.startsWith("Insufficient") } ?: aiOutput.momentumSummary,
            volatilitySummary = finalWeightedSynthesis.volatilityAnalysis.label,
            higherTimeframeSummary = higherTfSummary,
            timeframeAgreement = multiTimeframes,
            technicalSnapshot = technicalSnapshot,
            priceAction = priceActionSnapshot,
            explanation = buildString {
                append(finalWeightedSynthesis.rationale)
                if (aiConnected && aiOutput.explanation.isNotBlank()) {
                    append(" Vision AI: ${aiOutput.explanation}")
                }
                if (needsAssetVerify) {
                    append(" Asset pair unreadable—manual confirmation available.")
                }
                if (!timeframeFound) {
                    append(" Chart timeframe unreadable—manual selection available.")
                }
                if (!expiryFound) {
                    append(" Trade expiry unreadable—manual selection available.")
                }
                if (recognizedCount < 6) {
                    append(" NO TRADE: Fewer than 6 candles recognized inside chart boundaries.")
                }
                append(ocrNote)
            },
            dataQuality = dataQualityLabel,
            detectedCandleCount = detectedCount,
            recognizedCandleCount = recognizedCount,
            candleQualityTier = qualityTier,
            dataSourceMode = "Screenshot-Only Analysis (No External Market API)",
            diagnosticStatus = diagnostics,
            historicalConfidencePercent = confidencePct,
            historicalSampleCount = sampleCount,
            modelUsed = aiOutput.modelUsed,
            secondaryVerificationStatus = aiOutput.secondaryVerificationStatus,
            ocrDetectedPrice = ocr.latestPriceLabel,
            entryPrice = entryPriceNumeric,
            verifiedPayoutRate = ocr.verifiedPayoutPercent?.let { it / 100.0 },
            countdownAtScan = ocr.countdown.rawLabel,
            isDemoMode = isDemoMode,
            backtestOutcome = "PENDING",
            strengthCategory = finalWeightedSynthesis.strengthCategory
        )

        val savedId = signalRepository.saveSignal(result)
        val persistedResult = result.copy(id = savedId)
        latestEvaluationContext = LastScanEvaluationContext(
            candles = calibratedVision.candles,
            technicalSnapshot = technicalSnapshot,
            priceActionSnapshot = priceActionSnapshot,
            detectedPattern = detectedPattern,
            countdownIsFinalTwoSeconds = ocr.countdown.isFinalTwoSecondsWindow,
            aiConnected = aiConnected,
            aiOutput = aiOutput,
            isDataStale = isDataStale
        )

        onProgress(
            AnalysisProgress(
                stage = ScanStage.COMPLETE,
                detail = "Analysis complete (${persistedResult.signalStrengthLabel})",
                countdown = ocr.countdown
            )
        )

        return persistedResult
    }

    @Volatile
    var latestEvaluationContext: LastScanEvaluationContext? = null
        private set

    suspend fun reEvaluateWithManualCorrection(
        previous: TradingSignalResult,
        context: LastScanEvaluationContext? = latestEvaluationContext,
        manualAsset: String? = null,
        manualTimeframe: ChartTimeframe? = null,
        manualExpiry: String? = null
    ): TradingSignalResult {
        val cleanAsset = manualAsset?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
        val resolvedAsset = cleanAsset ?: previous.assetName
        val assetNeedsVerify = resolvedAsset.contains("UNKNOWN", ignoreCase = true)
        val assetSource = if (cleanAsset != null) "Manual Confirmation" else previous.assetDetectionSource

        val resolvedTf = manualTimeframe ?: previous.timeframe
        val resolvedTfLabel = when {
            manualTimeframe != null -> "${manualTimeframe.label} (${manualTimeframe.code}) [Manual]"
            else -> previous.detectedTimeframeLabel
        }
        val tfFound = resolvedTf != null || !resolvedTfLabel.contains("UNKNOWN", ignoreCase = true)

        val cleanExpiry = manualExpiry?.trim()?.takeIf { it.isNotBlank() }
        val resolvedExpiry = cleanExpiry ?: previous.detectedExpiryLabel
        val expiryFound = !resolvedExpiry.contains("UNKNOWN", ignoreCase = true)

        val ctx = context
        if (ctx == null || ctx.candles.isEmpty()) {
            val simpleUpdate = previous.copy(
                assetName = resolvedAsset,
                assetNeedsVerification = assetNeedsVerify,
                assetDetectionSource = assetSource,
                timeframe = resolvedTf,
                detectedTimeframeLabel = resolvedTfLabel,
                timeframeNeedsVerification = !tfFound,
                detectedExpiryLabel = resolvedExpiry,
                expiryNeedsVerification = !expiryFound
            )
            signalRepository.updateSignalResult(simpleUpdate)
            return simpleUpdate
        }

        val multiTimeframes = if (resolvedTf != null) {
            withContext(Dispatchers.Default) {
                TechnicalAnalysisEngine.evaluateMultiTimeframes(ctx.candles, resolvedTf)
            }
        } else {
            emptyList()
        }

        val synth = withContext(Dispatchers.Default) {
            TechnicalAnalysisEngine.synthesizeLocalSignal(
                candles = ctx.candles,
                technical = ctx.technicalSnapshot,
                priceAction = ctx.priceActionSnapshot,
                detectedPattern = ctx.detectedPattern,
                multiTimeframes = multiTimeframes,
                countdownIsFinalTwoSeconds = ctx.countdownIsFinalTwoSeconds,
                assetVerified = !assetNeedsVerify,
                timeframeVerified = tfFound,
                isDataStale = ctx.isDataStale
            )
        }

        val aiOut = ctx.aiOutput
        val aiConnected = ctx.aiConnected && aiOut != null
        val safeDirection = when {
            ctx.candles.size < 6 -> SignalDirection.NO_TRADE
            assetNeedsVerify && !tfFound -> SignalDirection.NO_TRADE
            aiConnected && aiOut!!.direction == SignalDirection.NO_TRADE -> SignalDirection.NO_TRADE
            ctx.isDataStale -> SignalDirection.WAIT
            ctx.candles.size < 15 -> SignalDirection.WAIT
            assetNeedsVerify || !tfFound -> SignalDirection.WAIT
            synth.volatilityAnalysis.isTooWeakToTrade -> SignalDirection.WAIT
            synth.direction == SignalDirection.WAIT &&
                (synth.supportResistanceAnalysis.isBlockingUpside && synth.bullishScore >= synth.bearishScore) -> SignalDirection.WAIT
            synth.direction == SignalDirection.WAIT &&
                (synth.supportResistanceAnalysis.isBlockingDownside && synth.bearishScore >= synth.bullishScore) -> SignalDirection.WAIT
            aiConnected &&
                aiOut!!.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN) &&
                synth.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN) &&
                aiOut.direction != synth.direction -> SignalDirection.WAIT
            synth.direction in setOf(SignalDirection.BUY_UP, SignalDirection.SELL_DOWN) -> synth.direction
            else -> SignalDirection.WAIT
        }

        val strengthLabel = when (safeDirection) {
            SignalDirection.BUY_UP -> if (synth.signalStrengthLabel == "Strong UP") "Strong UP" else "UP"
            SignalDirection.SELL_DOWN -> if (synth.signalStrengthLabel == "Strong DOWN") "Strong DOWN" else "DOWN"
            SignalDirection.WAIT -> "WAIT"
            SignalDirection.NO_TRADE -> "NO TRADE"
        }

        val higherTfSummary = multiTimeframes
            .filter { resolvedTf != null && it.timeframe.seconds > resolvedTf.seconds && it.available }
            .joinToString(" • ") { "${it.timeframe.code}: ${it.bias}" }
            .ifBlank { synth.higherTimeframeConfirmation }

        val updatedDiag = previous.diagnosticStatus.copy(
            assetDetectionStatus = if (!assetNeedsVerify) {
                if (cleanAsset != null) "MANUAL ($resolvedAsset)" else "SUCCESS ($resolvedAsset)"
            } else "FAILED",
            timeframeDetectionStatus = if (tfFound) {
                if (manualTimeframe != null) "MANUAL ($resolvedTfLabel)" else "SUCCESS ($resolvedTfLabel)"
            } else "FAILED",
            expiryDetectionStatus = if (expiryFound) {
                if (cleanExpiry != null) "MANUAL ($resolvedExpiry)" else "SUCCESS ($resolvedExpiry)"
            } else "FAILED"
        )

        val manualConfirmed = safeDirection == SignalDirection.BUY_UP || safeDirection == SignalDirection.SELL_DOWN
        val manualBias = safeDirection
        val manualBiasNote = when {
            safeDirection == SignalDirection.NO_TRADE -> synth.shortDecisionReason
            manualConfirmed -> "VALIDATED SIGNAL"
            else -> synth.shortDecisionReason
        }
        val updatedConfidence = if (manualConfirmed) {
            val taConf = synth.confidencePercent.takeIf { it > 0 } ?: synth.signalScore
            (((taConf * 0.78) + (previous.recognitionConfidence.coerceAtLeast(50) * 0.22))).toInt().coerceIn(50, 96)
        } else {
            0
        }

        val updatedResult = previous.copy(
            assetName = resolvedAsset,
            assetNeedsVerification = assetNeedsVerify,
            assetDetectionSource = assetSource,
            detectedTimeframeLabel = resolvedTfLabel,
            timeframeNeedsVerification = !tfFound,
            timeframe = resolvedTf,
            detectedExpiryLabel = resolvedExpiry,
            expiryNeedsVerification = !expiryFound,
            direction = safeDirection,
            dominantBiasDirection = manualBias,
            isConfirmedEntrySetup = manualConfirmed,
            directionalBiasNote = manualBiasNote,
            signalStrengthLabel = strengthLabel,
            signalScore = synth.signalScore,
            confidencePercent = updatedConfidence,
            bullishScore = synth.bullishScore,
            bearishScore = synth.bearishScore,
            neutralConflictScore = synth.neutralConflictScore,
            missingIndicatorPenalty = synth.missingIndicatorPenalty,
            missingIndicatorNote = synth.missingIndicatorNote,
            supportResistanceRisk = synth.supportResistanceRisk,
            shortDecisionReason = synth.shortDecisionReason,
            whyDecisionTitle = synth.whyDecisionTitle,
            strongestSupportingEvidence = synth.strongestSupportingEvidence,
            biggestRisk = synth.biggestRisk,
            indicatorTelemetryLine = synth.indicatorTelemetryLine,
            scoreBreakdown = synth.scoreBreakdown,
            supportResistanceAnalysis = synth.supportResistanceAnalysis,
            volatilityAnalysis = synth.volatilityAnalysis,
            qualityChecks = synth.qualityChecks,
            mainReasons = synth.mainReasons,
            indicatorAgreementSummary = synth.indicatorAgreementSummary,
            marketTrend = synth.marketDirection,
            marketCondition = synth.marketCondition,
            higherTimeframeSummary = higherTfSummary,
            timeframeAgreement = multiTimeframes,
            diagnosticStatus = updatedDiag,
            explanation = synth.rationale,
            strengthCategory = synth.strengthCategory
        )
        signalRepository.updateSignalResult(updatedResult)
        return updatedResult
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
                    Triple(cleanOcr, "OCR Header (Vision disagreed: $cleanAi)", false)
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
