package com.example.domain.analysis

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import com.example.domain.model.DetectedCandle
import kotlin.math.max
import kotlin.math.min

data class VisionChartExtraction(
    val croppedChartBitmap: Bitmap,
    val candles: List<DetectedCandle>,
    val hasIndicatorPane: Boolean,
    val greenCandleCount: Int,
    val redCandleCount: Int,
    val chartRegion: Rect
)

object ChartVisionProcessor {

    fun processBitmap(
        source: Bitmap,
        priceMinHint: Double? = null,
        priceMaxHint: Double? = null
    ): VisionChartExtraction {
        // 1. Crop out system status bar, navigation bar, and unrelated edges to protect privacy
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val topMargin = (h * 0.08f).toInt().coerceIn(0, h / 4)
        val bottomMargin = (h * 0.08f).toInt().coerceIn(0, h / 4)
        val leftMargin = (w * 0.02f).toInt()
        val rightMargin = (w * 0.02f).toInt()

        val cropRect = Rect(
            leftMargin,
            topMargin,
            (w - rightMargin).coerceAtLeast(leftMargin + 1),
            (h - bottomMargin).coerceAtLeast(topMargin + 1)
        )
        val croppedRaw = Bitmap.createBitmap(
            source,
            cropRect.left,
            cropRect.top,
            cropRect.width(),
            cropRect.height()
        )

        // Downscale to <= 1024px wide for fast CV + compact Gemini Vision upload
        val targetWidth = min(1024, croppedRaw.width)
        val scale = targetWidth.toFloat() / croppedRaw.width.toFloat()
        val targetHeight = max(64, (croppedRaw.height * scale).toInt())
        val scaled = if (targetWidth != croppedRaw.width) {
            Bitmap.createScaledBitmap(croppedRaw, targetWidth, targetHeight, true)
        } else {
            croppedRaw
        }
        if (scaled !== croppedRaw) {
            croppedRaw.recycle()
        }

        // 2. Detect optional indicator sub-pane separator in bottom 35% of cropped frame
        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)

        val splitRow = detectIndicatorSplitRow(pixels, scaled.width, scaled.height)
        val mainChartHeight = splitRow ?: scaled.height
        val hasIndicatorPane = splitRow != null

        // 3. Segment candlestick columns in the main chart area
        val rawCandles = extractCandlesFromPixels(
            pixels = pixels,
            width = scaled.width,
            chartTop = (mainChartHeight * 0.04f).toInt(),
            chartBottom = (mainChartHeight * 0.94f).toInt(),
            priceMinHint = priceMinHint,
            priceMaxHint = priceMaxHint
        )

        val greenCount = rawCandles.count { it.isBullish }
        val redCount = rawCandles.count { !it.isBullish }

