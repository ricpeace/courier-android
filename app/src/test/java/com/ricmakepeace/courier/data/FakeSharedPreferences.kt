package com.ricmakepeace.courier.data

import android.content.SharedPreferences

/** In-memory SharedPreferences for JVM tests. Changes apply at once, like the real apply() in-process. */
class FakeSharedPreferences : SharedPreferences {
    private val values = HashMap<String, Any?>()

    @Synchronized override fun getAll(): Map<String, *> = HashMap(values)
    @Synchronized override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
    @Suppress("UNCHECKED_CAST")
    @Synchronized override fun getStringSet(key: String, defValues: Set<String>?) =
        (values[key] as Set<String>?)?.toMutableSet() ?: defValues?.toMutableSet()
    @Synchronized override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue
    @Synchronized override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue
    @Synchronized override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue
    @Synchronized override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue
    @Synchronized override fun contains(key: String) = key in values
    override fun edit(): SharedPreferences.Editor = Editor()
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    private inner class Editor : SharedPreferences.Editor {
        private val changes = HashMap<String, Any?>()
        private val removals = HashSet<String>()
        private var clear = false

        override fun putString(key: String, value: String?) = apply { changes[key] = value }
        override fun putStringSet(key: String, values: Set<String>?) = apply { changes[key] = values?.toSet() }
        override fun putInt(key: String, value: Int) = apply { changes[key] = value }
        override fun putLong(key: String, value: Long) = apply { changes[key] = value }
        override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
        override fun remove(key: String) = apply { removals += key }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            synchronized(this@FakeSharedPreferences) {
                if (clear) values.clear()
                removals.forEach(values::remove)
                changes.forEach { (k, v) -> if (v == null) values.remove(k) else values[k] = v }
            }
        }
    }
}
