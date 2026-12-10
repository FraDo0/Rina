package com.proxyapp.util

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.proxyapp.data.ClientDevice
import com.proxyapp.data.GlobalTrafficSettings
import com.proxyapp.data.ProxyConfig
import com.proxyapp.data.ProxyProfile
import com.proxyapp.data.RoutingRule

/**
 * Wrapper over SharedPreferences + Gson for persisting [ProxyConfig],
 * [RoutingRule]s, [ProxyProfile]s, [GlobalTrafficSettings], saved clients, and device aliases.
 */
object Prefs {

    private const val FILE = "proxy_hub_prefs"
    private const val KEY_CONFIG = "config_json"
    private const val KEY_RULES = "rules_json"
    private const val KEY_PROFILES = "profiles_json"
    private const val KEY_ACTIVE_PROFILE = "active_profile_id"
    private const val KEY_ALIASES = "device_aliases_json"
    private const val KEY_GLOBAL_TRAFFIC = "global_traffic_settings_json"
    private const val KEY_SAVED_CLIENTS = "saved_clients_json"
    private const val KEY_CLIENT_ID = "permanent_client_id"

    private val gson = Gson()

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun loadClientId(ctx: Context): String {
        var id = prefs(ctx).getString(KEY_CLIENT_ID, null)
        if (id.isNullOrBlank()) {
            id = java.util.UUID.randomUUID().toString()
            prefs(ctx).edit().putString(KEY_CLIENT_ID, id).apply()
        }
        return id
    }

    // ---- Config ---------------------------------------------------------

    fun loadConfig(ctx: Context): ProxyConfig {
        val json = prefs(ctx).getString(KEY_CONFIG, null) ?: return ProxyConfig()
        return runCatching {
            val cfg = gson.fromJson(json, ProxyConfig::class.java) ?: ProxyConfig()
            val safeTheme = cfg.appThemeMode ?: ProxyConfig.AppThemeMode.ONYX_GOLD
            val safeShaper = cfg.shaperConfig ?: com.proxyapp.data.ShaperConfig()
            cfg.copy(appThemeMode = safeTheme, shaperConfig = safeShaper)
        }.getOrDefault(ProxyConfig())
    }

    fun saveConfig(ctx: Context, config: ProxyConfig) {
        prefs(ctx).edit().putString(KEY_CONFIG, gson.toJson(config)).apply()
    }

    // ---- Global Traffic Settings ----------------------------------------

    fun loadGlobalTrafficSettings(ctx: Context): GlobalTrafficSettings {
        val json = prefs(ctx).getString(KEY_GLOBAL_TRAFFIC, null) ?: return GlobalTrafficSettings()
        return runCatching {
            gson.fromJson(json, GlobalTrafficSettings::class.java) ?: GlobalTrafficSettings()
        }.getOrDefault(GlobalTrafficSettings())
    }

    fun saveGlobalTrafficSettings(ctx: Context, settings: GlobalTrafficSettings) {
        prefs(ctx).edit().putString(KEY_GLOBAL_TRAFFIC, gson.toJson(settings)).apply()
    }

    // ---- Saved Clients & Per-Device Limits ------------------------------

    private val clientType = object : TypeToken<List<ClientDevice>>() {}.type

    fun loadSavedClients(ctx: Context): MutableList<ClientDevice> {
        val json = prefs(ctx).getString(KEY_SAVED_CLIENTS, null) ?: return mutableListOf()
        return runCatching {
            gson.fromJson<List<ClientDevice>>(json, clientType)?.toMutableList() ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    fun saveSavedClients(ctx: Context, clients: List<ClientDevice>) {
        prefs(ctx).edit().putString(KEY_SAVED_CLIENTS, gson.toJson(clients)).apply()
    }

    // ---- Rules ----------------------------------------------------------

    private val ruleType = object : TypeToken<List<RoutingRule>>() {}.type

    fun loadRules(ctx: Context): MutableList<RoutingRule> {
        val json = prefs(ctx).getString(KEY_RULES, null) ?: return mutableListOf()
        return runCatching {
            gson.fromJson<List<RoutingRule>>(json, ruleType)?.toMutableList()
                ?: mutableListOf()
        }.getOrDefault(mutableListOf())
    }

    fun saveRules(ctx: Context, rules: List<RoutingRule>) {
        prefs(ctx).edit().putString(KEY_RULES, gson.toJson(rules)).apply()
    }

    // ---- Profiles -------------------------------------------------------

    private val profileType = object : TypeToken<List<ProxyProfile>>() {}.type

    fun loadProfiles(ctx: Context): MutableList<ProxyProfile> {
        val json = prefs(ctx).getString(KEY_PROFILES, null)
            ?: return ProxyProfile.defaults().toMutableList()
        return runCatching {
            val list = gson.fromJson<List<ProxyProfile>>(json, profileType) ?: emptyList()
            val defaults = ProxyProfile.defaults()
            val existingIds = list.map { it.id }.toSet()
            val missingDefaults = defaults.filterNot { it.id in existingIds }
            val combined = list + missingDefaults
            combined.map { p ->
                val safeConfig = p.config.copy(
                    appThemeMode = p.config.appThemeMode ?: ProxyConfig.AppThemeMode.ONYX_GOLD,
                    shaperConfig = p.config.shaperConfig ?: com.proxyapp.data.ShaperConfig()
                )
                p.copy(config = safeConfig)
            }.toMutableList()
        }.getOrDefault(ProxyProfile.defaults().toMutableList())
    }

    fun saveProfiles(ctx: Context, profiles: List<ProxyProfile>) {
        prefs(ctx).edit().putString(KEY_PROFILES, gson.toJson(profiles)).apply()
    }

    fun activeProfileId(ctx: Context): String =
        prefs(ctx).getString(KEY_ACTIVE_PROFILE, ProxyProfile.PROFILE_NORMAL)
            ?: ProxyProfile.PROFILE_NORMAL

    fun setActiveProfileId(ctx: Context, id: String) {
        prefs(ctx).edit().putString(KEY_ACTIVE_PROFILE, id).apply()
    }

    // ---- Device Aliases (MAC or IP -> Alias) -----------------------------

    private val aliasType = object : TypeToken<Map<String, String>>() {}.type

    fun loadAliases(ctx: Context): MutableMap<String, String> {
        val json = prefs(ctx).getString(KEY_ALIASES, null) ?: return mutableMapOf()
        return runCatching {
            gson.fromJson<Map<String, String>>(json, aliasType)?.toMutableMap() ?: mutableMapOf()
        }.getOrDefault(mutableMapOf())
    }

    fun saveAlias(ctx: Context, identifier: String, alias: String) {
        val map = loadAliases(ctx)
        if (alias.isBlank()) map.remove(identifier)
        else map[identifier] = alias
        prefs(ctx).edit().putString(KEY_ALIASES, gson.toJson(map)).apply()
    }
}
