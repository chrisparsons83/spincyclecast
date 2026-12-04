package dev.spincyclecast.mediaprobe

import android.app.Activity
import android.provider.Settings
import android.widget.TextView

/** Shows whether the listener is allowed and how to drive the probe. */
class MainActivity : Activity() {
    override fun onResume() {
        super.onResume()
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true
        val sessions = Probe.sessions(this)
        setContentView(TextView(this).apply {
            textSize = 22f
            setPadding(48, 48, 48, 48)
            text = """
                Onn Media Session Probe
                Notification listener allowed: $enabled
                Active sessions: ${sessions?.map { it.packageName } ?: "refused"}

                Logs: adb logcat -s MediaProbe
                Drive it over adb:
                am start-foreground-service -n $packageName/.ProbeService -a dump
                ... -a play | pause | next | prev | watch | stop
            """.trimIndent()
        })
    }
}
