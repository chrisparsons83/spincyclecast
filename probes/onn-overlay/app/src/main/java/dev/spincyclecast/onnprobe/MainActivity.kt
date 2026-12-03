package dev.spincyclecast.onnprobe

import android.app.Activity
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView

/** Shows whether the overlay permission is granted and how to drive the probe. */
class MainActivity : Activity() {
    override fun onResume() {
        super.onResume()
        val granted = Settings.canDrawOverlays(this)
        setContentView(TextView(this).apply {
            textSize = 22f
            setPadding(48, 48, 48, 48)
            text = """
                Onn Overlay Probe
                Overlay permission granted: $granted

                Drive it over adb:
                am start-foreground-service -n dev.spincyclecast.onnprobe/.OverlayService -a show
                ... -a toggle | -a hide | -a stop
                ... -a open -d <youtube playlist url>
            """.trimIndent()
        })
    }
}
