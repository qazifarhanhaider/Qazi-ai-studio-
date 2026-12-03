package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.ai.FirebaseBootstrap
import com.example.ai.FirebaseInitStatus
import com.example.domain.analysis.ChartVisionProcessor
import com.example.domain.model.ChartTimeframe
import com.example.ui.components.DemoChartBitmapGenerator
import com.example.ui.components.DemoScenario
import com.google.firebase.FirebaseApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TradingVisionApplication::class)
class ExampleRobolectricTest {

    @Test
    fun `app name matches AI Trading Vision`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("AI Trading Vision", appName)
    }

    @Test
    fun `firebase initializes cleanly in application process and prevents duplicate init`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = FirebaseBootstrap.ensureFirebaseInitialized(context)
        val second = FirebaseBootstrap.ensureFirebaseInitialized(context)
        val status = FirebaseBootstrap.diagnose(context)

        assertNotNull("Expected FirebaseApp to initialize from packaged google-services.json", first)
        assertEquals(first?.name, second?.name)
        assertEquals(1, FirebaseApp.getApps(context).size)
        assertTrue("Expected FirebaseInitStatus.Ready, got $status", status is FirebaseInitStatus.Ready)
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

    @Test
    fun `vision processor detects tradingview teal-green and coral-red candles`() {
        val width = 800
        val height = 500
        val bg = Color.rgb(19, 23, 34)
        val teal = Color.rgb(38, 166, 154) // #26A69A
        val coral = Color.rgb(239, 83, 80) // #EF5350
        val pixels = IntArray(width * height) { bg }

        for (i in 0 until 8) {
            val left = 60 + i * 50
            val color = if (i % 2 == 0) teal else coral
            val top = 160 - i * 6
            val bottom = 250 - i * 6
            for (y in top..bottom) {
                for (x in left until (left + 18)) {
                    pixels[y * width + x] = color
                }
            }
        }

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)

        val extraction = ChartVisionProcessor.processBitmap(bmp)
        assertTrue(
            "Expected >= 6 teal/coral candles, got ${extraction.candles.size}",
            extraction.candles.size >= 6
        )
        assertTrue("Expected teal bullish candles detected", extraction.greenCandleCount >= 3)
        assertTrue("Expected coral bearish candles detected", extraction.redCandleCount >= 3)
        bmp.recycle()
        extraction.croppedChartBitmap.recycle()
    }

    @Test
    fun `signal engine completes pipeline and produces validated signal when Firebase AI fails`() = kotlinx.coroutines.test.runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(
            context,
            com.example.data.local.TradingVisionDatabase::class.java
        ).allowMainThreadQueries().build()
        val repo = com.example.data.local.SignalRepository(db.signalDao(), db.executionLogDao())

        val failingGemini = object : com.example.ai.GeminiChartAnalyzer(context) {
            override suspend fun analyzeChart(
                chartBitmap: Bitmap,
                modelProfile: com.example.domain.model.AiModelProfile,
                vision: com.example.domain.analysis.VisionChartExtraction,
                ocr: com.example.domain.analysis.OcrChartExtraction,
                technical: com.example.domain.model.TechnicalSnapshot,
                priceAction: com.example.domain.model.PriceActionSnapshot,
                runSecondaryVerification: Boolean
            ): com.example.ai.AiVisionAnalysisOutput {
                throw com.example.ai.AiChartAnalysisException(
                    com.example.ai.AiFailureCategory.FIREBASE_NOT_INITIALIZED,
                    "Simulated FirebaseApp unavailable"
                )
            }
        }
        val fakeOcr = object : com.example.domain.analysis.ChartOcrAnalyzer() {
            override suspend fun extractLabels(bitmap: Bitmap): com.example.domain.analysis.OcrChartExtraction {
                return com.example.domain.analysis.OcrChartExtraction(
                    detectedAsset = "USD/JPY",
                    headerAssetCandidate = "USD/JPY",
                    detectedTimeframe = ChartTimeframe.M1,
                    detectedTimeframeLabel = "1m",
                    detectedExpiryLabel = "1m"
                )
            }
        }

        val engine = com.example.domain.analysis.TradingSignalEngine(
            signalRepository = repo,
            context = context,
            ocrAnalyzer = fakeOcr,
            geminiAnalyzer = failingGemini
        )

        val series = DemoChartBitmapGenerator.generateSeries(DemoScenario.USD_JPY_BULLISH, count = 40)
        val bitmap = DemoChartBitmapGenerator.renderChartBitmap(
            candles = series,
            asset = "USD/JPY",
            timeframe = ChartTimeframe.M1,
            expiryLabel = "1m",
            countdownSeconds = 18
        )

        val stages = mutableListOf<com.example.domain.model.ScanStage>()
        val result = engine.analyzeChartBitmap(
            rawBitmap = bitmap,
            modelProfile = com.example.domain.model.AiModelProfile.GEMINI_4_HYDROGEN,
            secondaryVerificationEnabled = true,
            isDemoMode = true,
            onProgress = { stages.add(it.stage) }
        )

        assertTrue("Expected COMPLETE stage", com.example.domain.model.ScanStage.COMPLETE in stages)
        assertEquals("USD/JPY", result.assetName)
        assertEquals("1-minute (1m)", result.detectedTimeframeLabel)
        assertEquals("Local CV + Technical Engine", result.modelUsed)
        assertTrue(result.secondaryVerificationStatus.contains("Firebase Not Initialized"))
        assertTrue(result.id > 0L)

        bitmap.recycle()
        db.close()
    }
}
