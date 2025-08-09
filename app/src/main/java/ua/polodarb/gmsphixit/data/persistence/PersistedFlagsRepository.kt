package ua.polodarb.gmsphixit.data.persistence

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/**
 * Stores user-modified flags so they can be re-applied periodically.  
 * Data is stored as JSON inside `SharedPreferences` – no extra DB dependency.
 */
object PersistedFlagsRepository {

    private const val PREF_NAME = "persisted_flags"
    private const val KEY_FLAGS = "flags_json"

    @Serializable
    data class FlagEntry(val packageName: String, val flagName: String, val value: Boolean)

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /**
     * Save (or update) a flag entry.
     */
    fun saveFlag(ctx: Context, packageName: String, flagName: String, value: Boolean) {
        val list = loadAll(ctx).toMutableList().apply {
            removeAll { it.packageName == packageName && it.flagName == flagName }
            add(FlagEntry(packageName, flagName, value))
        }
        prefs(ctx).edit().putString(KEY_FLAGS, Json.encodeToString(list)).apply()
    }

    /**
     * Returns all persisted flag entries.
     */
    fun loadAll(ctx: Context): List<FlagEntry> {
        val json = prefs(ctx).getString(KEY_FLAGS, null) ?: return emptyList()
        return runCatching { Json.decodeFromString<List<FlagEntry>>(json) }.getOrElse { emptyList() }
    }
}