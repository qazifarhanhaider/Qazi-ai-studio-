package com.example.domain.analysis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.CountdownInfo
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min

data class OcrChartExtraction(
    val detectedAsset: String? = null,
    val headerAssetCandidate: String? = null,
    val detectedTimeframe: ChartTimeframe? = null,
    val detectedTimeframeLabel: String? = null,
    val detectedExpiryLabel: String? = null,
    val visiblePrices: List<Double> = emptyList(),
    val latestPriceLabel: String? = null,
    val indicatorMentions: List<String> = emptyList(),
    val countdown: CountdownInfo = CountdownInfo(),
    val rawLinesCount: Int = 0,
    val ocrError: String? = null
)

open class ChartOcrAnalyzer {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val knownCodes = setOf(
        "USD", "EUR", "GBP", "JPY", "INR", "AUD", "CAD", "CHF", "NZD",
        "PKR", "BDT", "IDR", "PHP", "NGN", "EGP", "ARS", "DZD", "COP", "CLP",
        "BTC", "ETH", "SOL", "XRP", "BNB", "LTC", "ADA", "DOGE", "TON", "AVAX", "DOT",
        "XAU", "XAG", "WTI", "OIL",
        "SGD", "HKD", "TRY", "MXN", "ZAR", "CNY", "BRL"
    )

    open suspend fun extractLabels(bitmap: Bitmap): OcrChartExtraction {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        var capturedError: String? = null

        // Region 1: Top header strip (Asset selector, broker top bar, timeframe chip)
        val headerHeight = (h * 0.28f).toInt().coerceIn(min(32, h), h)
        val headerLines = runOcrOnCrop(
            source = bitmap,
            left = 0,
            top = 0,
            cropW = w,
            cropH = headerHeight,
            upscaleAndContrast = true
        ) { err -> if (capturedError == null) capturedError = err }

        // Region 2: Bottom chart/trade strip (Timeframe switcher + Trade Expiry / Buy-Sell panel)
        val bottomTop = (h * 0.64f).toInt().coerceIn(0, h - 1)
        val bottomLines = runOcrOnCrop(
            source = bitmap,
            left = 0,
            top = bottomTop,
            cropW = w,
            cropH = (h - bottomTop).coerceAtLeast(1),
            upscaleAndContrast = true
        ) { err -> if (capturedError == null) capturedError = err }

        // Region 2b: Mid-to-bottom left toolbar strip (catches portrait M1/1m/5m selector chips below chart)
        val bottomLeftTop = (h * 0.46f).toInt().coerceIn(0, h - 1)
        val bottomLeftLines = runOcrOnCrop(
            source = bitmap,
            left = 0,
            top = bottomLeftTop,
            cropW = (w * 0.52f).toInt().coerceIn(16, w),
            cropH = (h * 0.48f).toInt().coerceIn(16, h - bottomLeftTop),
            upscaleAndContrast = true
        ) { err -> if (capturedError == null) capturedError = err }

        // Region 3: Right price-axis & order panel strip (Price scale ticks, current price, landscape expiry)
        val rightLeft = (w * 0.72f).toInt().coerceIn(0, w - 1)
        val rightTop = (h * 0.10f).toInt().coerceIn(0, h - 1)
        val rightH = (h * 0.80f).toInt().coerceIn(1, h - rightTop)
        val rightLines = runOcrOnCrop(
            source = bitmap,
            left = rightLeft,
            top = rightTop,
            cropW = (w - rightLeft).coerceAtLeast(1),
            cropH = rightH,
            upscaleAndContrast = true
        ) { err -> if (capturedError == null) capturedError = err }

        // Region 4: Full frame OCR (catches center overlays, indicator titles, countdown)
        var fullText = recognizeText(bitmap) { err -> if (capturedError == null) capturedError = err }
        if (fullText.isBlank() && headerLines.isEmpty() && bottomLines.isEmpty()) {
            // Retry full frame upscaled + contrast boosted if initial OCR returned nothing
            val boosted = enhanceForOcr(bitmap)
            try {
                fullText = recognizeText(boosted) { err -> if (capturedError == null) capturedError = err }
            } finally {
                if (boosted !== bitmap && !boosted.isRecycled) boosted.recycle()
            }
        }

        val fullLines = fullText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val allLines = (headerLines + bottomLeftLines + bottomLines + rightLines + fullLines).distinct()

        if (allLines.isEmpty()) {
            return OcrChartExtraction(ocrError = capturedError)
        }

        // 1. Asset detection (prefer top header, then bottom/full)
        val headerAsset = headerLines.firstNotNullOfOrNull { parseAssetPair(it) }
        val anyAsset = headerAsset ?: allLines.firstNotNullOfOrNull { parseAssetPair(it) }

        // 2. Separate Chart Timeframe vs Trade Expiry cleanly
        val (detectedTimeframe, detectedTimeframeLabel) = extractTimeframeFromLines(
            headerLines = headerLines,
            bottomLines = bottomLeftLines + bottomLines,
            otherLines = fullLines + rightLines
        )

        val detectedExpiryLabel = extractExpiryFromLines(
            orderPanelLines = bottomLines + rightLines,
            fallbackLines = headerLines + fullLines
        )

        // 3. Countdown timer detection (excluding trade expiry panel strings)
        val countdownRegex = Regex("""\b(\d{1,2}):(\d{2})\b""")
        var countdown = CountdownInfo()
        for (line in headerLines + fullLines) {
            val upper = line.uppercase()
            if (isExpiryKeywordLine(upper)) continue
            countdownRegex.find(line)?.let { match ->
                val mins = match.groupValues[1].toIntOrNull() ?: 0
                val secs = match.groupValues[2].toIntOrNull() ?: 0
                if (mins <= 59 && secs <= 59) {
                    val total = mins * 60 + secs
                    countdown = CountdownInfo(
                        rawLabel = match.value,
                        secondsRemaining = total,
                        isFinalTwoSecondsWindow = total in 1..2
                    )
                }
            }
            if (countdown.secondsRemaining != null) break
        }

        // 4. Right price-axis scale extraction (strictly rejecting $, %, and outlier numbers)
        val axisPrices = extractPriceScaleTicks(rightLines)
        val cleanPrices = if (axisPrices.size >= 2) {
            axisPrices
        } else {
            extractPriceScaleTicks(fullLines)
        }

        // 5. Indicator label extraction
        val indicatorMentions = allLines.filter { line ->
            val u = line.uppercase()
            "RSI" in u || "MACD" in u || "EMA" in u || "SMA" in u || "BOLL" in u || "ATR" in u || "STOCH" in u
        }.map { it.take(40) }.distinct()

        return OcrChartExtraction(
            detectedAsset = anyAsset,
            headerAssetCandidate = headerAsset,
            detectedTimeframe = detectedTimeframe,
            detectedTimeframeLabel = detectedTimeframeLabel,
            detectedExpiryLabel = detectedExpiryLabel,
            visiblePrices = cleanPrices,
            latestPriceLabel = cleanPrices.lastOrNull()?.toString(),
            indicatorMentions = indicatorMentions,
            countdown = countdown,
            rawLinesCount = allLines.size,
            ocrError = capturedError
        )
    }

