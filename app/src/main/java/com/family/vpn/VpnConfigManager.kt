package com.family.vpn

import android.content.Context
import androidx.core.content.edit
import com.wireguard.config.Config
import java.io.BufferedReader
import java.io.StringReader

enum class SelectedServerSource {
    SMART_AUTO,
    STEALTH_SERVER,
    FREE_SERVER,
    WIREGUARD
}

data class VpnProfile(
    val name: String,
    val configText: String,
    val isBuiltIn: Boolean,
)

class VpnConfigManager(private val context: Context) {
    private val prefs = context.getSharedPreferences("family_vpn_prefs", Context.MODE_PRIVATE)

    fun getProfiles(): List<VpnProfile> {
        val profiles = mutableListOf<VpnProfile>()

        val assetFiles = runCatching { context.assets.list(ASSETS_DIR).orEmpty().toList() }
            .getOrDefault(emptyList())
            .filter { it.endsWith(".conf", ignoreCase = true) }
            .sorted()

        for (fileName in assetFiles) {
            val text = runCatching {
                context.assets.open("$ASSETS_DIR/$fileName")
                    .bufferedReader()
                    .use { it.readText() }
            }.getOrNull().orEmpty()
            if (text.isNotBlank()) {
                profiles.add(
                    VpnProfile(
                        name = fileName.removeSuffix(".conf"),
                        configText = text.trim(),
                        isBuiltIn = true
                    )
                )
            }
        }

        val customText = prefs.getString(KEY_CUSTOM_CONFIG, null)?.takeIf { it.isNotBlank() }
        if (customText != null) {
            val customName = prefs.getString(KEY_CUSTOM_NAME, "Custom Config") ?: "Custom Config"
            profiles.add(
                VpnProfile(
                    name = customName,
                    configText = customText,
                    isBuiltIn = false
                )
            )
        }

        return profiles
    }

    fun getSelectedProfileName(): String? {
        val profiles = getProfiles()
        val saved = prefs.getString(KEY_SELECTED_PROFILE, null)
        return if (saved != null && profiles.any { it.name == saved }) {
            saved
        } else {
            profiles.firstOrNull()?.name
        }
    }

    fun setSelectedProfileName(name: String) {
        prefs.edit {
            putString(KEY_SELECTED_PROFILE, name)
            putString(KEY_SELECTED_SOURCE, SelectedServerSource.WIREGUARD.name)
        }
    }

    fun getSelectedConfigText(): String? {
        val selected = getSelectedProfileName() ?: return null
        return getProfiles().firstOrNull { it.name == selected }?.configText
    }

    fun saveCustomConfig(name: String, configText: String) {
        prefs.edit {
            putString(KEY_CUSTOM_NAME, name)
            putString(KEY_CUSTOM_CONFIG, configText.trim())
            putString(KEY_SELECTED_PROFILE, name)
            putString(KEY_SELECTED_SOURCE, SelectedServerSource.WIREGUARD.name)
        }
    }

    fun getSelectedStealthServerId(): String? {
        return prefs.getString(KEY_SELECTED_STEALTH_SERVER_ID, null)
    }

    fun setSelectedStealthServerId(serverId: String) {
        prefs.edit {
            putString(KEY_SELECTED_STEALTH_SERVER_ID, serverId)
            putString(KEY_SELECTED_SOURCE, SelectedServerSource.STEALTH_SERVER.name)
        }
    }

    fun getSelectedFreeServerId(): String? {
        return prefs.getString(KEY_SELECTED_FREE_SERVER_ID, null)
    }

    fun setSelectedFreeServerId(serverId: String) {
        prefs.edit {
            putString(KEY_SELECTED_FREE_SERVER_ID, serverId)
            putString(KEY_SELECTED_SOURCE, SelectedServerSource.FREE_SERVER.name)
        }
    }

    fun setSmartAutoSelected() {
        prefs.edit {
            putString(KEY_SELECTED_SOURCE, SelectedServerSource.SMART_AUTO.name)
        }
    }

    fun getSelectedSource(): SelectedServerSource {
        val raw = prefs.getString(KEY_SELECTED_SOURCE, null)
        if (raw != null) {
            return runCatching { SelectedServerSource.valueOf(raw) }
                .getOrDefault(SelectedServerSource.SMART_AUTO)
        }
        return if (getProfiles().isNotEmpty()) {
            SelectedServerSource.WIREGUARD
        } else {
            SelectedServerSource.SMART_AUTO
        }
    }

    fun shouldShowStartGuide(): Boolean {
        return !prefs.getBoolean(KEY_HIDE_START_GUIDE, false)
    }

    fun setHideStartGuide(hide: Boolean) {
        prefs.edit {
            putBoolean(KEY_HIDE_START_GUIDE, hide)
        }
    }

    fun parseConfig(configText: String): Config {
        return Config.parse(BufferedReader(StringReader(configText)))
    }

    companion object {
        private const val ASSETS_DIR = "configs"
        private const val KEY_CUSTOM_CONFIG = "wireguard_config"
        private const val KEY_CUSTOM_NAME = "wireguard_config_name"
        private const val KEY_SELECTED_PROFILE = "selected_profile"
        private const val KEY_SELECTED_STEALTH_SERVER_ID = "selected_stealth_server_id"
        private const val KEY_SELECTED_FREE_SERVER_ID = "selected_free_server_id"
        private const val KEY_SELECTED_SOURCE = "selected_server_source"
        private const val KEY_HIDE_START_GUIDE = "hide_myanmar_walkthrough_v4"
    }
}
