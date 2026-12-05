package com.spincyclecast.hub

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.common.api.ApiException
import com.spincyclecast.hub.youtube.YouTubeAccount
import kotlinx.coroutines.launch

/**
 * Signing in to YouTube from a button: shows Google's sign-in screen when
 * access isn't granted yet, and calls [onSignedIn] once it is. Signing in
 * happens once; afterwards Google hands out tokens without asking.
 */
@Composable
fun rememberYouTubeSignIn(account: YouTubeAccount, onSignedIn: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val signInLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (account.completeSignIn(it.data)) onSignedIn()
    }
    return {
        scope.launch {
            val screen = try {
                account.signInScreen()
            } catch (_: ApiException) {
                Toast.makeText(context, R.string.youtube_sign_in_failed, Toast.LENGTH_LONG).show()
                return@launch
            }
            if (screen == null) {
                onSignedIn()
            } else {
                signInLauncher.launch(IntentSenderRequest.Builder(screen).build())
            }
        }
    }
}
