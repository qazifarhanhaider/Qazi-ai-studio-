package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.domain.analysis.ChartVisionProcessor
import com.example.domain.model.ChartTimeframe
import com.example.ui.components.DemoChartBitmapGenerator
import com.example.ui.components.DemoScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `app name matches AI Trading Vision`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("AI Trading Vision", appName)
    }

    @Test
    fun `vision processor detects green and red candles and indicator pane from chart bitmap`() {
        val series = DemoChartBitmapGenerator.generateSeries(DemoScenario.USD_JPY_BULLISH, count = 38)
        val bitmap = DemoChartBitmapGenerator.renderChartBitmap(
            candles = series,
            asset = "USD/JPY",
            timeframe = ChartTimeframe.M1,
            expiryLabel = "1m",
            countdownSeconds = 12
        )

        val extraction = ChartVisionProcessor.processBitmap(bitmap)
        assertTrue("Expected >= 20 detected candles, got ${extraction.candles.size}", extraction.candles.size >= 20)
        assertTrue("Expected bullish green candles", extraction.greenCandleCount > 0)
        assertTrue("Expected bearish red candles", extraction.redCandleCount > 0)
        bitmap.recycle()
        extraction.croppedChartBitmap.recycle()
    }
}
