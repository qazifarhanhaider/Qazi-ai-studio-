package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

sealed interface FirebaseInitStatus {
    data class Ready(
        val appName: String,
        val projectId: String?,
        val appCheckConfigured: Boolean
    ) : FirebaseInitStatus

    data class Unavailable(
        val reason: String,
        val missingConfigResource: Boolean
    ) : FirebaseInitStatus
}

object FirebaseBootstrap {

    private val lock = Any()

    @Volatile
    private var appCheckInstalled = false

    @Volatile
    private var lastError: String? = null

    fun ensureFirebaseInitialized(context: Context): FirebaseApp? {
        val appContext = context.applicationContext ?: context
        synchronized(lock) {
            val existing = FirebaseApp.getApps(appContext)
            if (existing.isNotEmpty()) {
                lastError = null
                return runCatching { FirebaseApp.getInstance() }.getOrElse { existing.firstOrNull() }
            }

            val options = runCatching { FirebaseOptions.fromResource(appContext) }.getOrNull()
            if (options == null || options.applicationId.isBlank()) {
                lastError = "Firebase configuration missing in APK (google-services.json did not generate google_app_id for ${appContext.packageName})."
                Log.e(TAG, lastError!!)
                return null
            }

            return try {
                val initialized = FirebaseApp.initializeApp(appContext, options)
                if (initialized != null && FirebaseApp.getApps(appContext).isNotEmpty()) {
                    lastError = null
                    Log.d(TAG, "FirebaseApp initialized safely for ${appContext.packageName} (project=${options.projectId}).")
                    initialized
                } else {
                    lastError = "FirebaseApp.initializeApp returned null for ${appContext.packageName}."
                    Log.e(TAG, lastError!!)
                    null
                }
            } catch (e: Exception) {
                lastError = e.localizedMessage ?: "FirebaseApp initialization failed."
                Log.e(TAG, "Failed to initialize FirebaseApp", e)
                null
            }
        }
    }

    fun isFirebaseReady(context: Context? = null): Boolean {
        if (context != null) {
            val appContext = context.applicationContext ?: context
            if (FirebaseApp.getApps(appContext).isNotEmpty()) return true
            return ensureFirebaseInitialized(appContext) != null
        }
        return runCatching { FirebaseApp.getInstance() }.isSuccess
    }

    fun diagnose(context: Context): FirebaseInitStatus {
        val app = ensureFirebaseInitialized(context)
        return if (app != null) {
            FirebaseInitStatus.Ready(
                appName = app.name,
                projectId = app.options.projectId,
                appCheckConfigured = appCheckInstalled
            )
        } else {
            val appContext = context.applicationContext ?: context
            val hasGoogleAppId = appContext.resources.getIdentifier("google_app_id", "string", appContext.packageName) != 0
            FirebaseInitStatus.Unavailable(
                reason = lastError ?: "FirebaseApp is not initialized.",
                missingConfigResource = !hasGoogleAppId
            )
        }
    }

    fun lastDiagnosticMessage(): String =
        lastError ?: "FirebaseApp is not initialized. Verify google-services.json is configured for com.aistudio.tradingvision.kxrmpz."

    fun configureAppCheckInternal(context: Context, intent: Intent?) {
        val appContext = context.applicationContext ?: context
        try {
            val app = ensureFirebaseInitialized(appContext)
            if (app == null) {
                Log.e(TAG, "Skipping App Check installation because FirebaseApp could not initialize: ${lastDiagnosticMessage()}")
                return
            }

            synchronized(lock) {
                if (BuildConfig.DEBUG) {
                    val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
                    if (!debugToken.isNullOrEmpty()) {
                        val persistenceKey = app.persistenceKey
                        val prefs = appContext.getSharedPreferences(
                            "$DEBUG_STORE_PREFIX$persistenceKey",
                            Context.MODE_PRIVATE
                        )
                        // Synchronous commit() ensures the debug token is persisted before provider factory reads it.
                        prefs.edit()
                            .putString(DEBUG_SECRET_KEY, debugToken)
                            .commit()
                        Log.d(TAG, "App Check debug secret configured successfully.")
                    } else if (!appCheckInstalled) {
                        Log.w(TAG, "No debug token found in Intent extra.")
                    }

                    if (!appCheckInstalled || !debugToken.isNullOrEmpty()) {
                        FirebaseAppCheck.getInstance(app).installAppCheckProviderFactory(
                            DebugAppCheckProviderFactory.getInstance()
                        )
                        appCheckInstalled = true
                        Log.d(TAG, "DebugAppCheckProviderFactory installed.")
                    }
                } else if (!appCheckInstalled) {
                    val resId = appContext.resources.getIdentifier(
                        RECAPTCHA_SITE_KEY_RES,
                        "string",
                        appContext.packageName
                    )
                    if (resId != 0) {
                        val siteKey = appContext.getString(resId)
                        if (siteKey.isNotBlank()) {
                            FirebaseAppCheck.getInstance(app).installAppCheckProviderFactory(
                                RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                            )
                            appCheckInstalled = true
                            Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                        } else {
                            Log.e(TAG, "recaptcha_site_key resource string is blank.")
                        }
                    } else {
                        Log.e(TAG, "recaptcha_site_key string resource not found in package.")
                    }
                }
            }
        } catch (e: Exception) {
            lastError = e.localizedMessage ?: "App Check initialization failed."
            Log.e(TAG, "Failed to initialize Firebase App Check", e)
        }
    }

    fun ensureAppCheckConfiguredIfNeeded(context: Context) {
        if (!appCheckInstalled) {
            configureAppCheckInternal(context.applicationContext ?: context, null)
        }
    }
}

fun configureAppCheck(context: Context, intent: Intent?) {
    FirebaseBootstrap.configureAppCheckInternal(context, intent)
}
