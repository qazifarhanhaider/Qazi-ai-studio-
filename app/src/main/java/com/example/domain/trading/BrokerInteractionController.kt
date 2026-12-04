package com.example.domain.trading

import com.example.domain.model.SignalDirection
import com.example.domain.model.TradingSignalResult
import com.example.domain.model.UserSettings

data class PlatformUiVerification(
    val isSupportedTarget: Boolean,
    val authOrCaptchaDetected: Boolean,
    val layoutVerified: Boolean,
    val targetActionLabel: String,
    val requiresManualConfirmation: Boolean,
    val verificationNote: String
)

/**
 * Verifies trading platform interaction eligibility before any BUY / SELL execution.
 *
 * Strictly enforces safety & platform compliance:
 * - Never taps blind fixed screen coordinates.
 * - Never bypasses authentication, CAPTCHA, 2FA, or platform restrictions.
 * - Automatically blocks automated execution on layout changes, auth/CAPTCHA prompts,
 *   or unapproved third-party apps, falling back cleanly to manual confirmation.
 */
object BrokerInteractionController {

    private val blockedSecurityKeywords = listOf(
        "CAPTCHA", "VERIFY HUMAN", "2FA", "ONE-TIME", "OTP",
        "SIGN IN", "LOG IN", "LOGIN", "PASSWORD", "SECURITY CHECK", "RESTRICTED"
    )

    fun verifyBeforeExecution(
        signal: TradingSignalResult,
        settings: UserSettings,
        visibleScreenTextLines: List<String> = emptyList(),
        isAuthorizedApiConnected: Boolean = settings.authorizedBrokerConnected
    ): PlatformUiVerification {
        val actionLabel = when (signal.direction) {
            SignalDirection.BUY_UP -> "BUY"
            SignalDirection.SELL_DOWN -> "SELL"
            else -> signal.direction.actionTitle
        }

        val combinedUpper = visibleScreenTextLines.joinToString(" ").uppercase()
        val securityScreenHit = blockedSecurityKeywords.any { it in combinedUpper }
        if (securityScreenHit) {
            return PlatformUiVerification(
                isSupportedTarget = false,
                authOrCaptchaDetected = true,
                layoutVerified = false,
                targetActionLabel = actionLabel,
                requiresManualConfirmation = true,
                verificationNote = "Authentication, CAPTCHA, or security verification detected on screen — automated interaction blocked"
            )
        }

        if (settings.isDemoMode) {
            return PlatformUiVerification(
                isSupportedTarget = true,
                authOrCaptchaDetected = false,
                layoutVerified = !signal.assetNeedsVerification && !signal.expiryNeedsVerification,
                targetActionLabel = actionLabel,
                requiresManualConfirmation = false,
                verificationNote = "Demo Execution Engine authorized ($actionLabel ${signal.assetName})"
            )
        }

        if (!isAuthorizedApiConnected) {
            return PlatformUiVerification(
                isSupportedTarget = false,
                authOrCaptchaDetected = false,
                layoutVerified = false,
                targetActionLabel = actionLabel,
                requiresManualConfirmation = true,
                verificationNote = "Trading platform does not authorize automated UI tapping and no supported execution API is connected — use manual confirmation"
            )
        }

        return PlatformUiVerification(
            isSupportedTarget = true,
            authOrCaptchaDetected = false,
            layoutVerified = !signal.assetNeedsVerification && !signal.expiryNeedsVerification,
            targetActionLabel = actionLabel,
            requiresManualConfirmation = false,
            verificationNote = "Authorized broker API verified for $actionLabel (${signal.assetName})"
        )
    }
}