    private suspend fun runOcrOnCrop(
        source: Bitmap,
        left: Int,
        top: Int,
        cropW: Int,
        cropH: Int,
        upscaleAndContrast: Boolean,
        onError: (String) -> Unit
    ): List<String> {
        if (cropW < 16 || cropH < 16) return emptyList()
        val crop = Bitmap.createBitmap(source, left, top, cropW, cropH)
        val target = if (upscaleAndContrast) enhanceForOcr(crop) else crop
        return try {
            val text = recognizeText(target, onError)
            text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        } finally {
            if (target !== crop && !target.isRecycled) target.recycle()
            if (crop !== source && !crop.isRecycled) crop.recycle()
        }
    }

    private fun enhanceForOcr(src: Bitmap): Bitmap {
        val scale = if (src.width < 950) 2f else 1.5f
        val outW = min(2200, (src.width * scale).toInt().coerceAtLeast(src.width))
        val outH = min(2200, (src.height * scale).toInt().coerceAtLeast(src.height))
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        // Mild contrast boost helps ML Kit read gray/cyan UI badges on pure black/slate chart themes
        val contrast = 1.32f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val cm = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        paint.colorFilter = ColorMatrixColorFilter(cm)
        val matrix = android.graphics.Matrix().apply {
            setScale(outW.toFloat() / src.width.toFloat(), outH.toFloat() / src.height.toFloat())
        }
        canvas.drawBitmap(src, matrix, paint)
        return out
    }

