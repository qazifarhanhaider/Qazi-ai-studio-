package com.example

import android.app.Application
import android.util.Log
import com.example.ai.FirebaseBootstrap

class TradingVisionApplication : Application() {

    companion object {
        private const val TAG = "TradingVisionApp"
    }

    override fun onCreate() {
        super.onCreate()
        // Initialize FirebaseApp in the Application process before any Activity or Service
        // (such as TradingVisionService) touches Firebase.ai or FirebaseAppCheck.
        // Note: App Check itself is configured in MainActivity.onCreate(savedInstanceState)
        // with the launch Intent so debug tokens can be extracted safely.
        val app = FirebaseBootstrap.ensureFirebaseInitialized(applicationContext)
        if (app == null) {
            Log.w(TAG, "FirebaseApp unavailable at Application startup: ${FirebaseBootstrap.lastDiagnosticMessage()}")
        } else {
            Log.d(TAG, "FirebaseApp initialized in Application (${app.name}).")
        }
    }
}
