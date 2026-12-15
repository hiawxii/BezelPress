package com.bezelpress

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import de.robv.android.xposed.XSharedPreferences

enum class ScreenEdge(val key: String) {
    RIGHT("right"),
    LEFT("left");

    companion object {
        fun fromKey(key: String?): ScreenEdge =
            entries.firstOrNull { it.key == key } ?: RIGHT
    }
}

/**
 * Complete calibration configuration shared between the companion UI and SystemUI overlay.
 * Default Y-positions are calibrated for the iQOO Neo9 right-edge hardware button layout.
 */
data class BezelConfig(
    val enabled: Boolean = true,
    val edge: ScreenEdge = ScreenEdge.RIGHT,
    val volUpYPercent: Float = 0.29f,
    val volDownYPercent: Float = 0.38f,
    val powerYPercent: Float = 0.49f,
    val bulgeDepthDp: Float = 13f,
    val bulgeSpreadDp: Float = 96f,
    val springSpeed: Float = 1.0f,
    val showRimHighlight: Boolean = true,
    val hapticTick: Boolean = false
) {
    fun sanitized(): BezelConfig = copy(
        volUpYPercent = volUpYPercent.coerceIn(0.05f, 0.95f),
        volDownYPercent = volDownYPercent.coerceIn(0.05f, 0.95f),
        powerYPercent = powerYPercent.coerceIn(0.05f, 0.95f),
        bulgeDepthDp = bulgeDepthDp.coerceIn(4f, 28f),
        bulgeSpreadDp = bulgeSpreadDp.coerceIn(40f, 160f),
        springSpeed = springSpeed.coerceIn(0.5f, 2.0f)
    )

    fun writeToIntent(intent: Intent): Intent = intent.apply {
        putExtra(KEY_ENABLED, enabled)
        putExtra(KEY_EDGE, edge.key)
        putExtra(KEY_VOL_UP_Y, volUpYPercent)
        putExtra(KEY_VOL_DOWN_Y, volDownYPercent)
        putExtra(KEY_POWER_Y, powerYPercent)
        putExtra(KEY_BULGE_DEPTH_DP, bulgeDepthDp)
        putExtra(KEY_BULGE_SPREAD_DP, bulgeSpreadDp)
        putExtra(KEY_SPRING_SPEED, springSpeed)
        putExtra(KEY_RIM_HIGHLIGHT, showRimHighlight)
        putExtra(KEY_HAPTIC_TICK, hapticTick)
    }

    companion object {
        const val MODULE_PACKAGE = "com.bezelpress"
        const val SYSTEMUI_PACKAGE = "com.android.systemui"
        const val PREFS_NAME = "bezelpress_config"

        const val ACTION_HW_KEY = "com.bezelpress.ACTION_HW_KEY"
        const val ACTION_RELOAD_CONFIG = "com.bezelpress.ACTION_RELOAD_CONFIG"

        const val EXTRA_KEY_CODE = "extra_key_code"
        const val EXTRA_KEY_ACTION = "extra_key_action"

        const val KEY_ENABLED = "enabled"
        const val KEY_EDGE = "edge"
        const val KEY_VOL_UP_Y = "vol_up_y_percent"
        const val KEY_VOL_DOWN_Y = "vol_down_y_percent"
        const val KEY_POWER_Y = "power_y_percent"
        const val KEY_BULGE_DEPTH_DP = "bulge_depth_dp"
        const val KEY_BULGE_SPREAD_DP = "bulge_spread_dp"
        const val KEY_SPRING_SPEED = "spring_speed"
        const val KEY_RIM_HIGHLIGHT = "show_rim_highlight"
        const val KEY_HAPTIC_TICK = "haptic_tick"

        @Suppress("DEPRECATION")
        @SuppressLint("WorldReadableFiles")
        fun getWritablePrefs(context: Context): Pair<SharedPreferences, Boolean> {
            return try {
                val worldReadable = context.getSharedPreferences(
                    PREFS_NAME,
                    Context.MODE_WORLD_READABLE
                )
                worldReadable to true
            } catch (_: SecurityException) {
                // Occurs if module is not yet activated in LSPosed Manager
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) to false
            }
        }

        fun loadFromPrefs(prefs: SharedPreferences): BezelConfig {
            return BezelConfig(
                enabled = prefs.getBoolean(KEY_ENABLED, true),
                edge = ScreenEdge.fromKey(prefs.getString(KEY_EDGE, ScreenEdge.RIGHT.key)),
                volUpYPercent = prefs.getFloat(KEY_VOL_UP_Y, 0.29f),
                volDownYPercent = prefs.getFloat(KEY_VOL_DOWN_Y, 0.38f),
                powerYPercent = prefs.getFloat(KEY_POWER_Y, 0.49f),
                bulgeDepthDp = prefs.getFloat(KEY_BULGE_DEPTH_DP, 13f),
                bulgeSpreadDp = prefs.getFloat(KEY_BULGE_SPREAD_DP, 96f),
                springSpeed = prefs.getFloat(KEY_SPRING_SPEED, 1.0f),
                showRimHighlight = prefs.getBoolean(KEY_RIM_HIGHLIGHT, true),
                hapticTick = prefs.getBoolean(KEY_HAPTIC_TICK, false)
            ).sanitized()
        }

        fun saveToPrefs(prefs: SharedPreferences, config: BezelConfig) {
            val clean = config.sanitized()
            prefs.edit()
                .putBoolean(KEY_ENABLED, clean.enabled)
                .putString(KEY_EDGE, clean.edge.key)
                .putFloat(KEY_VOL_UP_Y, clean.volUpYPercent)
                .putFloat(KEY_VOL_DOWN_Y, clean.volDownYPercent)
                .putFloat(KEY_POWER_Y, clean.powerYPercent)
                .putFloat(KEY_BULGE_DEPTH_DP, clean.bulgeDepthDp)
                .putFloat(KEY_BULGE_SPREAD_DP, clean.bulgeSpreadDp)
                .putFloat(KEY_SPRING_SPEED, clean.springSpeed)
                .putBoolean(KEY_RIM_HIGHLIGHT, clean.showRimHighlight)
                .putBoolean(KEY_HAPTIC_TICK, clean.hapticTick)
                .apply()
        }

        fun loadFromXSharedPreferences(): BezelConfig {
            return runCatching {
                val xPrefs = XSharedPreferences(MODULE_PACKAGE, PREFS_NAME)
                xPrefs.makeWorldReadable()
                xPrefs.reload()
                loadFromPrefs(xPrefs)
            }.getOrElse { BezelConfig() }
        }

        fun loadFromReloadIntent(intent: Intent, fallback: BezelConfig): BezelConfig {
            if (!intent.hasExtra(KEY_ENABLED)) return fallback
            return BezelConfig(
                enabled = intent.getBooleanExtra(KEY_ENABLED, fallback.enabled),
                edge = ScreenEdge.fromKey(intent.getStringExtra(KEY_EDGE) ?: fallback.edge.key),
                volUpYPercent = intent.getFloatExtra(KEY_VOL_UP_Y, fallback.volUpYPercent),
                volDownYPercent = intent.getFloatExtra(KEY_VOL_DOWN_Y, fallback.volDownYPercent),
                powerYPercent = intent.getFloatExtra(KEY_POWER_Y, fallback.powerYPercent),
                bulgeDepthDp = intent.getFloatExtra(KEY_BULGE_DEPTH_DP, fallback.bulgeDepthDp),
                bulgeSpreadDp = intent.getFloatExtra(KEY_BULGE_SPREAD_DP, fallback.bulgeSpreadDp),
                springSpeed = intent.getFloatExtra(KEY_SPRING_SPEED, fallback.springSpeed),
                showRimHighlight = intent.getBooleanExtra(KEY_RIM_HIGHLIGHT, fallback.showRimHighlight),
                hapticTick = intent.getBooleanExtra(KEY_HAPTIC_TICK, fallback.hapticTick)
            ).sanitized()
        }
    }
}
