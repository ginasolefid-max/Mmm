package com.example.freezer

import android.content.Context
import org.json.JSONObject

class FreezeStorage(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    fun saveFrozenApp(packageName: String, label: String) {
        synchronized(lock) {
            val map = readMap(KEY_FROZEN_APPS).toMutableMap()
            map[packageName] = label
            writeMap(KEY_FROZEN_APPS, map)
        }
    }

    fun removeFrozenApp(packageName: String) {
        synchronized(lock) {
            val map = readMap(KEY_FROZEN_APPS).toMutableMap()
            if (map.remove(packageName) != null) {
                writeMap(KEY_FROZEN_APPS, map)
            }
        }
    }

    fun getFrozenApps(): Map<String, String> {
        synchronized(lock) {
            return readMap(KEY_FROZEN_APPS)
        }
    }

    fun clearFrozenApps() {
        synchronized(lock) {
            prefs.edit().remove(KEY_FROZEN_APPS).apply()
        }
    }

    fun addToFreezeList(items: Map<String, String>) {
        synchronized(lock) {
            val map = readMap(KEY_FREEZE_LIST).toMutableMap()
            map.putAll(items)
            writeMap(KEY_FREEZE_LIST, map)
        }
    }

    fun removeFromFreezeList(packages: Collection<String>) {
        synchronized(lock) {
            val map = readMap(KEY_FREEZE_LIST).toMutableMap()
            var changed = false
            for (pkg in packages) {
                if (map.remove(pkg) != null) {
                    changed = true
                }
            }
            if (changed) {
                writeMap(KEY_FREEZE_LIST, map)
            }
        }
    }

    fun getFreezeList(): Map<String, String> {
        synchronized(lock) {
            return readMap(KEY_FREEZE_LIST)
        }
    }

    private fun readMap(key: String): Map<String, String> {
        val raw = prefs.getString(key, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            val result = LinkedHashMap<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val pkg = keys.next()
                result[pkg] = json.optString(pkg, pkg)
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun writeMap(key: String, map: Map<String, String>) {
        val json = JSONObject()
        for ((pkg, label) in map) {
            json.put(pkg, label)
        }
        prefs.edit().putString(key, json.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "app_freezer_storage"
        private const val KEY_FROZEN_APPS = "frozen_apps_json"
        private const val KEY_FREEZE_LIST = "freeze_list_json"
    }
}