        return VisionChartExtraction(
            croppedChartBitmap = scaled,
            candles = rawCandles,
            hasIndicatorPane = hasIndicatorPane,
            greenCandleCount = greenCount,
            redCandleCount = redCount,
            chartRegion = cropRect
        )
    }

    private fun detectIndicatorSplitRow(pixels: IntArray, width: Int, height: Int): Int? {
        val startY = (height * 0.58f).toInt()
        val endY = (height * 0.88f).toInt()
        for (y in startY until endY) {
            var candleColorHits = 0
            val rowOffset = y * width
            for (x in 0 until width step 2) {
                val c = pixels[rowOffset + x]
                if (classifyCandlePixel(c) != 0) candleColorHits++
            }
            if (candleColorHits == 0) {
                // Check if next few rows are also empty, followed by graphics below
                var belowActivity = 0
                val checkBelowY = min(height - 2, y + 18)
                for (x in 0 until width step 4) {
                    val p = pixels[checkBelowY * width + x]
                    val lum = (Color.red(p) + Color.green(p) + Color.blue(p)) / 3
                    if (lum > 45) belowActivity++
                }
                if (belowActivity > width / 16) {
                    return y
                }
            }
        }
        return null
    }

    private fun extractCandlesFromPixels(
        pixels: IntArray,
        width: Int,
        chartTop: Int,
        chartBottom: Int,
        priceMinHint: Double?,
        priceMaxHint: Double?
    ): List<DetectedCandle> {
        val safeTop = chartTop.coerceIn(0, chartBottom - 10)
        val safeBottom = chartBottom.coerceAtLeast(safeTop + 10)
        val usableWidth = (width * 0.88f).toInt() // exclude right-hand price axis column

        data class ColInfo(
            val x: Int,
            val bullCount: Int,
            val bearCount: Int,
            val minY: Int,
            val maxY: Int
        )

        val colInfos = ArrayList<ColInfo>(usableWidth)
        for (x in 0 until usableWidth) {
            var bull = 0
            var bear = 0
            var minY = Int.MAX_VALUE
            var maxY = Int.MIN_VALUE
            for (y in safeTop until safeBottom) {
                val c = pixels[y * width + x]
                when (classifyCandlePixel(c)) {
                    1 -> {
                        bull++
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                    -1 -> {
                        bear++
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            colInfos.add(ColInfo(x, bull, bear, minY, maxY))
        }

        // Group contiguous columns with candle pixels into discrete candle clusters
        val clusters = mutableListOf<List<ColInfo>>()
        var current = mutableListOf<ColInfo>()
        for (col in colInfos) {
            if (col.bullCount + col.bearCount >= 3) {
                current.add(col)
            } else if (current.isNotEmpty()) {
                if (current.size >= 2) clusters.add(current)
                current = mutableListOf()
            }
        }
        if (current.size >= 2) clusters.add(current)

        val minPrice = priceMinHint ?: 100.0
        val maxPrice = if (priceMaxHint != null && priceMaxHint > minPrice) priceMaxHint else (minPrice + 10.0)
        val spanY = (safeBottom - safeTop).toDouble().coerceAtLeast(1.0)

        fun yToPrice(y: Int): Double {
            val normalized = 1.0 - ((y - safeTop).toDouble() / spanY).coerceIn(0.0, 1.0)
            return minPrice + normalized * (maxPrice - minPrice)
        }

        return clusters.mapIndexedNotNull { idx, group ->
            val totalBull = group.sumOf { it.bullCount }
            val totalBear = group.sumOf { it.bearCount }
            val isBullish = totalBull >= totalBear
            val highY = group.minOf { it.minY }
            val lowY = group.maxOf { it.maxY }
            if (highY >= lowY) return@mapIndexedNotNull null

            // Estimate body bounds from dense pixel density rows (>= 50% of cluster width)
            val bodyThreshold = max(1, (group.size * 0.45f).toInt())
            var bodyTopY = highY
            var bodyBotY = lowY
            var foundBodyTop = false
            for (y in highY..lowY) {
                var hits = 0
                for (c in group) {
                    if (classifyCandlePixel(pixels[y * width + c.x]) != 0) hits++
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
                val mid = (highY + lowY) / 2
                bodyTopY = mid
                bodyBotY = mid
            }

            val high = yToPrice(highY)
            val low = yToPrice(lowY)
            val bodyHigh = yToPrice(bodyTopY)
            val bodyLow = yToPrice(bodyBotY)
            val open = if (isBullish) bodyLow else bodyHigh
            val close = if (isBullish) bodyHigh else bodyLow
            val range = (high - low).coerceAtLeast(1e-6)

            DetectedCandle(
                index = idx,
                open = open,
                high = high,
                low = low,
                close = close,
                isBullish = isBullish,
                bodyRatio = (bodyHigh - bodyLow) / range,
                upperWickRatio = (high - bodyHigh) / range,
                lowerWickRatio = (bodyLow - low) / range,
                closePositionRatio = (close - low) / range
            )
        }
    }

    /** Returns +1 for bullish green/teal, -1 for bearish red/coral, 0 for background/grid/cyan text */
    private fun classifyCandlePixel(color: Int): Int {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        return when {
            // Standard green or TradingView teal-green (#26A69A / #089981) while excluding cyan text (b > g)
            g > r + 22 && g >= b && g > 72 -> 1
            // Standard red or coral-red (#EF5350 / #F23645)
            r > g + 22 && r > b + 10 && r > 75 -> -1
            else -> 0
        }
    }
}