    internal fun extractTimeframeFromLines(
        headerLines: List<String>,
        bottomLines: List<String>,
        otherLines: List<String>
    ): Pair<ChartTimeframe?, String?> {
        // Priority: chart header / bottom timeframe toolbar, checking single lines then adjacent label+value pairs
        val candidates = listOf(headerLines, bottomLines, otherLines)
        for (group in candidates) {
            for (i in group.indices) {
                val line = group[i]
                val upper = line.uppercase()
                if (isExpiryKeywordLine(upper)) continue

                parseTimeframe(line)?.let { (tf, label) ->
                    return tf to label
                }

                // Multi-line label + value, e.g. "Timeframe" followed by "1m"
                if ("TIMEFRAME" in upper || "CHART" in upper || "CANDLE" in upper || "PERIOD" in upper || "INTERVAL" in upper) {
                    val nextLine = group.getOrNull(i + 1)
                    if (nextLine != null && !isExpiryKeywordLine(nextLine.uppercase())) {
                        parseTimeframe(nextLine)?.let { (tf, label) ->
                            return tf to label
                        }
                    }
                }
            }
        }
        return null to null
    }

    internal fun extractExpiryFromLines(
        orderPanelLines: List<String>,
        fallbackLines: List<String>
    ): String? {
        val groups = listOf(orderPanelLines, fallbackLines)
        for (group in groups) {
            for (i in group.indices) {
                val line = group[i]
                val upper = line.uppercase()
                if (isExpiryKeywordLine(upper)) {
                    parseExpiryFromLine(line)?.let { return it }
                    val next = group.getOrNull(i + 1)
                    if (next != null) {
                        parseExpiryFromLine(next)?.let { return it }
                    }
                }
            }
        }
        // Fallback specifically within order-panel lines: broker expiry pickers (e.g. 00:01:00, 00:05:00, 00:00:30) beside a clock icon
        val durationRegex = Regex("""\b0[01]:(?:00|01|02|03|05|10|15|30):(?:00|15|30|45)\b""")
        for (line in orderPanelLines) {
            durationRegex.find(line)?.let { return it.value }
        }
        return null
    }

    private fun isExpiryKeywordLine(upper: String): Boolean =
        "EXP" in upper ||
            "DURATION" in upper ||
            "CLOSING" in upper ||
            "TRADE TIME" in upper ||
            Regex("""\bTIME\b""").containsMatchIn(upper) && "TIMEFRAME" !in upper

    private fun extractPriceScaleTicks(lines: List<String>): List<Double> {
        val priceRegex = Regex("""\b\d{1,6}(?:,\d{3})*\.\d{1,6}\b""")
        val rawNumbers = mutableListOf<Double>()
        for (line in lines) {
            val trimmed = line.trim()
            // Reject account balances ($1,000.00), payouts (88%), and percentages
            if ('$' in trimmed || '%' in trimmed || "USD" in trimmed.uppercase() && trimmed.startsWith("$")) {
                continue
            }
            priceRegex.findAll(trimmed).forEach { match ->
                match.value.replace(",", "").toDoubleOrNull()?.let { v ->
                    if (v > 0.0) rawNumbers.add(v)
                }
            }
        }
        if (rawNumbers.isEmpty()) return emptyList()
        val sorted = rawNumbers.distinct().sorted()
        if (sorted.size <= 2) return sorted
        val median = sorted[sorted.size / 2].coerceAtLeast(1e-6)
        // Keep numbers belonging to the same price scale magnitude (0.35x .. 2.8x of median)
        return sorted.filter { it in (median * 0.35)..(median * 2.8) }
    }

