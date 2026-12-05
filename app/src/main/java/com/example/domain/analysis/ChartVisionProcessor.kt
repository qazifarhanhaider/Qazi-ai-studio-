package com.example.domain.analysis

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.example.domain.model.CandleDataQuality
import com.example.domain.model.DetectedCandle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class VisionChartExtraction(
    val croppedChartBitmap: Bitmap,
    val candles: List<DetectedCandle>,
    val detectedCandlesCount: Int = candles.size,
    val recognizedCandlesCount: Int = candles.size,
    val averageCandleWidthPx: Double = 0.0,
    val averageCandleSpacingPx: Double = 0.0,
    val dataQualityTier: CandleDataQuality = CandleDataQuality.INSUFFICIENT,
    val recognitionConfidence: Int = 0,
    val hasIndicatorPane: Boolean,
    val greenCandleCount: Int,
    val redCandleCount: Int,
    val chartRegion: Rect
)

object ChartVisionProcessor {

    private data class BgColor(val r: Int, val g: Int, val b: Int)

    private data class ColAnalysis(
        val x: Int,
        val bullBodySpan: Int,
        val bearBodySpan: Int,
        val bullTotalHits: Int,
        val bearTotalHits: Int,
        val bullMinY: Int,
        val bullMaxY: Int,
        val bearMinY: Int,
        val bearMaxY: Int
    ) {
        val dominantPolarity: Int
            get() = when {
                bullBodySpan > bearBodySpan -> 1
                bearBodySpan > bullBodySpan -> -1
                bullTotalHits > bearTotalHits -> 1
                bearTotalHits > bullTotalHits -> -1
                else -> 0
            }

        val activeBodySpan: Int
            get() = max(bullBodySpan, bearBodySpan)

        fun bodyCenterY(polarity: Int): Int =
            if (polarity == 1 && bullMinY != Int.MAX_VALUE) (bullMinY + bullMaxY) / 2
            else if (polarity == -1 && bearMinY != Int.MAX_VALUE) (bearMinY + bearMaxY) / 2
            else Int.MIN_VALUE
    }

    private data class RawSegment(
        val startX: Int,
        val endX: Int,
        val polarity: Int
    ) {
        val width: Int get() = (endX - startX + 1).coerceAtLeast(1)
        val centerX: Int get() = (startX + endX) / 2
    }

    fun processBitmap(
        source: Bitmap,
        priceMinHint: Double? = null,
        priceMaxHint: Double? = null
    ): VisionChartExtraction {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)

        // Work at crisp native pixels (downscale only ultra-large > 1440px bitmaps WITHOUT bilinear blur)
        val workScale = if (srcW > 1440) 1440f / srcW.toFloat() else 1f
        val workW = max(64, (srcW * workScale).roundToInt())
        val workH = max(64, (srcH * workScale).roundToInt())
        val workBmp = if (workScale < 0.99f) {
            Bitmap.createScaledBitmap(source, workW, workH, false)
        } else {
            source
        }

        val pixels = IntArray(workW * workH)
        workBmp.getPixels(pixels, 0, workW, 0, 0, workW, workH)

        // 1. Estimate dominant chart background color in interior sample window
        val bg = estimateChartBackground(pixels, workW, workH)

        // 2. Detect true chart plot boundaries (excludes Chrome bar, broker headers, bottom trade buttons, right price axis)
        val bounds = detectChartBoundaries(pixels, workW, workH, bg)
        val plotRectWork = bounds.plotRect
        val hasIndicatorPane = bounds.hasIndicatorPane

        // 3. Build cropped chart bitmap for Gemini Vision & inspection (scaled cleanly <= 1024px wide)
        val croppedRaw = Bitmap.createBitmap(
            workBmp,
            plotRectWork.left.coerceIn(0, workW - 1),
            plotRectWork.top.coerceIn(0, workH - 1),
            plotRectWork.width().coerceIn(1, workW - plotRectWork.left.coerceIn(0, workW - 1)),
            plotRectWork.height().coerceIn(1, workH - plotRectWork.top.coerceIn(0, workH - 1))
        )
        if (workBmp !== source && !workBmp.isRecycled) {
            workBmp.recycle()
        }

