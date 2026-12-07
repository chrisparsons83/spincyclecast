package com.spincyclecast.hub.backup

import com.spincyclecast.hub.settings.DefaultLengths
import com.spincyclecast.hub.settings.FallbackChannel
import com.spincyclecast.hub.settings.HrBand
import com.spincyclecast.hub.settings.RememberedBike
import com.spincyclecast.hub.settings.RememberedStrap
import com.spincyclecast.hub.settings.RiderSettingsSnapshot
import com.spincyclecast.shared.OverlaySide
import org.json.JSONException
import org.json.JSONObject

/**
 * The settings half of a backup, as JSON a person can read. A setting the file
 * leaves out reads as its default, and one it adds is ignored, so a backup
 * from another version of the app still restores.
 */
internal object SettingsJson {

    fun write(settings: RiderSettingsSnapshot): String = JSONObject()
        .put("enduranceHrBand", JSONObject().put("lowBpm", settings.enduranceHrBand.lowBpm).put("highBpm", settings.enduranceHrBand.highBpm))
        .put(
            "defaultLengths",
            JSONObject()
                .put("enduranceMinutes", settings.defaultLengths.enduranceMinutes)
                .put("otherMinutes", settings.defaultLengths.otherMinutes),
        )
        .put("lastOverlaySide", settings.lastOverlaySide.name)
        .put("rememberedBike", settings.rememberedBike?.let { JSONObject().put("address", it.address).put("name", it.name) })
        .put("rememberedStrap", settings.rememberedStrap?.let { JSONObject().put("address", it.address).put("name", it.name) })
        .put("fallbackChannel", settings.fallbackChannel?.let { JSONObject().put("id", it.id).put("title", it.title) })
        .put("bikeSetupDone", settings.bikeSetupDone)
        .toString(2)

    fun read(text: String): RiderSettingsSnapshot {
        val defaults = RiderSettingsSnapshot()
        try {
            val json = JSONObject(text)
            return RiderSettingsSnapshot(
                enduranceHrBand = json.optJSONObject("enduranceHrBand")?.let {
                    HrBand(it.optInt("lowBpm", defaults.enduranceHrBand.lowBpm), it.optInt("highBpm", defaults.enduranceHrBand.highBpm))
                } ?: defaults.enduranceHrBand,
                defaultLengths = json.optJSONObject("defaultLengths")?.let {
                    DefaultLengths(
                        it.optInt("enduranceMinutes", defaults.defaultLengths.enduranceMinutes),
                        it.optInt("otherMinutes", defaults.defaultLengths.otherMinutes),
                    )
                } ?: defaults.defaultLengths,
                lastOverlaySide = OverlaySide.entries.find { it.name == json.optString("lastOverlaySide") } ?: defaults.lastOverlaySide,
                rememberedBike = json.optJSONObject("rememberedBike")?.let { RememberedBike(it.getString("address"), it.optString("name")) },
                rememberedStrap = json.optJSONObject("rememberedStrap")?.let { RememberedStrap(it.getString("address"), it.optString("name")) },
                fallbackChannel = json.optJSONObject("fallbackChannel")?.let { FallbackChannel(it.getString("id"), it.optString("title")) },
                bikeSetupDone = json.optBoolean("bikeSetupDone", defaults.bikeSetupDone),
            )
        } catch (error: JSONException) {
            throw BackupException("The backup's settings cannot be read", error)
        }
    }
}
