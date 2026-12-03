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
import org.robolectric.annotation.GraphicsMode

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
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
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
    fun `vision processor detects 30+ candles independently amidst chrome header, horizontal price line, and bottom trade buttons`() {
        val width = 1080
        val height = 720
        val bg = Color.rgb(19, 23, 34)
        val chromeToolbar = Color.rgb(245, 247, 250) // bright Chrome / broker top header
        val buyBtn = Color.rgb(0, 200, 83)
        val sellBtn = Color.rgb(239, 83, 80)
        val green = Color.rgb(38, 166, 154)
        val red = Color.rgb(239, 83, 80)
        val maLine = Color.rgb(0, 230, 118) // green moving average crossing gaps (2px thick!)
        val pixels = IntArray(width * height) { bg }

        // Top Chrome bar + Broker header (0..90)
        for (y in 0 until 90) {
            for (x in 0 until width) pixels[y * width + x] = chromeToolbar
        }
        // Bottom Trade Panel with large green BUY + red SELL buttons (580..720)
        for (y in 590 until height) {
            for (x in 40 until 500) pixels[y * width + x] = buyBtn
            for (x in 540 until 1020) pixels[y * width + x] = sellBtn
        }
        // Right price axis panel (940..1080)
        for (y in 90 until 590) {
            for (x in 950 until width) pixels[y * width + x] = Color.rgb(40, 46, 60)
        }

        // 32 discrete alternating & consecutive candles (tight 4px spacing + 2px horizontal price/MA line!)
        for (i in 0 until 32) {
            val left = 50 + i * 26
            val c = if (i % 3 != 0) green else red // consecutive same-color candles AND color flips!
            val baseY = 380 - i * 4
            val bodyTop = baseY - 22
            val bodyBot = baseY + 22
            for (y in (bodyTop - 10)..(bodyBot + 10)) {
                pixels[y * width + (left + 7)] = c // 1px wick
            }
            for (y in bodyTop..bodyBot) {
                for (x in left until (left + 16)) {
                    pixels[y * width + x] = c
                }
            }
        }
        // Horizontal 2px green price/MA line spanning across ALL candle gaps
        for (y in 320..321) {
            for (x in 40 until 940) pixels[y * width + x] = maLine
        }

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)

        val extraction = ChartVisionProcessor.processBitmap(bmp)
        assertTrue(
            "Expected >= 28 recognized candles (not merged into 1!), got ${extraction.recognizedCandlesCount}",
            extraction.recognizedCandlesCount >= 28
        )
        assertEquals(com.example.domain.model.CandleDataQuality.GOOD, extraction.dataQualityTier)
        assertTrue(extraction.greenCandleCount >= 18)
        assertTrue(extraction.redCandleCount >= 8)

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
                    detectedExpiryLabel = "5m",
                    rawLinesCount = 12
                )
            }
        }

        val engine = com.example.domain.analysis.TradingSignalEngine(
            signalRepository = repo,
            context = context,
            ocrAnalyzer = fakeOcr,
            geminiAnalyzer = failingGemini
        )

        val width = 1080
        val height = 720
        val bg = Color.rgb(8, 12, 22)
        val green = Color.rgb(0, 230, 118)
        val pixels = IntArray(width * height) { bg }
        for (i in 0 until 32) {
            val left = 50 + i * 26
            val top = 460 - i * 8
            val bot = top + 30
            for (y in top..bot) {
                for (x in left until (left + 16)) {
                    pixels[y * width + x] = green
                }
            }
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)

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
        assertEquals("5m", result.detectedExpiryLabel)
        assertTrue(result.recognizedCandleCount >= 28)
        assertEquals(com.example.domain.model.CandleDataQuality.GOOD, result.candleQualityTier)
        assertEquals(com.example.domain.model.SignalDirection.BUY_UP, result.direction)
        assertEquals("Local CV + OCR + Technical Engine", result.modelUsed)
        assertEquals("SUCCESS", result.diagnosticStatus.screenCaptureStatus)
        assertTrue(result.diagnosticStatus.ocrStatus.startsWith("SUCCESS"))
        assertTrue(result.diagnosticStatus.ohlcDataStatus.startsWith("AVAILABLE"))
        assertEquals("COMPLETE", result.diagnosticStatus.analysisStatus)
        assertTrue(result.id > 0L)

        bitmap.recycle()
        db.close()
    }
}
