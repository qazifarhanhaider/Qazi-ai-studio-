package com.example.domain.analysis

import android.graphics.Bitmap
import com.example.domain.model.ChartTimeframe
import com.example.domain.model.CountdownInfo
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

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
        "BTC", "ETH", "SOL", "XRP", "BNB", "LTC", "ADA", "DOGE",
        "XAU", "XAG", "SGD", "HKD", "TRY", "MXN", "ZAR", "CNY", "BRL"
    )

    open suspend fun extractLabels(bitmap: Bitmap): OcrChartExtraction {
        // 1. Scan top header bar region first for higher-confidence asset & timeframe selector reading
        val headerHeight = (bitmap.height * 0.24f).toInt().coerceIn(32, bitmap.height)
        val headerBitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, headerHeight)
        var capturedError: String? = null
        val headerText = try {
            recognizeText(headerBitmap) { err -> capturedError = err }
        } finally {
            if (headerBitmap !== bitmap && !headerBitmap.isRecycled) headerBitmap.recycle()
        }

        val fullText = recognizeText(bitmap) { err -> if (capturedError == null) capturedError = err }
        if (fullText.isBlank() && headerText.isBlank()) return OcrChartExtraction(ocrError = capturedError)

        val headerLines = headerText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val fullLines = fullText.lines().map { it.trim() }.filter { it.isNotEmpty() }

        val headerAsset = headerLines.firstNotNullOfOrNull { parseAssetPair(it) }
        val anyAsset = headerAsset ?: fullLines.firstNotNullOfOrNull { parseAssetPair(it) }

        var detectedTimeframe: ChartTimeframe? = null
        var detectedTimeframeLabel: String? = null
        var detectedExpiryLabel: String? = null
        var countdown = CountdownInfo()
        val prices = mutableListOf<Double>()
        val indicatorMentions = mutableListOf<String>()

        val countdownRegex = Regex("""\b(\d{1,2}):(\d{2})\b""")
        val priceRegex = Regex("""\b\d{1,6}(?:,\d{3})*\.\d{1,6}\b""")

        // Check header lines first for chart interval/timeframe
        for (line in headerLines + fullLines) {
            val upper = line.uppercase()
            val isExpiryLine = "EXP" in upper || "DURATION" in upper || "TRADE TIME" in upper

            if (isExpiryLine && detectedExpiryLabel == null) {
                detectedExpiryLabel = parseExpiryFromLine(line)
            }

            if (!isExpiryLine && detectedTimeframe == null) {
                parseTimeframe(line)?.let { (tf, raw) ->
                    detectedTimeframe = tf
                    detectedTimeframeLabel = raw
                }
            }
        }

        for (line in fullLines) {
            val upper = line.uppercase()
            val isExpiryLine = "EXP" in upper || "DURATION" in upper || "TRADE TIME" in upper

            if (!isExpiryLine && countdown.secondsRemaining == null) {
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
            }

            priceRegex.findAll(line).forEach { match ->
                match.value.replace(",", "").toDoubleOrNull()?.let { prices.add(it) }
            }

            if ("RSI" in upper || "MACD" in upper || "EMA" in upper || "BOLL" in upper || "ATR" in upper || "STOCH" in upper) {
                indicatorMentions.add(line.take(40))
            }
        }

        val cleanPrices = prices.distinct().sorted()
        return OcrChartExtraction(
            detectedAsset = anyAsset,
            headerAssetCandidate = headerAsset,
            detectedTimeframe = detectedTimeframe,
            detectedTimeframeLabel = detectedTimeframeLabel,
            detectedExpiryLabel = detectedExpiryLabel,
            visiblePrices = cleanPrices,
            latestPriceLabel = cleanPrices.lastOrNull()?.toString(),
            indicatorMentions = indicatorMentions.distinct(),
            countdown = countdown,
            rawLinesCount = fullLines.size
        )
    }

    internal fun parseAssetPair(line: String): String? {
        val upper = line.uppercase()
        val slashRegex = Regex("""\b([A-Z]{3})\s*/\s*([A-Z]{3})(?:\s*\(OTC\))?""")
        slashRegex.find(upper)?.let { match ->
            val base = match.groupValues[1]
            val quote = match.groupValues[2]
            if (base in knownCodes || quote in knownCodes) {
                val otc = if ("OTC" in match.value) " (OTC)" else ""
                return "$base/$quote$otc"
            }
        }

        val compactRegex = Regex("""\b([A-Z]{3})([A-Z]{3})\b""")
        compactRegex.find(upper)?.let { match ->
            val base = match.groupValues[1]
            val quote = match.groupValues[2]
            if (base in knownCodes && quote in knownCodes && base != quote) {
                return "$base/$quote"
            }
        }
        return null
    }

    internal fun parseTimeframe(line: String): Pair<ChartTimeframe, String>? {
        val lower = line.lowercase()
        return when {
            Regex("""\b(15s|15 sec)\b""").containsMatchIn(lower) -> ChartTimeframe.S15 to "15s"
            Regex("""\b(30s|30 sec)\b""").containsMatchIn(lower) -> ChartTimeframe.S30 to "30s"
            Regex("""\b(1m|m1|1 min)\b""").containsMatchIn(lower) -> ChartTimeframe.M1 to "1m"
            Regex("""\b(5m|m5|5 min)\b""").containsMatchIn(lower) -> ChartTimeframe.M5 to "5m"
            Regex("""\b(15m|m15|15 min)\b""").containsMatchIn(lower) -> ChartTimeframe.M15 to "15m"
            Regex("""\b(1h|h1|1 hr|1 hour)\b""").containsMatchIn(lower) -> ChartTimeframe.H1 to "1h"
            else -> null
        }
    }

    internal fun parseExpiryFromLine(line: String): String? {
        val tokenRegex = Regex("""(\d{1,2}:\d{2}|\d{1,3}\s*(?:s|sec|m|min|h))""", RegexOption.IGNORE_CASE)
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