        val targetWidth = min(1024, croppedRaw.width)
        val outScale = targetWidth.toFloat() / croppedRaw.width.toFloat()
        val targetHeight = max(64, (croppedRaw.height * outScale).roundToInt())
        val visionBitmap = if (targetWidth != croppedRaw.width) {
            Bitmap.createScaledBitmap(croppedRaw, targetWidth, targetHeight, true)
        } else {
            croppedRaw
        }
        if (visionBitmap !== croppedRaw) {
            croppedRaw.recycle()
        }

        // 4. Segment candles directly on crisp native work pixels inside detected chart plot
        val segmentation = extractCandlesFromPlot(
            pixels = pixels,
            imgWidth = workW,
            plotRect = plotRectWork,
            bg = bg,
            priceMinHint = priceMinHint,
            priceMaxHint = priceMaxHint
        )

        val candles = segmentation.candles
        val greenCount = candles.count { it.isBullish }
        val redCount = candles.count { !it.isBullish }

        val qualityTier = when {
            candles.size >= 20 -> CandleDataQuality.GOOD
            candles.size >= 10 -> CandleDataQuality.PARTIAL
            else -> CandleDataQuality.INSUFFICIENT
        }

        val recognitionConfidence = computeRecognitionConfidence(
            candles = candles,
            avgWidthPx = segmentation.avgWidthPx,
            avgSpacingPx = segmentation.avgSpacingPx,
            hasPriceScale = priceMinHint != null && priceMaxHint != null && priceMaxHint > priceMinHint
        )

        val sourceChartRect = Rect(
            (plotRectWork.left / workScale).roundToInt().coerceIn(0, srcW - 1),
            (plotRectWork.top / workScale).roundToInt().coerceIn(0, srcH - 1),
            (plotRectWork.right / workScale).roundToInt().coerceIn(1, srcW),
            (plotRectWork.bottom / workScale).roundToInt().coerceIn(1, srcH)
        )

