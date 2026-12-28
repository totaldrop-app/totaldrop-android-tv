// SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package app.totaldrop.tv

import android.content.Context
import android.content.SharedPreferences
import java.net.URI

/**
 * Persistent preferences store for TotalDrop on Android TV.
 * Stores non-secret UI preferences only (`privacyRelayOnly`, `themeMode`,
 * and an optional validated custom `wss://` rendezvous server URL).
 */
class TvSettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadPrivacyRelayOnly(): Boolean =
        prefs.getBoolean(KEY_PRIVACY_RELAY_ONLY, false)

    fun savePrivacyRelayOnly(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PRIVACY_RELAY_ONLY, enabled).apply()
    }

    fun loadThemeModeName(defaultName: String = THEME_DARK): String =
        prefs.getString(KEY_THEME_MODE, defaultName)
            ?.takeIf { it in VALID_THEME_NAMES }
            ?: defaultName

    fun saveThemeModeName(modeName: String) {
        val safe = if (modeName in VALID_THEME_NAMES) modeName else THEME_DARK
        prefs.edit().putString(KEY_THEME_MODE, safe).apply()
    }

    fun loadServerUrl(defaultServer: String): String {
        val stored = prefs.getString(KEY_SERVER_URL, null)
        return validateRendezvousServerUrl(stored) ?: defaultServer
    }

    fun saveServerUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            resetServerUrl()
            return true
        }
        val valid = validateRendezvousServerUrl(trimmed) ?: return false
        prefs.edit().putString(KEY_SERVER_URL, valid).apply()
        return true
    }

    fun resetServerUrl() {
        prefs.edit().remove(KEY_SERVER_URL).apply()
    }

    companion object {
        const val PREFS_NAME = "totaldrop_tv_settings"
        const val KEY_PRIVACY_RELAY_ONLY = "privacy_relay_only"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_SERVER_URL = "server_url"
        const val THEME_DARK = "Dark"
        const val THEME_LIGHT = "Light"
        const val THEME_SYSTEM = "System"
        private val VALID_THEME_NAMES = setOf(THEME_DARK, THEME_LIGHT, THEME_SYSTEM)
        private const val MAX_SERVER_URL_LENGTH = 512

        /**
         * Validates a custom rendezvous server address before storing it:
         * requires `wss://`, a non-blank host, no whitespace or control characters,
         * no embedded credentials (`user@host`), no query string, and no fragment.
         */
        internal fun validateRendezvousServerUrl(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.length > MAX_SERVER_URL_LENGTH) return null
            if (trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) return null
            if (!trimmed.startsWith("wss://", ignoreCase = true)) return null
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            if (!uri.scheme.equals("wss", ignoreCase = true)) return null
            if (uri.host.isNullOrBlank()) return null
            if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
                return null
            }
            if (uri.port != -1 && uri.port !in 1..65535) return null
            return trimmed
        }
    }
}