    internal fun parseAssetPair(line: String): String? {
        val upper = line.uppercase()
            .replace("|", "/")

        // 1. Standard BASE/QUOTE or BASE / QUOTE (including OTC variants like USD/INR (OTC), USD/INR OTC, USD/INR-OTC)
        val slashRegex = Regex("""\b([A-Z]{3})\s*/\s*([A-Z]{3})(?:[\s\-_]*\(*OTC\)*)?""")
        slashRegex.find(upper)?.let { match ->
            val base = match.groupValues[1]
            val quote = match.groupValues[2]
            if (base in knownCodes || quote in knownCodes) {
                val otc = if ("OTC" in match.value) " (OTC)" else ""
                return "$base/$quote$otc"
            }
        }

        // 2. Space-separated known currency codes (e.g., "EUR USD OTC" when OCR drops the slash)
        val spaceRegex = Regex("""\b([A-Z]{3})\s+([A-Z]{3})(?:[\s\-_]*\(*OTC\)*)?\b""")
        spaceRegex.find(upper)?.let { match ->
            val base = match.groupValues[1]
            val quote = match.groupValues[2]
            if (base in knownCodes && quote in knownCodes && base != quote) {
                val otc = if ("OTC" in match.value) " (OTC)" else ""
                return "$base/$quote$otc"
            }
        }

        // 3. Compact pair (e.g., EURUSD, USDJPY_otc)
        val compactRegex = Regex("""\b([A-Z]{3})([A-Z]{3})(?:[\s\-_]*\(*OTC\)*)?\b""")
        compactRegex.find(upper)?.let { match ->
            val base = match.groupValues[1]
            val quote = match.groupValues[2]
            if (base in knownCodes && quote in knownCodes && base != quote) {
                val otc = if ("OTC" in match.value) " (OTC)" else ""
                return "$base/$quote$otc"
            }
        }

        // 4. Explicit commodity/index symbols when shown cleanly
        return when {
            Regex("""\bXAU\s*/?\s*USD\b|\bGOLD(?:\s*\(?OTC\)?)?\b""").containsMatchIn(upper) ->
                if ("OTC" in upper) "XAU/USD (OTC)" else "XAU/USD"
            Regex("""\b(US30|NAS100|SPX500|UK100)\b""").containsMatchIn(upper) ->
                Regex("""\b(US30|NAS100|SPX500|UK100)\b""").find(upper)?.value
            else -> null
        }
    }

    internal fun parseTimeframe(line: String): Pair<ChartTimeframe, String>? {
        val cleaned = line.lowercase()
            .replace("▾", "")
            .replace("▼", "")
            .replace("•", " ")
            .replace("|", " ")
            .trim()

        // Match exact UI timeframe tokens (including dropdown suffixes like "1mv", "m1>", "01m", spaced "1 m")
        return when {
            Regex("""(?:^|[\s:/\[|(])(15\s*s|s\s*15|15\s*sec(?:s|onds?)?)(?:$|[\s\]|)>v.,])""").containsMatchIn(cleaned) ->
                ChartTimeframe.S15 to "15s"
            Regex("""(?:^|[\s:/\[|(])(30\s*s|s\s*30|30\s*sec(?:s|onds?)?)(?:$|[\s\]|)>v.,])""").containsMatchIn(cleaned) ->
                ChartTimeframe.S30 to "30s"
            Regex("""(?:^|[\s:/\[|(])(0?1\s*m|m\s*0?1|1\s*min(?:ute|s)?)(?:$|[\s\]|)>v.,])""").containsMatchIn(cleaned) ->
                ChartTimeframe.M1 to "1m"
            Regex("""(?:^|[\s:/\[|(])(0?5\s*m|m\s*0?5|5\s*min(?:ute|s)?)(?:$|[\s\]|)>v.,])""").containsMatchIn(cleaned) ->
                ChartTimeframe.M5 to "5m"
            Regex("""(?:^|[\s:/\[|(])(15\s*m|m\s*15|15\s*min(?:ute|s)?)(?:$|[\s\]|)>v.,])""").containsMatchIn(cleaned) ->
                ChartTimeframe.M15 to "15m"
            Regex("""(?:^|[\s:/\[|(])(0?1\s*h|h\s*0?1|1\s*(?:hr|hour)s?)(?:$|[\s\]|)>v.,])""").containsMatchIn(cleaned) ->
                ChartTimeframe.H1 to "1h"
            else -> null
        }
    }

    internal fun parseExpiryFromLine(line: String): String? {
        val tokenRegex = Regex(
            """(\d{1,2}:\d{2}:\d{2}|\d{1,2}:\d{2}|\d{1,3}\s*(?:s|sec|secs|m|min|mins|h|hr))\b""",
            RegexOption.IGNORE_CASE
        )
        return tokenRegex.find(line)?.value?.trim()
    }

    private suspend fun recognizeText(
        bitmap: Bitmap,
        onError: (String) -> Unit = {}
    ): String =
        suspendCancellableCoroutine { cont ->
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    if (cont.isActive) cont.resume(visionText.text)
                }
                .addOnFailureListener { e ->
                    onError(e.localizedMessage ?: "ML Kit OCR failed")
                    if (cont.isActive) cont.resume("")
                }
        }
}
