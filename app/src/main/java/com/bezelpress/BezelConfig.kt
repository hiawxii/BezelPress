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

data class OutlineColorPreset(
    val name: String,
    val argb: Int
)

/**
 * Complete calibration & visual customization configuration shared between the companion UI
 * and the SystemUI overlay.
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
    val rimColorArgb: Int = DEFAULT_RIM_COLOR_ARGB,
    val rimThicknessDp: Float = DEFAULT_RIM_THICKNESS_DP,
    val rimOpacity: Float = DEFAULT_RIM_OPACITY,
    val rimGlowDp: Float = DEFAULT_RIM_GLOW_DP,
    val hapticTick: Boolean = false
) {
    fun sanitized(): BezelConfig = copy(
        volUpYPercent = volUpYPercent.coerceIn(0.05f, 0.95f),
        volDownYPercent = volDownYPercent.coerceIn(0.05f, 0.95f),
        powerYPercent = powerYPercent.coerceIn(0.05f, 0.95f),
        bulgeDepthDp = bulgeDepthDp.coerceIn(4f, 28f),
        bulgeSpreadDp = bulgeSpreadDp.coerceIn(40f, 160f),
        springSpeed = springSpeed.coerceIn(0.5f, 2.0f),
        // Always normalize stored RGB color to opaque; alpha is controlled by rimOpacity
        rimColorArgb = (0xFF shl 24) or (rimColorArgb and 0x00FFFFFF),
        rimThicknessDp = rimThicknessDp.coerceIn(MIN_RIM_THICKNESS_DP, MAX_RIM_THICKNESS_DP),
        rimOpacity = rimOpacity.coerceIn(MIN_RIM_OPACITY, MAX_RIM_OPACITY),
        rimGlowDp = rimGlowDp.coerceIn(MIN_RIM_GLOW_DP, MAX_RIM_GLOW_DP)
    )

    fun saveToPreferences(context: Context): Boolean {
        val (prefs, worldReadable) = getWritablePrefs(context)
        saveToPrefs(prefs, this)
        return worldReadable
    }

    fun writeToIntent(intent: Intent): Intent = intent.apply {
        val clean = sanitized()
        putExtra(KEY_ENABLED, clean.enabled)
        putExtra(KEY_EDGE, clean.edge.key)
        putExtra(KEY_VOL_UP_Y, clean.volUpYPercent)
        putExtra(KEY_VOL_DOWN_Y, clean.volDownYPercent)
        putExtra(KEY_POWER_Y, clean.powerYPercent)
        putExtra(KEY_BULGE_DEPTH_DP, clean.bulgeDepthDp)
        putExtra(KEY_BULGE_SPREAD_DP, clean.bulgeSpreadDp)
        putExtra(KEY_SPRING_SPEED, clean.springSpeed)
        putExtra(KEY_RIM_HIGHLIGHT, clean.showRimHighlight)
        putExtra(KEY_RIM_COLOR, clean.rimColorArgb)
        putExtra(KEY_RIM_THICKNESS_DP, clean.rimThicknessDp)
        putExtra(KEY_RIM_OPACITY, clean.rimOpacity)
        putExtra(KEY_RIM_GLOW_DP, clean.rimGlowDp)
        putExtra(KEY_HAPTIC_TICK, clean.hapticTick)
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
        const val KEY_RIM_COLOR = "rim_color_argb"
        const val KEY_RIM_THICKNESS_DP = "rim_thickness_dp"
        const val KEY_RIM_OPACITY = "rim_opacity"
        const val KEY_RIM_GLOW_DP = "rim_glow_dp"
        const val KEY_HAPTIC_TICK = "haptic_tick"

        const val DEFAULT_RIM_COLOR_ARGB: Int = 0xFF00E5FF.toInt()
        const val DEFAULT_RIM_THICKNESS_DP: Float = 1.6f
        const val DEFAULT_RIM_OPACITY: Float = 0.78f
        const val DEFAULT_RIM_GLOW_DP: Float = 6.0f

        const val MIN_RIM_THICKNESS_DP: Float = 0.5f
        const val MAX_RIM_THICKNESS_DP: Float = 6.0f
        const val MIN_RIM_OPACITY: Float = 0.10f
        const val MAX_RIM_OPACITY: Float = 1.00f
        const val MIN_RIM_GLOW_DP: Float = 0.0f
        const val MAX_RIM_GLOW_DP: Float = 18.0f

        val OUTLINE_COLOR_PRESETS: List<OutlineColorPreset> = listOf(
            OutlineColorPreset("Cyan", 0xFF00E5FF.toInt()),
            OutlineColorPreset("White", 0xFFFFFFFF.toInt()),
            OutlineColorPreset("Ice Blue", 0xFF7DD3FC.toInt()),
            OutlineColorPreset("Neon Green", 0xFF39FF14.toInt()),
            OutlineColorPreset("Gold", 0xFFFFD54F.toInt()),
            OutlineColorPreset("Coral", 0xFFFF6B6B.toInt()),
            OutlineColorPreset("Magenta", 0xFFFF2D95.toInt()),
            OutlineColorPreset("Violet", 0xFFA855F7.toInt()),
            OutlineColorPreset("Silver", 0xFFCBD5E1.toInt()),
            OutlineColorPreset("Stealth Gray", 0xFF64748B.toInt())
        )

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
                rimColorArgb = prefs.getInt(KEY_RIM_COLOR, DEFAULT_RIM_COLOR_ARGB),
                rimThicknessDp = prefs.getFloat(KEY_RIM_THICKNESS_DP, DEFAULT_RIM_THICKNESS_DP),
                rimOpacity = prefs.getFloat(KEY_RIM_OPACITY, DEFAULT_RIM_OPACITY),
                rimGlowDp = prefs.getFloat(KEY_RIM_GLOW_DP, DEFAULT_RIM_GLOW_DP),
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
                .putInt(KEY_RIM_COLOR, clean.rimColorArgb)
                .putFloat(KEY_RIM_THICKNESS_DP, clean.rimThicknessDp)
                .putFloat(KEY_RIM_OPACITY, clean.rimOpacity)
                .putFloat(KEY_RIM_GLOW_DP, clean.rimGlowDp)
                .putBoolean(KEY_HAPTIC_TICK, clean.hapticTick)
                .apply()
        }

        fun sendReloadBroadcast(context: Context, config: BezelConfig) {
            val intent = Intent(ACTION_RELOAD_CONFIG).apply {
                setPackage(SYSTEMUI_PACKAGE)
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                config.writeToIntent(this)
            }
            context.sendBroadcast(intent)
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
                rimColorArgb = intent.getIntExtra(KEY_RIM_COLOR, fallback.rimColorArgb),
                rimThicknessDp = intent.getFloatExtra(KEY_RIM_THICKNESS_DP, fallback.rimThicknessDp),
                rimOpacity = intent.getFloatExtra(KEY_RIM_OPACITY, fallback.rimOpacity),
                rimGlowDp = intent.getFloatExtra(KEY_RIM_GLOW_DP, fallback.rimGlowDp),
                hapticTick = intent.getBooleanExtra(KEY_HAPTIC_TICK, fallback.hapticTick)
            ).sanitized()
        }
    }
}