        return VisionChartExtraction(
            croppedChartBitmap = visionBitmap,
            candles = candles,
            detectedCandlesCount = segmentation.rawDetectedCount,
            recognizedCandlesCount = candles.size,
            averageCandleWidthPx = segmentation.avgWidthPx,
            averageCandleSpacingPx = segmentation.avgSpacingPx,
            dataQualityTier = qualityTier,
            recognitionConfidence = recognitionConfidence,
            hasIndicatorPane = hasIndicatorPane,
            greenCandleCount = greenCount,
            redCandleCount = redCount,
            chartRegion = sourceChartRect
        )
    }

    private fun computeRecognitionConfidence(
        candles: List<DetectedCandle>,
        avgWidthPx: Double,
        avgSpacingPx: Double,
        hasPriceScale: Boolean
    ): Int {
        if (candles.isEmpty()) return 0
        val countPts = ((candles.size.coerceAtMost(35) / 35.0) * 40.0).roundToInt()
        val widthPts = when {
            avgWidthPx in 3.0..28.0 -> 20
            avgWidthPx >= 2.0 -> 12
            else -> 4
        }
        val spacingPts = if (avgSpacingPx >= avgWidthPx * 0.9 && avgSpacingPx <= 60.0) 20 else 8
        val validBodyRatioCount = candles.count { (it.high - it.low) > 0.0 && (it.bodyRatio > 0.0 || it.upperWickRatio > 0.0 || it.lowerWickRatio > 0.0) }
        val clarityPts = ((validBodyRatioCount.toDouble() / candles.size.toDouble()) * 10.0).roundToInt()
        val scalePts = if (hasPriceScale) 10 else 0
        return (countPts + widthPts + spacingPts + clarityPts + scalePts).coerceIn(0, 100)
    }

    private fun estimateChartBackground(pixels: IntArray, width: Int, height: Int): BgColor {
        val counts = HashMap<Int, Int>(64)
        val sums = HashMap<Int, LongArray>(64)
        val xStart = (width * 0.10f).toInt()
        val xEnd = (width * 0.78f).toInt()
        val yStart = (height * 0.22f).toInt()
        val yEnd = (height * 0.68f).toInt()

        for (y in yStart until yEnd step 2) {
            val rowOffset = y * width
            for (x in xStart until xEnd step 2) {
                val c = pixels[rowOffset + x]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                // Ignore strongly saturated candle/UI colors when estimating background canvas
                val maxCh = max(r, max(g, b))
                val minCh = min(r, min(g, b))
                if (maxCh - minCh > 45 && maxCh > 90) continue

                val bucket = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
                counts[bucket] = (counts[bucket] ?: 0) + 1
                val acc = sums.getOrPut(bucket) { LongArray(4) }
                acc[0] += r.toLong()
                acc[1] += g.toLong()
                acc[2] += b.toLong()
                acc[3] += 1L
            }
        }

        val bestBucket = counts.maxByOrNull { it.value }?.key
        val bestAcc = bestBucket?.let { sums[it] }
        return if (bestAcc != null && bestAcc[3] > 0L) {
            BgColor(
                r = (bestAcc[0] / bestAcc[3]).toInt(),
                g = (bestAcc[1] / bestAcc[3]).toInt(),
                b = (bestAcc[2] / bestAcc[3]).toInt()
            )
        } else {
            BgColor(16, 20, 30)
        }
    }

    private fun isBackgroundLike(color: Int, bg: BgColor): Boolean {
        val dr = abs(Color.red(color) - bg.r)
        val dg = abs(Color.green(color) - bg.g)
        val db = abs(Color.blue(color) - bg.b)
        return dr <= 26 && dg <= 26 && db <= 26
    }

    private data class PlotBoundsResult(
        val plotRect: Rect,
        val hasIndicatorPane: Boolean
    )

    private fun detectChartBoundaries(
        pixels: IntArray,
        width: Int,
        height: Int,
        bg: BgColor
    ): PlotBoundsResult {
        val sampleLeft = (width * 0.08f).toInt()
        val sampleRight = (width * 0.78f).toInt().coerceAtLeast(sampleLeft + 1)
        val sampleSpan = ((sampleRight - sampleLeft) / 2).coerceAtLeast(1)

        val rowBgFrac = FloatArray(height)
        val rowCandleHits = IntArray(height)
        for (y in 0 until height) {
            var bgHits = 0
            var cHits = 0
            val rowOffset = y * width
            for (x in sampleLeft until sampleRight step 2) {
                val p = pixels[rowOffset + x]
                if (isBackgroundLike(p, bg)) bgHits++
                if (classifyCandlePixel(p, bg) != 0) cHits++
            }
            rowBgFrac[y] = bgHits.toFloat() / sampleSpan.toFloat()
            rowCandleHits[y] = cHits
        }

        // Find anchor row inside middle band where background uniformity is clearly plot-like
        val searchStartY = (height * 0.18f).toInt()
        val searchEndY = (height * 0.72f).toInt()
        var anchorY = height / 2
        var bestScore = -1f
        for (y in searchStartY until searchEndY) {
            val score = rowBgFrac[y] + (if (rowCandleHits[y] > 0) 0.15f else 0f)
            if (score > bestScore) {
                bestScore = score
                anchorY = y
            }
        }

        // Expand upward until solid top UI chrome (Chrome bar / asset selector) or top safe edge
        val minTopLimit = (height * 0.05f).toInt()
        var topY = anchorY
        var nonPlotStreak = 0
        for (y in anchorY downTo minTopLimit) {
            if (rowBgFrac[y] >= 0.44f || rowCandleHits[y] >= 2) {
                topY = y
                nonPlotStreak = 0
            } else {
                nonPlotStreak++
                if (nonPlotStreak >= 5) break
            }
        }

        // Expand downward until solid bottom trade panel (BUY/SELL buttons) or bottom margin
        val maxBotLimit = (height * 0.94f).toInt()
        var bottomY = anchorY
        nonPlotStreak = 0
        for (y in anchorY until maxBotLimit) {
            if (rowBgFrac[y] >= 0.44f || (rowCandleHits[y] in 2..(sampleSpan / 2))) {
                bottomY = y
                nonPlotStreak = 0
            } else {
                nonPlotStreak++
                if (nonPlotStreak >= 6) break
            }
        }

        // Fallback if plot height looks collapsed
        if ((bottomY - topY) < height * 0.25f) {
            topY = (height * 0.08f).toInt()
            bottomY = (height * 0.86f).toInt()
        }

        // Check for optional RSI / MACD sub-pane inside bottom 35% of detected plot ONLY across a clean multi-row divider gap
        var hasIndicatorPane = false
        val subStart = topY + ((bottomY - topY) * 0.62f).toInt()
        val subEnd = topY + ((bottomY - topY) * 0.89f).toInt()
        if (subEnd > subStart + 24) {
            var emptyGapRows = 0
            for (y in subStart until subEnd) {
                if (rowCandleHits[y] <= 1) {
                    emptyGapRows++
                    if (emptyGapRows >= 8) {
                        val checkBelowA = min(bottomY - 2, y + 14)
                        val checkBelowB = min(bottomY - 2, y + 24)
                        var belowNonBg = 0
                        val offsetA = checkBelowA * width
                        val offsetB = checkBelowB * width
                        for (x in sampleLeft until sampleRight step 4) {
                            if (!isBackgroundLike(pixels[offsetA + x], bg) || !isBackgroundLike(pixels[offsetB + x], bg)) {
                                belowNonBg++
                            }
                        }
                        if (belowNonBg in (width / 22)..(width / 7) && rowBgFrac[checkBelowA] >= 0.58f) {
                            bottomY = (y - emptyGapRows + 2).coerceAtLeast(topY + (height * 0.45f).toInt())
                            hasIndicatorPane = true
                            break
                        }
                    }
                } else {
                    emptyGapRows = 0
                }
            }
        }

        // Horizontal boundaries: exclude left navigation rails & right price axis / trade execution column
        val colBgFrac = FloatArray(width)
        val colCandleHits = IntArray(width)
        val plotRowStep = max(1, (bottomY - topY) / 60)
        val sampledRows = (((bottomY - topY) + plotRowStep - 1) / plotRowStep).coerceAtLeast(1)
        for (x in 0 until width) {
            var bgHits = 0
            var cHits = 0
            for (y in topY until bottomY step plotRowStep) {
                val p = pixels[y * width + x]
                if (isBackgroundLike(p, bg)) bgHits++
                if (classifyCandlePixel(p, bg) != 0) cHits++
            }
            colBgFrac[x] = bgHits.toFloat() / sampledRows.toFloat()
            colCandleHits[x] = cHits
        }

        var leftX = (width * 0.015f).toInt()
        for (x in (width * 0.015f).toInt() until (width * 0.22f).toInt()) {
            if (colBgFrac[x] >= 0.52f || colCandleHits[x] >= 2) {
                leftX = x
                break
            }
        }

        // Right edge: stop before right-hand price scale / vertical trade panel (typically at 80%-96% of width)
        var rightX = (width * 0.91f).toInt()
        val rightScanStart = (width * 0.78f).toInt()
        var solidRightStreak = 0
        for (x in rightScanStart until (width * 0.98f).toInt()) {
            if (colBgFrac[x] < 0.42f && colCandleHits[x] <= 1) {
                solidRightStreak++
                if (solidRightStreak >= 12) {
                    rightX = (x - solidRightStreak).coerceAtLeast(rightScanStart)
                    break
                }
            } else {
                solidRightStreak = 0
            }
        }

        if ((rightX - leftX) < width * 0.45f) {
            leftX = (width * 0.015f).toInt()
            rightX = (width * 0.89f).toInt()
        }

        return PlotBoundsResult(
            plotRect = Rect(leftX, topY, rightX, bottomY),
            hasIndicatorPane = hasIndicatorPane
        )
    }

    private data class SegmentationResult(
        val candles: List<DetectedCandle>,
        val rawDetectedCount: Int,
        val avgWidthPx: Double,
        val avgSpacingPx: Double
    )

    private fun extractCandlesFromPlot(
        pixels: IntArray,
        imgWidth: Int,
        plotRect: Rect,
        bg: BgColor,
        priceMinHint: Double?,
        priceMaxHint: Double?
    ): SegmentationResult {
        val safeTop = (plotRect.top + (plotRect.height() * 0.03f).toInt()).coerceIn(plotRect.top, plotRect.bottom - 12)
        val safeBottom = (plotRect.bottom - (plotRect.height() * 0.03f).toInt()).coerceAtLeast(safeTop + 12)
        val left = plotRect.left
        val right = plotRect.right

        // Step A: Scan each column for contiguous vertical body runs (isolating primary candle body from disconnected 1-2px horizontal MA/price lines)
        val colList = ArrayList<ColAnalysis>((right - left).coerceAtLeast(1))
        for (x in left until right) {
            var bullSpan = 0
            var bearSpan = 0
            var bullHits = 0
            var bearHits = 0
            var bullMinY = Int.MAX_VALUE
            var bullMaxY = Int.MIN_VALUE
            var bearMinY = Int.MAX_VALUE
            var bearMaxY = Int.MIN_VALUE

            var curPolarity = 0
            var curRun = 0
            var curStartY = 0
            var curEndY = 0
            var gapTolerance = 0

            fun commitRun() {
                if (curPolarity == 1 && curRun > bullSpan) {
                    bullSpan = curRun
                    bullMinY = curStartY
                    bullMaxY = curEndY
                } else if (curPolarity == -1 && curRun > bearSpan) {
                    bearSpan = curRun
                    bearMinY = curStartY
                    bearMaxY = curEndY
                }
            }

            for (y in safeTop until safeBottom) {
                val c = pixels[y * imgWidth + x]
                val pol = classifyCandlePixel(c, bg)
                if (pol == 1) bullHits++ else if (pol == -1) bearHits++

                when {
                    pol != 0 && pol == curPolarity -> {
                        curRun += 1 + gapTolerance
                        curEndY = y
                        gapTolerance = 0
                    }
                    pol != 0 -> {
                        commitRun()
                        curPolarity = pol
                        curRun = 1
                        curStartY = y
                        curEndY = y
                        gapTolerance = 0
                    }
                    curPolarity != 0 && gapTolerance == 0 -> {
                        // Allow 1px gap inside a candle body (grid line or hollow outline artifact)
                        gapTolerance = 1
                    }
                    else -> {
                        commitRun()
                        curPolarity = 0
                        curRun = 0
                        gapTolerance = 0
                    }
                }
            }
            commitRun()

            colList.add(
                ColAnalysis(
                    x = x,
                    bullBodySpan = bullSpan,
                    bearBodySpan = bearSpan,
                    bullTotalHits = bullHits,
                    bearTotalHits = bearHits,
                    bullMinY = bullMinY,
                    bullMaxY = bullMaxY,
                    bearMinY = bearMinY,
                    bearMaxY = bearMaxY
                )
            )
        }

        // Step B: Segment columns into individual candle candidates; ALWAYS break on color flip or background gap
        val initialSegments = mutableListOf<RawSegment>()
        var segStartIdx = -1
        var segPol = 0
        var lastActiveIdx = -1

        for (i in colList.indices) {
            val col = colList[i]
            val bodySpan = col.activeBodySpan
            val pol = col.dominantPolarity
            val isActive = bodySpan >= 3 || (col.bullTotalHits + col.bearTotalHits >= 4)

            if (isActive && pol != 0) {
                if (segStartIdx == -1) {
                    segStartIdx = i
                    segPol = pol
                    lastActiveIdx = i
                } else if (pol != segPol) {
                    initialSegments.add(RawSegment(segStartIdx, lastActiveIdx, segPol))
                    segStartIdx = i
                    segPol = pol
                    lastActiveIdx = i
                } else {
                    lastActiveIdx = i
                }
            } else if (segStartIdx != -1) {
                val nextCol = colList.getOrNull(i + 1)
                val sameHollowContinuation = nextCol != null &&
                    nextCol.dominantPolarity == segPol &&
                    nextCol.activeBodySpan >= 3 &&
                    (col.bullTotalHits + col.bearTotalHits >= 2)
                if (!sameHollowContinuation) {
                    initialSegments.add(RawSegment(segStartIdx, lastActiveIdx, segPol))
                    segStartIdx = -1
                    segPol = 0
                }
            }
        }
        if (segStartIdx != -1) {
            initialSegments.add(RawSegment(segStartIdx, lastActiveIdx, segPol))
        }

        // Step C: Reject huge uniform UI button blobs & horizontal flat MA lines; estimate median candle width
        val plotWidth = (right - left).coerceAtLeast(1)
        val bodyRepresentativeWidths = initialSegments
            .filter { seg ->
                val maxBodyInSeg = (seg.startX..seg.endX).maxOfOrNull { colList[it].activeBodySpan } ?: 0
                seg.width in 2..42 && maxBodyInSeg >= 3
            }
            .map { it.width }
            .sorted()
        val compactWidths = if (bodyRepresentativeWidths.isNotEmpty()) {
            bodyRepresentativeWidths
        } else {
            initialSegments.map { it.width }.filter { it in 2..42 }.sorted()
        }
        val medianCandleWidth = if (compactWidths.isNotEmpty()) {
            compactWidths[compactWidths.size / 2].coerceAtLeast(3)
        } else {
            6
        }

        val maxSingleBlobWidth = max(44, (plotWidth * 0.11f).toInt())
        val filteredSegments = initialSegments.filter { seg ->
            if (seg.width < 2) return@filter false
            val maxBody = (seg.startX..seg.endX).maxOfOrNull { colList[it].activeBodySpan } ?: 0
            val totalHits = (seg.startX..seg.endX).sumOf { colList[it].bullTotalHits + colList[it].bearTotalHits }
            if (maxBody < 2 && totalHits < 5) return@filter false

            val tops = (seg.startX..seg.endX).map { idx ->
                val c = colList[idx]
                if (seg.polarity == 1) c.bullMinY else c.bearMinY
            }.filter { it != Int.MAX_VALUE }
            val bots = (seg.startX..seg.endX).map { idx ->
                val c = colList[idx]
                if (seg.polarity == 1) c.bullMaxY else c.bearMaxY
            }.filter { it != Int.MIN_VALUE }
            if (tops.isEmpty() || bots.isEmpty()) return@filter false
            val topVariance = tops.max() - tops.min()
            val botVariance = bots.max() - bots.min()

            // Exclude thin 1-2px horizontal MA/entry line fragments spanning wider than a real candle
            if (maxBody <= 2 && seg.width >= max(10, medianCandleWidth * 2) && topVariance <= 2 && botVariance <= 2) {
                return@filter false
            }

            if (seg.width > maxSingleBlobWidth) {
                // Solid flat rectangle spanning >11% of plot width is a UI button, not candlesticks
                if (topVariance <= 3 && botVariance <= 3) return@filter false
            }
            true
        }

        // Step D: Estimate inter-candle pitch from isolated single candles, then split only true merged multi-candle clusters
        val isolatedCenters = filteredSegments
            .filter { it.width <= (medianCandleWidth * 1.50f).roundToInt().coerceAtLeast(5) }
            .map { it.centerX }
        val maxReasonablePitch = max(24, (medianCandleWidth * 2.5f).roundToInt())
        val diffs = isolatedCenters.zipWithNext()
            .map { it.second - it.first }
            .filter { it in (medianCandleWidth + 1)..maxReasonablePitch }
            .sorted()
        val estimatedPitch = if (diffs.isNotEmpty()) {
            diffs[diffs.size / 2]
        } else {
            (medianCandleWidth + max(2, medianCandleWidth / 2)).coerceAtLeast(5)
        }

        val boundedPitch = min(estimatedPitch, max(16, (medianCandleWidth * 2.2f).roundToInt()))
        val splitThreshold = max(max(11, (medianCandleWidth * 1.75f).roundToInt()), (boundedPitch * 1.30f).roundToInt())
        val splitSegments = mutableListOf<RawSegment>()
        for (seg in filteredSegments) {
            if (seg.width <= splitThreshold) {
                splitSegments.add(seg)
            } else {
                splitSegments.addAll(splitMergedCluster(seg, colList, estimatedPitch, medianCandleWidth))
            }
        }

        // Step E: Sort strictly left-to-right and deduplicate ONLY contiguous touching slivers belonging to the same candle
        val sortedSegments = splitSegments.sortedBy { it.centerX }
        val minFragCenterSpacing = max(2, (medianCandleWidth * 0.55f).roundToInt())
        val dedupedSegments = mutableListOf<RawSegment>()
        for (seg in sortedSegments) {
            val prev = dedupedSegments.lastOrNull()
            val noRealBgGap = prev != null && (seg.startX - prev.endX) <= 1
            if (prev != null && noRealBgGap && prev.polarity == seg.polarity && (seg.centerX - prev.centerX) < minFragCenterSpacing) {
                dedupedSegments[dedupedSegments.lastIndex] = RawSegment(
                    startX = min(prev.startX, seg.startX),
                    endX = max(prev.endX, seg.endX),
                    polarity = prev.polarity
                )
            } else {
                dedupedSegments.add(seg)
            }
        }

        // Step F: Reconstruct OHLC, body, and upper/lower wicks for every unique recognized candle
        val minPrice = priceMinHint ?: 100.0
        val maxPrice = if (priceMaxHint != null && priceMaxHint > minPrice) priceMaxHint else (minPrice + 10.0)
        val spanY = (safeBottom - safeTop).toDouble().coerceAtLeast(1.0)

        fun yToPrice(y: Int): Double {
            val normalized = 1.0 - ((y - safeTop).toDouble() / spanY).coerceIn(0.0, 1.0)
            return minPrice + normalized * (maxPrice - minPrice)
        }

        val recognized = mutableListOf<DetectedCandle>()
        val validWidths = mutableListOf<Int>()
        val validCenters = mutableListOf<Int>()

        for (seg in dedupedSegments) {
            val segCols = (seg.startX..seg.endX).map { colList[it] }
            val isBullish = seg.polarity == 1

            val rawTopY = segCols.minOf { if (isBullish) it.bullMinY else it.bearMinY }
            val rawBotY = segCols.maxOf { if (isBullish) it.bullMaxY else it.bearMaxY }
            if (rawTopY == Int.MAX_VALUE || rawBotY == Int.MIN_VALUE || rawTopY > rawBotY) continue

            // Find dense body rows (>= 45% of segment width)
            val bodyThreshold = max(1, (segCols.size * 0.45f).toInt())
            var bodyTopY = rawTopY
            var bodyBotY = rawBotY
            var foundBodyTop = false

            for (y in rawTopY..rawBotY) {
                var hits = 0
                for (c in segCols) {
                    val p = pixels[y * imgWidth + c.x]
                    if (classifyCandlePixel(p, bg) == seg.polarity) hits++
                }
                if (hits >= bodyThreshold) {
                    if (!foundBodyTop) {
                        bodyTopY = y
                        foundBodyTop = true
                    }
                    bodyBotY = y
                }
            }
            if (!foundBodyTop) {
                val mid = (rawTopY + rawBotY) / 2
                bodyTopY = mid
                bodyBotY = mid
            }

            // Trace upper & lower wicks vertically around segment center (detects thin 1px wicks even in neutral/white!)
            val centerImgX = colList[seg.centerX].x
            val upperWickTop = traceWickExtent(
                pixels = pixels,
                imgWidth = imgWidth,
                centerX = centerImgX,
                startY = bodyTopY,
                step = -1,
                limitY = safeTop,
                initialY = rawTopY,
                polarity = seg.polarity,
                bg = bg
            )
            val lowerWickBot = traceWickExtent(
                pixels = pixels,
                imgWidth = imgWidth,
                centerX = centerImgX,
                startY = bodyBotY,
                step = 1,
                limitY = safeBottom - 1,
                initialY = rawBotY,
                polarity = seg.polarity,
                bg = bg
            )

            val highY = min(upperWickTop, rawTopY).coerceAtLeast(safeTop)
            val lowY = max(lowerWickBot, rawBotY).coerceAtMost(safeBottom - 1)
            if (highY >= lowY) continue

            val high = yToPrice(highY)
            val low = yToPrice(lowY)
            val bodyHigh = yToPrice(bodyTopY.coerceIn(highY, lowY))
            val bodyLow = yToPrice(bodyBotY.coerceIn(highY, lowY))
            val open = if (isBullish) bodyLow else bodyHigh
            val close = if (isBullish) bodyHigh else bodyLow
            val range = (high - low).coerceAtLeast(1e-6)

            validWidths.add(seg.width)
            validCenters.add(seg.centerX)

            recognized.add(
                DetectedCandle(
                    index = recognized.size,
                    open = open,
                    high = high,
                    low = low,
                    close = close,
                    isBullish = isBullish,
                    bodyRatio = ((bodyHigh - bodyLow) / range).coerceIn(0.0, 1.0),
                    upperWickRatio = ((high - bodyHigh) / range).coerceIn(0.0, 1.0),
                    lowerWickRatio = ((bodyLow - low) / range).coerceIn(0.0, 1.0),
                    closePositionRatio = ((close - low) / range).coerceIn(0.0, 1.0)
                )
            )
        }

        val avgW = if (validWidths.isNotEmpty()) validWidths.average() else 0.0
        val spacings = validCenters.zipWithNext().map { it.second - it.first }
        val avgS = if (spacings.isNotEmpty()) spacings.average() else 0.0

        return SegmentationResult(
            candles = recognized,
            // Always report post-deduplication unique candle candidates so detectedCount is consistent and >= recognizedCount
            rawDetectedCount = dedupedSegments.size,
            avgWidthPx = avgW,
            avgSpacingPx = avgS
        )
    }

    private fun splitMergedCluster(
        seg: RawSegment,
        colList: List<ColAnalysis>,
        estimatedPitch: Int,
        medianWidth: Int
    ): List<RawSegment> {
        val result = mutableListOf<RawSegment>()
        val stepHint = estimatedPitch.coerceAtLeast(max(4, medianWidth + 1))
        val spans = (seg.startX..seg.endX).map { colList[it].activeBodySpan }
        val maxSpan = spans.maxOrNull() ?: 1

        var curStart = seg.startX
        var x = seg.startX + max(2, (medianWidth * 0.65f).roundToInt())
        while (x <= seg.endX - 2) {
            val curSpan = colList[x].activeBodySpan
            val prevSpan = colList[x - 1].activeBodySpan
            val nextSpan = colList[x + 1].activeBodySpan
            val curMid = colList[x].bodyCenterY(seg.polarity)
            val prevMid = colList[x - 1].bodyCenterY(seg.polarity)
            val diagonalStepSplit = curMid != Int.MIN_VALUE && prevMid != Int.MIN_VALUE &&
                abs(curMid - prevMid) >= 4 && curSpan <= max(3, (maxSpan * 0.65f).roundToInt())
            val isTrueNeck = curSpan <= prevSpan && curSpan <= nextSpan && curSpan <= max(2, (maxSpan * 0.50f).roundToInt())
            val reachedMultiPitch = (x - curStart + 1) >= (stepHint + max(2, medianWidth / 3))

            if (isTrueNeck || diagonalStepSplit || reachedMultiPitch) {
                val searchL = max(curStart + max(2, medianWidth / 2), x - 2)
                val searchR = min(seg.endX - 2, x + 2)
                if (searchL <= searchR) {
                    var bestSplit = x
                    var minS = Int.MAX_VALUE
                    for (sx in searchL..searchR) {
                        val s = colList[sx].activeBodySpan
                        if (s < minS) {
                            minS = s
                            bestSplit = sx
                        }
                    }
                    if (bestSplit - curStart >= max(2, medianWidth / 2)) {
                        result.add(RawSegment(curStart, bestSplit - 1, seg.polarity))
                        curStart = bestSplit + 1
                        x = curStart + max(2, (medianWidth * 0.65f).roundToInt())
                        continue
                    }
                }
            }
            x++
        }
        if (seg.endX - curStart >= 1) {
            result.add(RawSegment(curStart, seg.endX, seg.polarity))
        }
        return if (result.isEmpty()) listOf(seg) else result
    }

    private fun traceWickExtent(
        pixels: IntArray,
        imgWidth: Int,
        centerX: Int,
        startY: Int,
        step: Int,
        limitY: Int,
        initialY: Int,
        polarity: Int,
        bg: BgColor
    ): Int {
        var bestY = initialY
        var y = startY + step
        var bgGap = 0
        val xMin = max(0, centerX - 1)
        val xMax = min(imgWidth - 1, centerX + 1)

        while ((step < 0 && y >= limitY) || (step > 0 && y <= limitY)) {
            var hit = false
            for (x in xMin..xMax) {
                val p = pixels[y * imgWidth + x]
                val cls = classifyCandlePixel(p, bg)
                if (cls == polarity) {
                    hit = true
                    break
                }
                // Neutral/bright thin wick line contrasting sharply with chart background
                if (cls == 0 && !isBackgroundLike(p, bg)) {
                    val r = Color.red(p)
                    val g = Color.green(p)
                    val b = Color.blue(p)
                    val maxCh = max(r, max(g, b))
                    val minCh = min(r, min(g, b))
                    if (maxCh - minCh < 35 && abs(((r + g + b) / 3) - ((bg.r + bg.g + bg.b) / 3)) > 45) {
                        hit = true
                        break
                    }
                }
            }
            if (hit) {
                bestY = if (step < 0) min(bestY, y) else max(bestY, y)
                bgGap = 0
            } else {
                bgGap++
                if (bgGap > 2) break
            }
            y += step
        }
        return bestY
    }

    /** Returns +1 for bullish green/teal, -1 for bearish red/coral, 0 for background/grid/cyan text */
    private fun classifyCandlePixel(color: Int, bg: BgColor): Int {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        if (abs(r - bg.r) <= 18 && abs(g - bg.g) <= 18 && abs(b - bg.b) <= 18) return 0
        return when {
            // Standard green or TradingView/PocketOption teal-green (#26A69A / #089981 / #00E676 / #19B562) while excluding cyan text (b > g)
            g > r + 16 && g >= b - 6 && g > 54 -> 1
            // Standard red or coral-red (#EF5350 / #F23645 / #FF3D71)
            r > g + 16 && r > b + 6 && r > 58 -> -1
            else -> 0
        }
    }
}
