package com.mc02.balance.keymap

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Persists custom gamepad keymap profiles and active selection in [SharedPreferences]
 * (`mc02_keymaps_v3`) alongside the 5 immutable built-in [TeamKeymapPresets].
 */
class KeymapRepository(context: Context) {

    private val prefs: SharedPreferences =
        (context.applicationContext ?: context).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val lock = Any()
    private val idCounter = AtomicInteger(0)

    private val customProfiles = mutableListOf<GamepadProfile>()

    private val _profiles = MutableStateFlow<List<GamepadProfile>>(TeamKeymapPresets.ALL)
    val profiles: StateFlow<List<GamepadProfile>> = _profiles.asStateFlow()

    private val _activeProfile = MutableStateFlow(TeamKeymapPresets.MC02_DEFAULT)
    val activeProfile: StateFlow<GamepadProfile> = _activeProfile.asStateFlow()

    init {
        loadFromPrefs()
    }

    fun selectProfile(id: String): GamepadProfile? = synchronized(lock) {
        val target = _profiles.value.firstOrNull { it.id == id } ?: return null
        _activeProfile.value = target
        prefs.edit().putString(KEY_ACTIVE_ID, target.id).apply()
        target
    }

    fun cloneAsCustom(sourceId: String, newName: String): GamepadProfile = synchronized(lock) {
        val source = _profiles.value.firstOrNull { it.id == sourceId } ?: TeamKeymapPresets.MC02_DEFAULT
        val resolvedName = newName.trim().ifEmpty { "${source.name} 副本" }
        val custom = source.copy(
            id = generateCustomId(),
            name = resolvedName,
            presetId = GamepadProfile.PRESET_CUSTOM,
            teamTag = "CUSTOM",
            description = "基于「${source.name}」克隆的自定义映射",
            isBuiltIn = false,
            persistToFlash = true
        )
        customProfiles += custom
        publishAndPersistLocked()
        custom
    }

    fun saveCustomProfile(profile: GamepadProfile): GamepadProfile = synchronized(lock) {
        val sanitizedId = if (TeamKeymapPresets.byId(profile.id) != null || profile.id.isBlank()) {
            generateCustomId()
        } else {
            profile.id
        }
        val normalized = profile.copy(
            id = sanitizedId,
            presetId = GamepadProfile.PRESET_CUSTOM,
            isBuiltIn = false,
            axes = List(RobotAxis.COUNT) { idx ->
                (profile.axes.getOrNull(idx)
                    ?: AxisBinding(PhysicalAxisSource.NONE, false, 0, 0, 0)).normalized()
            },
            actionMasks = List(RobotAction.COUNT) { idx ->
                (profile.actionMasks.getOrNull(idx) ?: 0) and 0xFFFF
            }
        )
        val existingIdx = customProfiles.indexOfFirst { it.id == normalized.id }
        if (existingIdx >= 0) {
            customProfiles[existingIdx] = normalized
        } else {
            customProfiles += normalized
        }
        if (_activeProfile.value.id == normalized.id) {
            _activeProfile.value = normalized
        }
        publishAndPersistLocked()
        normalized
    }

    fun deleteCustomProfile(id: String): Boolean = synchronized(lock) {
        if (TeamKeymapPresets.byId(id) != null) return false
        val removed = customProfiles.removeAll { it.id == id }
        if (!removed) return false

        if (_activeProfile.value.id == id) {
            _activeProfile.value = TeamKeymapPresets.MC02_DEFAULT
            prefs.edit().putString(KEY_ACTIVE_ID, TeamKeymapPresets.MC02_DEFAULT.id).apply()
        }
        publishAndPersistLocked()
        return true
    }

