package de.kernrot.carstats.ui.settings

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import de.kernrot.carstats.AppPreferences

data class SettingsSaveResult(
    val scaleChanged: Boolean,
    val themeChanged: Boolean,
)

class SettingsViewModel : ViewModel() {

    private val _endpointUrl = MutableLiveData<String>()
    val endpointUrl: LiveData<String> = _endpointUrl

    private val _contentScale = MutableLiveData<Float>()
    val contentScale: LiveData<Float> = _contentScale

    private val _themeMode = MutableLiveData<String>()
    val themeMode: LiveData<String> = _themeMode

    fun load(context: Context) {
        _endpointUrl.value = AppPreferences.getEndpointUrl(context)
        _contentScale.value = AppPreferences.getContentScale(context)
        _themeMode.value = AppPreferences.getThemeMode(context)
    }

    fun updateThemeMode(context: Context, themeMode: String): Boolean {
        val previous = AppPreferences.getThemeMode(context)
        AppPreferences.setThemeMode(context, themeMode)
        val updated = AppPreferences.getThemeMode(context)
        _themeMode.value = updated
        return previous != updated
    }

    fun updateContentScale(context: Context, scale: Float): Boolean {
        val previous = AppPreferences.getContentScale(context)
        AppPreferences.setContentScale(context, scale)
        val updated = AppPreferences.getContentScale(context)
        _contentScale.value = updated
        return previous != updated
    }

    fun saveEndpointUrl(context: Context, endpointUrl: String) {
        val trimmedUrl = endpointUrl.trim()
        AppPreferences.setEndpointUrl(context, trimmedUrl)
        _endpointUrl.value = trimmedUrl
    }

    fun reset(context: Context): SettingsSaveResult {
        val scaleChanged = updateContentScale(context, AppPreferences.DEFAULT_CONTENT_SCALE)
        val themeChanged = updateThemeMode(context, AppPreferences.DEFAULT_THEME_MODE)
        saveEndpointUrl(context, AppPreferences.DEFAULT_ENDPOINT_URL)
        return SettingsSaveResult(
            scaleChanged = scaleChanged,
            themeChanged = themeChanged,
        )
    }
}
