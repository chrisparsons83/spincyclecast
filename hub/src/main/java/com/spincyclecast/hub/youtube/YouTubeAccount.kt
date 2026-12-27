package com.spincyclecast.hub.youtube

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The rider's YouTube sign-in, through Google AuthorizationClient for the
 * `youtube` scope. The OAuth client is the app's own, in Personal/testing
 * mode, matched to the app by package name and signing key, so no client id
 * or secret lives in the code.
 *
 * Once the rider has granted access, Google hands out fresh tokens without
 * asking again, so the rider stays signed in across launches.
 */
class YouTubeAccount(context: Context) {
    private val client: AuthorizationClient = Identity.getAuthorizationClient(context.applicationContext)

    private val _signedIn = MutableStateFlow<Boolean?>(null)

    /** Whether the rider has granted access; null until first checked. */
    val signedIn: StateFlow<Boolean?> = _signedIn.asStateFlow()

    /**
     * A token for the Data API, fetched without showing anything; null when
     * the rider must sign in first. Throws an [IOException] when Google can't
     * be reached for one, which says nothing about the sign-in.
     */
    suspend fun accessToken(): String? {
        val result = try {
            client.authorize(request()).await()
        } catch (error: ApiException) {
            if (error.statusCode in UNREACHABLE) {
                _signedIn.value = false
                throw IOException("Couldn't reach Google for a YouTube token", error)
            }
            null
        }
        val token = result?.takeUnless { it.hasResolution() }?.accessToken
        _signedIn.value = token != null
        return token
    }

    /** Brings [signedIn] up to date; with Google out of reach the rider counts as signed out. */
    suspend fun checkSignedIn() {
        try {
            accessToken()
        } catch (_: IOException) {
            // Already shown as signed out.
        }
    }

    /**
     * The screen that asks the rider to sign in and grant access, for the
     * activity to launch; null when access is already granted.
     */
    suspend fun signInScreen(): PendingIntent? {
        val result = client.authorize(request()).await()
        if (!result.hasResolution()) _signedIn.value = result.accessToken != null
        return result.pendingIntent?.takeIf { result.hasResolution() }
    }

    /** Reads the answer from the sign-in screen; true when the rider granted access. */
    fun completeSignIn(data: Intent?): Boolean {
        val token = try {
            data?.let { client.getAuthorizationResultFromIntent(it).accessToken }
        } catch (_: ApiException) {
            null
        }
        _signedIn.value = token != null
        return token != null
    }

    /** Forgets a token the API refused, so the next call fetches a fresh one. */
    suspend fun clearToken(token: String) {
        try {
            client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
        } catch (_: ApiException) {
            // Nothing cached to clear.
        }
    }

    private fun request(): AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(YOUTUBE_SCOPE))).build()

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { continuation.resume(it) }
        addOnFailureListener { continuation.resumeWithException(it) }
        addOnCanceledListener { continuation.cancel() }
    }

    private companion object {
        const val YOUTUBE_SCOPE = "https://www.googleapis.com/auth/youtube"

        /** The failures that mean the network, not the rider's sign-in. */
        val UNREACHABLE = setOf(CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT)
    }
}

/** The gateway the app uses: the real Data API, signed in as the rider. */
fun YouTubeAccount.gateway(): YouTubeGateway =
    HttpYouTubeGateway(accessToken = ::accessToken, onTokenRefused = ::clearToken)
