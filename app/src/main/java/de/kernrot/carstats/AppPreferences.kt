package de.kernrot.carstats

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import kotlin.math.roundToInt

enum class SensorFrequencyClass(
    val storageKey: String,
    val label: String,
    val intervalMs: Long,
) {
    F_0_01S("0.01s", "0.01 s", 10L),
    F_0_1S("0.1s", "0.1 s", 100L),
    F_1S("1s", "1 s", 1_000L),
    F_2S("2s", "2 s", 2_000L),
    F_5S("5s", "5 s", 5_000L),
    F_10S("10s", "10 s", 10_000L),
    SLOWER(">10s", ">10 s", 30_000L),
    UNKNOWN("unknown", "Offen", Long.MAX_VALUE);

    fun isFasterThan(other: SensorFrequencyClass?): Boolean {
        if (this == UNKNOWN) return false
        if (other == null || other == UNKNOWN) return true
        return this.intervalMs < other.intervalMs
    }

    companion object {
        fun fromStorageKey(key: String?): SensorFrequencyClass {
            return when (key) {
                "high" -> F_1S
                "medium" -> F_10S
                "low" -> SLOWER
                else -> entries.firstOrNull { it.storageKey == key } ?: UNKNOWN
            }
        }

        fun fromIntervalMs(intervalMs: Double?): SensorFrequencyClass {
            if (intervalMs == null) return UNKNOWN
            return when {
                intervalMs <= 50.0 -> F_0_01S
                intervalMs <= 500.0 -> F_0_1S
                intervalMs <= 1_500.0 -> F_1S
                intervalMs <= 3_500.0 -> F_2S
                intervalMs <= 7_500.0 -> F_5S
                intervalMs <= 15_000.0 -> F_10S
                else -> SLOWER
            }
        }
    }
}

object AppPreferences {
    const val PREFS_NAME = "CarStats"
    const val INTERVAL_PREFS_NAME = "CarStatsSensorIntervals"
    const val FREQ_CLASS_PREFS_NAME = "CarStatsSensorFrequencyClass"
    const val KEY_ENDPOINT_URL = "endpoint_url"
    const val KEY_CONTENT_SCALE = "content_scale"
    const val KEY_THEME_MODE = "theme_mode"
    const val KEY_DISABLED_DETAIL_SENSORS = "disabled_detail_sensors"

    const val DEFAULT_ENDPOINT_URL = "https://data.bbbeton.de/api/carstats/test"
    const val DEFAULT_CONTENT_SCALE = 1.0f
    const val MIN_CONTENT_SCALE = 0.5f
    const val MAX_CONTENT_SCALE = 2.0f

    const val THEME_SYSTEM = "system"
    const val THEME_LIGHT = "light"
    const val THEME_DARK = "dark"
    const val DEFAULT_THEME_MODE = THEME_SYSTEM

    fun getEndpointUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_ENDPOINT_URL, DEFAULT_ENDPOINT_URL) ?: DEFAULT_ENDPOINT_URL
    }

    fun setEndpointUrl(context: Context, url: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_ENDPOINT_URL, url.trim()).apply()
    }

    fun getContentScale(context: Context): Float {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getFloat(KEY_CONTENT_SCALE, DEFAULT_CONTENT_SCALE)
            .coerceIn(MIN_CONTENT_SCALE, MAX_CONTENT_SCALE)
    }

    fun setContentScale(context: Context, scale: Float) {
        val clamped = scale.coerceIn(MIN_CONTENT_SCALE, MAX_CONTENT_SCALE)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putFloat(KEY_CONTENT_SCALE, clamped).apply()
    }

    fun getThemeMode(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val value = prefs.getString(KEY_THEME_MODE, DEFAULT_THEME_MODE)
        return when (value) {
            THEME_LIGHT, THEME_DARK, THEME_SYSTEM -> value
            else -> DEFAULT_THEME_MODE
        }
    }

    fun setThemeMode(context: Context, mode: String) {
        val normalized = when (mode) {
            THEME_LIGHT, THEME_DARK, THEME_SYSTEM -> mode
            else -> DEFAULT_THEME_MODE
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_THEME_MODE, normalized).apply()
    }

    fun applyThemeMode(context: Context) {
        val nightMode = when (getThemeMode(context)) {
            THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }

    fun applyScaling(baseContext: Context): Context {
        val scale = getContentScale(baseContext)
        if (scale == DEFAULT_CONTENT_SCALE) {
            return baseContext
        }
        val config = Configuration(baseContext.resources.configuration)
        val baseDpi = baseContext.resources.displayMetrics.densityDpi
        config.densityDpi = (baseDpi * scale).roundToInt().coerceAtLeast(120)
        return baseContext.createConfigurationContext(config)
    }

    fun getDisabledDetailSensors(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getStringSet(KEY_DISABLED_DETAIL_SENSORS, emptySet())
        return if (stored == null) emptySet() else HashSet(stored)
    }

    fun setDisabledDetailSensors(context: Context, keys: Set<String>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(KEY_DISABLED_DETAIL_SENSORS, HashSet(keys)).apply()
    }

    fun getAllFastestIntervals(context: Context): Map<String, Long> {
        val prefs = context.getSharedPreferences(INTERVAL_PREFS_NAME, Context.MODE_PRIVATE)
        val result = HashMap<String, Long>()
        for ((k, v) in prefs.all) {
            val ms = (v as? Number)?.toLong()
            if (ms != null && ms >= 10L) {
                result[k] = ms
            }
        }
        return result
    }

    fun getFastestIntervalMs(context: Context, key: String): Long? {
        val prefs = context.getSharedPreferences(INTERVAL_PREFS_NAME, Context.MODE_PRIVATE)
        val stored = prefs.getLong(key, -1L)
        return if (stored >= 10L) stored else null
    }

    fun recordFastestIntervalMs(context: Context, key: String, intervalMs: Long): Long {
        val clamped = intervalMs.coerceIn(10L, 36_000_000L)
        val prefs = context.getSharedPreferences(INTERVAL_PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getLong(key, Long.MAX_VALUE)
        if (clamped < current) {
            prefs.edit().putLong(key, clamped).apply()
            return clamped
        }
        return current
    }

    fun getAllFrequencyClasses(context: Context): Map<String, SensorFrequencyClass> {
        val prefs = context.getSharedPreferences(FREQ_CLASS_PREFS_NAME, Context.MODE_PRIVATE)
        val result = HashMap<String, SensorFrequencyClass>()
        for ((k, v) in prefs.all) {
            val parsed = SensorFrequencyClass.fromStorageKey(v as? String)
            if (parsed != SensorFrequencyClass.UNKNOWN) {
                result[k] = parsed
            }
        }
        return result
    }

    fun setFrequencyClass(context: Context, key: String, freqClass: SensorFrequencyClass): SensorFrequencyClass {
        if (freqClass == SensorFrequencyClass.UNKNOWN) return SensorFrequencyClass.UNKNOWN
        val prefs = context.getSharedPreferences(FREQ_CLASS_PREFS_NAME, Context.MODE_PRIVATE)
        val existing = SensorFrequencyClass.fromStorageKey(prefs.getString(key, null))
        if (freqClass.isFasterThan(existing)) {
            prefs.edit().putString(key, freqClass.storageKey).apply()
            return freqClass
        }
        return existing
    }
}