    fun resetCustomFromPreset(customId: String, presetId: Int): GamepadProfile? = synchronized(lock) {
        val idx = customProfiles.indexOfFirst { it.id == customId }
        if (idx < 0) return null
        val base = TeamKeymapPresets.byPresetId(presetId)
        val existing = customProfiles[idx]
        val reset = existing.copy(
            presetId = GamepadProfile.PRESET_CUSTOM,
            isBuiltIn = false,
            deadmanLatchMode = base.deadmanLatchMode,
            axes = base.axes,
            actionMasks = base.actionMasks
        )
        customProfiles[idx] = reset
        if (_activeProfile.value.id == reset.id) {
            _activeProfile.value = reset
        }
        publishAndPersistLocked()
        reset
    }

    fun exportProfileJson(id: String): String? = synchronized(lock) {
        val profile = _profiles.value.firstOrNull { it.id == id } ?: return null
        GamepadProfile.toJson(profile)
    }

    fun importProfileJson(json: String): Result<GamepadProfile> = runCatching {
        val parsed = GamepadProfile.fromJson(json)
        synchronized(lock) {
            val targetId = if (TeamKeymapPresets.byId(parsed.id) != null || parsed.id.isBlank()) {
                generateCustomId()
            } else {
                parsed.id
            }
            val imported = parsed.copy(
                id = targetId,
                presetId = GamepadProfile.PRESET_CUSTOM,
                isBuiltIn = false
            )
            saveCustomProfile(imported)
        }
    }

    fun matchOrImportWireFrame(wireBytes: ByteArray): GamepadProfile? = synchronized(lock) {
        val allNow = _profiles.value
        val decoded = GamepadProfile.fromWireFrame(wireBytes, allNow) ?: return null
        val matched = allNow.firstOrNull { it.id == decoded.id }
        if (matched != null) {
            _activeProfile.value = matched
            prefs.edit().putString(KEY_ACTIVE_ID, matched.id).apply()
            return matched
        }
        // Unknown wire profile not matching any built-in or saved custom profile: persist as custom
        val uniqueId = if (allNow.any { it.id == decoded.id }) generateCustomId() else decoded.id
        val imported = decoded.copy(
            id = uniqueId,
            presetId = GamepadProfile.PRESET_CUSTOM,
            isBuiltIn = false
        )
        customProfiles += imported
        _activeProfile.value = imported
        publishAndPersistLocked()
        prefs.edit().putString(KEY_ACTIVE_ID, imported.id).apply()
        imported
    }

    private fun loadFromPrefs() = synchronized(lock) {
        val rawCustom = prefs.getString(KEY_CUSTOM_PROFILES, null)
        customProfiles.clear()
        if (!rawCustom.isNullOrBlank()) {
            runCatching { GamepadProfile.fromJsonList(rawCustom) }
                .getOrNull()
                ?.forEach { profile ->
                    if (TeamKeymapPresets.byId(profile.id) == null) {
                        customProfiles += profile.copy(
                            presetId = GamepadProfile.PRESET_CUSTOM,
                            isBuiltIn = false
                        )
                    }
                }
        }
        val combined = TeamKeymapPresets.ALL + customProfiles
        _profiles.value = combined

        val savedActiveId = prefs.getString(KEY_ACTIVE_ID, null)
        _activeProfile.value = combined.firstOrNull { it.id == savedActiveId }
            ?: TeamKeymapPresets.MC02_DEFAULT
    }

    private fun publishAndPersistLocked() {
        val combined = TeamKeymapPresets.ALL + customProfiles
        _profiles.value = combined
        prefs.edit()
            .putString(KEY_CUSTOM_PROFILES, GamepadProfile.toJsonList(customProfiles))
            .putString(KEY_ACTIVE_ID, _activeProfile.value.id)
            .apply()
    }

    private fun generateCustomId(): String {
        val seq = idCounter.incrementAndGet()
        return "custom_${System.currentTimeMillis()}_$seq"
    }

    companion object {
        const val PREFS_NAME = "mc02_keymaps_v3"
        private const val KEY_CUSTOM_PROFILES = "custom_profiles_json"
        private const val KEY_ACTIVE_ID = "active_profile_id"
    }
}
