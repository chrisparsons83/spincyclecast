package com.spincyclecast.tv

import android.app.NotificationManager
import android.content.ComponentName
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.spincyclecast.design.GlowBackdrop
import com.spincyclecast.design.SpinCycleTheme
import com.spincyclecast.shared.LinkProtocol

/**
 * Opening the TV Companion starts its service, for the first run after
 * install (afterwards it starts at boot), and says whether the overlay
 * permission is granted and the notification listener, which reads
 * YouTube's media session, is allowed.
 */
class MainActivity : ComponentActivity() {
    private var overlayAllowed by mutableStateOf(false)
    private var listenerAllowed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CompanionService.start(this)
        setContent {
            SetupScreen(overlayAllowed, listenerAllowed, BuildConfig.VERSION_NAME)
        }
    }

    override fun onResume() {
        super.onResume()
        overlayAllowed = Settings.canDrawOverlays(this)
        listenerAllowed = getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, MediaSessionListener::class.java))
    }
}

/** What opening the TV Companion shows: whether each thing it needs is allowed, and how to allow it. */
@Composable
internal fun SetupScreen(overlayAllowed: Boolean, listenerAllowed: Boolean, version: String) {
    SpinCycleTheme {
        GlowBackdrop(Modifier.fillMaxSize()) {
            Column(Modifier.padding(48.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.setup_title, version, LinkProtocol.VERSION), style = MaterialTheme.typography.headlineMedium)
                Text(
                    stringResource(if (overlayAllowed) R.string.overlay_permission_granted else R.string.overlay_permission_missing),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    stringResource(if (listenerAllowed) R.string.listener_allowed else R.string.listener_missing),
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        }
    }
}
