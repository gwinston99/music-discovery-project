package com.musicdiscovery.app.auth

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope

/**
 * Handles Google OAuth 2.0 authorization on Android for the YouTube Data API v3
 * using Google Play services' AuthorizationClient API.
 */
object YouTubeAuthManager {
    const val YOUTUBE_SCOPE = "https://www.googleapis.com/auth/youtube"

    fun requestYouTubeAuthorization(
        activity: Activity,
        onAccessToken: (String) -> Unit,
        onNeedsUserConsent: (PendingIntent) -> Unit,
        onError: (String) -> Unit
    ) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(YOUTUBE_SCOPE)))
            .build()

        Identity.getAuthorizationClient(activity)
            .authorize(request)
            .addOnSuccessListener { result ->
                when {
                    result.hasResolution() -> {
                        val pendingIntent = result.pendingIntent
                        if (pendingIntent != null) {
                            onNeedsUserConsent(pendingIntent)
                        } else {
                            onError("Google OAuth consent intent was unavailable.")
                        }
                    }
                    !result.accessToken.isNullOrBlank() -> {
                        onAccessToken(result.accessToken!!)
                    }
                    else -> {
                        onError("No OAuth access token was returned by Google Play services.")
                    }
                }
            }
            .addOnFailureListener { exception ->
                onError(
                    exception.localizedMessage
                        ?: "Google OAuth authorization failed. Check your Android OAuth client configuration."
                )
            }
    }

    fun extractTokenFromConsentResult(
        activity: Activity,
        data: Intent?,
        onAccessToken: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (data == null) {
            onError("Google OAuth consent was cancelled.")
            return
        }
        runCatching {
            val result = Identity.getAuthorizationClient(activity)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                onAccessToken(token)
            } else {
                onError("Google OAuth completed without returning an access token.")
            }
        }.onFailure { exception ->
            onError(exception.localizedMessage ?: "Failed to read Google OAuth consent result.")
        }
    }
}
