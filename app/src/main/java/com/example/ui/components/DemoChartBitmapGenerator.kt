package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.example.domain.model.ChartTimeframe
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class DemoScenario(
    val label: String,
    val embeddedAsset: String,
    val embeddedTimeframe: ChartTimeframe,
    val embeddedExpiry: String?,
    val embeddedPayoutPercent: Int? = null
) {
    USD_JPY_BULLISH("USD/JPY Breakout", "USD/JPY", ChartTimeframe.M1, "1m", 85),
    EUR_USD_BEARISH("EUR/USD Rejection", "EUR/USD", ChartTimeframe.M5, "5m", 84),
    USD_INR_RANGE("USD/INR Range", "USD/INR (OTC)", ChartTimeframe.S30, null, null),
    GBP_USD_REVERSAL("GBP/USD Reversal", "GBP/USD", ChartTimeframe.M15, "3m", 80)
}

object DemoChartBitmapGenerator {

    data class DemoCandle(
        val open: Double,
        val high: Double,
        val low: Double,
        val close: Double
    )

    fun generateSeries(scenario: DemoScenario, count: Int = 42): List<DemoCandle> {
        val list = mutableListOf<DemoCandle>()
        var price = if (scenario.embeddedAsset.startsWith("USD/JPY")) 152.420 else 1.08420
        val unit = if (scenario.embeddedAsset.startsWith("USD/JPY")) 0.025 else 0.00025

        for (i in 0 until count) {
            val wave = sin(i * 0.45) * unit * 1.1
            val drift = when (scenario) {
                DemoScenario.USD_JPY_BULLISH -> if (i > 26) unit * 1.1 else unit * 0.35
                DemoScenario.EUR_USD_BEARISH -> if (i > 26) -unit * 1.15 else -unit * 0.30
                DemoScenario.USD_INR_RANGE -> if (i % 2 == 0) unit * 0.45 else -unit * 0.45
                DemoScenario.GBP_USD_REVERSAL -> if (i < 24) -unit * 0.7 else unit * 1.25
            }
            val open = price
            val delta = drift + wave * 0.55 + ((i % 5) - 2) * unit * 0.2
            val close = (open + delta).coerceAtLeast(unit * 20)
            val wickScale = if (scenario == DemoScenario.GBP_USD_REVERSAL) unit * 1.4 else unit * 0.7
            val high = max(open, close) + wickScale * (1.0 + (i % 3) * 0.35)
            val low = min(open, close) - wickScale * (1.0 + ((i + 1) % 3) * 0.35)
            list.add(DemoCandle(open, high, low, close))
            price = close
        }
        return list
    }

    fun renderChartBitmap(
        candles: List<DemoCandle>,
        asset: String,
        timeframe: ChartTimeframe,
        expiryLabel: String?,
        countdownSeconds: Int,
        payoutPercent: Int? = null,
        width: Int = 1080,
        height: Int = 720
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(8, 12, 22))

        val gridPaint = Paint().apply {
            color = Color.argb(38, 100, 160, 220)
            strokeWidth = 1.5f
        }
        val chartLeft = 36f
        val chartRight = width * 0.85f
        val chartTop = 86f
        val chartBottom = height * 0.72f
        val rsiTop = height * 0.76f
        val rsiBottom = height * 0.94f

        for (i in 0..4) {
            val y = chartTop + (chartBottom - chartTop) * i / 4f
            canvas.drawLine(chartLeft, y, chartRight, y, gridPaint)
        }
        for (j in 0..6) {
            val x = chartLeft + (chartRight - chartLeft) * j / 6f
            canvas.drawLine(x, chartTop, x, chartBottom, gridPaint)
        }

        val minP = candles.minOfOrNull { it.low } ?: 1.0800
        val maxP = candles.maxOfOrNull { it.high } ?: 1.0900
        val range = (maxP - minP).coerceAtLeast(1e-5)

        fun priceToY(p: Double): Float {
            val norm = ((p - minP) / range).toFloat()
            return chartBottom - norm * (chartBottom - chartTop)
        }

        val isJpy = asset.startsWith("USD/JPY")
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(210, 226, 248)
            textSize = 26f
            isFakeBoldText = true
        }
        for (i in 0..4) {
            val p = maxP - range * (i / 4.0)
            val y = chartTop + (chartBottom - chartTop) * i / 4f + 9f
            val formatted = if (isJpy) String.format("%.3f", p) else String.format("%.5f", p)
            canvas.drawText(formatted, chartRight + 14f, y, textPaint)
        }

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 229, 255)
            textSize = 32f
            isFakeBoldText = true
        }
        val headerLabel = if (payoutPercent != null) "$asset  ${timeframe.code}  $payoutPercent%" else "$asset  ${timeframe.code}"
        canvas.drawText(headerLabel, 40f, 52f, headerPaint)

        if (!expiryLabel.isNullOrBlank()) {
            val expPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(167, 139, 250)
                textSize = 25f
                isFakeBoldText = true
            }
            canvas.drawText("Expiry: $expiryLabel", width * 0.48f, 52f, expPaint)
        }

        val timerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (countdownSeconds <= 2) Color.rgb(255, 202, 40) else Color.rgb(240, 245, 255)
            textSize = 30f
            isFakeBoldText = true
        }
        val mm = countdownSeconds / 60
        val ss = countdownSeconds % 60
        canvas.drawText(String.format("%02d:%02d", mm, ss), chartRight - 95f, 52f, timerPaint)

        val step = (chartRight - chartLeft) / candles.size.coerceAtLeast(1)
        val bodyWidth = (step * 0.62f).coerceAtLeast(6f)
        val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0, 230, 118) }
        val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 61, 113) }
        val wickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 3f }

        candles.forEachIndexed { idx, c ->
            val cx = chartLeft + idx * step + step * 0.5f
            val isBull = c.close >= c.open
            val paint = if (isBull) greenPaint else redPaint
            wickPaint.color = paint.color

            val highY = priceToY(c.high)
            val lowY = priceToY(c.low)
            val openY = priceToY(c.open)
            val closeY = priceToY(c.close)

            canvas.drawLine(cx, highY, cx, lowY, wickPaint)
            val topY = min(openY, closeY)
            val botY = max(openY, closeY).coerceAtLeast(topY + 3f)
            canvas.drawRect(cx - bodyWidth / 2f, topY, cx + bodyWidth / 2f, botY, paint)
        }

        canvas.drawLine(chartLeft, rsiTop - 12f, chartRight, rsiTop - 12f, gridPaint)
        val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(160, 175, 205)
            textSize = 22f
        }
        canvas.drawText("RSI(14)", 40f, rsiTop + 18f, subLabelPaint)
        val path = Path()
        candles.forEachIndexed { idx, c ->
            val cx = chartLeft + idx * step + step * 0.5f
            val norm = ((c.close - minP) / range).toFloat().coerceIn(0.1f, 0.9f)
            val ry = rsiBottom - norm * (rsiBottom - rsiTop)
            if (idx == 0) path.moveTo(cx, ry) else path.lineTo(cx, ry)
        }
        val rsiLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(139, 92, 246)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawPath(path, rsiLinePaint)

        return bmp
    }
}
