package de.familienwecker.famwake.data

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import com.russhwolf.settings.ObservableSettings
import com.russhwolf.settings.SettingsListener
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class DataStoreObservableSettings(
    private val dataStore: DataStore<Preferences>,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
) : ObservableSettings, FlushableSettings {

    private val cache = ConcurrentHashMap<String, Any>()
    private val listeners = ConcurrentHashMap<String, CopyOnWriteArrayList<Pair<Class<*>, (Any?) -> Unit>>>()
    private val writeMutex = Mutex()
    private val pendingWrites = ConcurrentHashMap<String, Int>()
    private val pendingClears = java.util.concurrent.atomic.AtomicInteger(0)

    init {
        // Synchroner Initial-Load in den Memory-Cache:
        // Stellt sicher, dass synchron initialisierende Klassen (wie AppSettingsImpl)
        // sofort die gespeicherten Werte vorfinden und keine falschen Defaults lesen.
        try {
            runBlocking(Dispatchers.IO) {
                val prefs = dataStore.data.first()
                prefs.asMap().forEach { (key, value) ->
                    cache[key.name] = value
                }
            }
        } catch (e: Exception) {
            if (FirebaseRepository.debugLogging) Log.e("DataStoreSettings", "Initialer DataStore-Load fehlgeschlagen: ${e.message}", e)
        }

        // Asynchrones Beobachten von Hintergrund-Änderungen (Initial-Zustand bereits via runBlocking im Cache)
        scope.launch {
            try {
                dataStore.data.drop(1).collect { prefs ->
                    if (pendingClears.get() > 0) return@collect
                    val newKeys = prefs.asMap().mapKeys { it.key.name }

                    // Aktualisiere Cache und benachrichtige Listener bei geänderten Werten
                    val allKeys = cache.keys + newKeys.keys
                    for (keyName in allKeys) {
                        if (pendingWrites.containsKey(keyName)) continue
                        val oldValue = cache[keyName]
                        val newValue = newKeys[keyName]
                        if (oldValue != newValue) {
                            if (newValue == null) {
                                cache.remove(keyName)
                            } else {
                                cache[keyName] = newValue
                            }
                            notifyListeners(keyName, newValue)
                        }
                    }
                }
            } catch (e: Exception) {
                if (FirebaseRepository.debugLogging) Log.e("DataStoreSettings", "Fehler beim Laden/Beobachten von DataStore: ${e.message}", e)
            }
        }
    }

    private fun notifyListeners(key: String, value: Any?) {
        listeners[key]?.forEach { (_, callback) ->
            try {
                callback(value)
            } catch (e: Exception) {
                if (FirebaseRepository.debugLogging) Log.w("DataStoreSettings", "Fehler im Listener für $key: ${e.message}")
            }
        }
    }

    override suspend fun flush() {
        writeMutex.withLock {
            // Garantiert, dass alle vorherigen edit-Blöcke auf den DataStore geschrieben wurden
        }
    }

    override val keys: Set<String> get() = cache.keys
    override val size: Int get() = cache.size

    override fun clear() {
        cache.clear()
        listeners.forEach { (_, list) ->
            list.forEach { (_, callback) -> callback(null) }
        }
        pendingClears.incrementAndGet()
        scope.launch {
            try {
                writeMutex.withLock {
                    dataStore.edit { it.clear() }
                }
            } catch (e: Exception) {
                if (FirebaseRepository.debugLogging) Log.e("DataStoreSettings", "Fehler beim Löschen des DataStores: ${e.message}", e)
            } finally {
                pendingClears.decrementAndGet()
            }
        }
    }

    override fun hasKey(key: String): Boolean = cache.containsKey(key)

    override fun remove(key: String) {
        cache.remove(key)
        notifyListeners(key, null)
        pendingWrites.compute(key) { _, count -> (count ?: 0) + 1 }
        scope.launch {
            try {
                writeMutex.withLock {
                    dataStore.edit { prefs ->
                        val prefKey = prefs.asMap().keys.find { it.name == key }
                        if (prefKey != null) {
                            prefs.remove(prefKey)
                        }
                    }
                }
            } catch (e: Exception) {
                if (FirebaseRepository.debugLogging) Log.e("DataStoreSettings", "Fehler beim Entfernen von $key: ${e.message}", e)
            } finally {
                pendingWrites.compute(key) { _, count ->
                    val current = count ?: 1
                    if (current <= 1) null else current - 1
                }
            }
        }
    }

    // Generic non-blocking put helper
    private fun <T : Any> putValue(keyName: String, value: T, prefKey: Preferences.Key<T>) {
        cache[keyName] = value
        notifyListeners(keyName, value)
        pendingWrites.compute(keyName) { _, count -> (count ?: 0) + 1 }
        scope.launch {
            try {
                writeMutex.withLock {
                    dataStore.edit { prefs ->
                        prefs[prefKey] = value
                    }
                }
            } catch (e: Exception) {
                if (FirebaseRepository.debugLogging) Log.e("DataStoreSettings", "Fehler beim Speichern von $keyName: ${e.message}", e)
            } finally {
                pendingWrites.compute(keyName) { _, count ->
                    val current = count ?: 1
                    if (current <= 1) null else current - 1
                }
            }
        }
    }

    // Custom helper to get value or default
    @Suppress("UNCHECKED_CAST")
    private fun <T> getValue(key: String, defaultValue: T): T {
        return (cache[key] as? T) ?: defaultValue
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> getValueOrNull(key: String): T? {
        return cache[key] as? T
    }

    override fun putBoolean(key: String, value: Boolean) = putValue(key, value, booleanPreferencesKey(key))
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = getValue(key, defaultValue)
    override fun getBooleanOrNull(key: String): Boolean? = getValueOrNull(key)

    override fun putDouble(key: String, value: Double) = putValue(key, value, doublePreferencesKey(key))
    override fun getDouble(key: String, defaultValue: Double): Double = getValue(key, defaultValue)
    override fun getDoubleOrNull(key: String): Double? = getValueOrNull(key)

    override fun putFloat(key: String, value: Float) = putValue(key, value, floatPreferencesKey(key))
    override fun getFloat(key: String, defaultValue: Float): Float = getValue(key, defaultValue)
    override fun getFloatOrNull(key: String): Float? = getValueOrNull(key)

    override fun putInt(key: String, value: Int) = putValue(key, value, intPreferencesKey(key))
    override fun getInt(key: String, defaultValue: Int): Int = getValue(key, defaultValue)
    override fun getIntOrNull(key: String): Int? = getValueOrNull(key)

    override fun putLong(key: String, value: Long) = putValue(key, value, longPreferencesKey(key))
    override fun getLong(key: String, defaultValue: Long): Long = getValue(key, defaultValue)
    override fun getLongOrNull(key: String): Long? = getValueOrNull(key)

    override fun putString(key: String, value: String) = putValue(key, value, stringPreferencesKey(key))
    override fun getString(key: String, defaultValue: String): String = getValue(key, defaultValue)
    override fun getStringOrNull(key: String): String? = getValueOrNull(key)

    private fun addGenericListener(key: String, type: Class<*>, callback: (Any?) -> Unit): SettingsListener {
        val list = listeners.getOrPut(key) { CopyOnWriteArrayList() }
        val pair = type to callback
        list.add(pair)
        return object : SettingsListener {
            override fun deactivate() {
                listeners[key]?.remove(pair)
            }
        }
    }

    override fun addBooleanListener(key: String, defaultValue: Boolean, callback: (Boolean) -> Unit): SettingsListener {
        return addGenericListener(key, Boolean::class.java) { callback(it as? Boolean ?: defaultValue) }
    }

    override fun addBooleanOrNullListener(key: String, callback: (Boolean?) -> Unit): SettingsListener {
        return addGenericListener(key, Boolean::class.java) { callback(it as? Boolean) }
    }

    override fun addDoubleListener(key: String, defaultValue: Double, callback: (Double) -> Unit): SettingsListener {
        return addGenericListener(key, Double::class.java) { callback(it as? Double ?: defaultValue) }
    }

    override fun addDoubleOrNullListener(key: String, callback: (Double?) -> Unit): SettingsListener {
        return addGenericListener(key, Double::class.java) { callback(it as? Double) }
    }

    override fun addFloatListener(key: String, defaultValue: Float, callback: (Float) -> Unit): SettingsListener {
        return addGenericListener(key, Float::class.java) { callback(it as? Float ?: defaultValue) }
    }

    override fun addFloatOrNullListener(key: String, callback: (Float?) -> Unit): SettingsListener {
        return addGenericListener(key, Float::class.java) { callback(it as? Float) }
    }

    override fun addIntListener(key: String, defaultValue: Int, callback: (Int) -> Unit): SettingsListener {
        return addGenericListener(key, Int::class.java) { callback(it as? Int ?: defaultValue) }
    }

    override fun addIntOrNullListener(key: String, callback: (Int?) -> Unit): SettingsListener {
        return addGenericListener(key, Int::class.java) { callback(it as? Int) }
    }

    override fun addLongListener(key: String, defaultValue: Long, callback: (Long) -> Unit): SettingsListener {
        return addGenericListener(key, Long::class.java) { callback(it as? Long ?: defaultValue) }
    }

    override fun addLongOrNullListener(key: String, callback: (Long?) -> Unit): SettingsListener {
        return addGenericListener(key, Long::class.java) { callback(it as? Long) }
    }

    override fun addStringListener(key: String, defaultValue: String, callback: (String) -> Unit): SettingsListener {
        return addGenericListener(key, String::class.java) { callback(it as? String ?: defaultValue) }
    }

    override fun addStringOrNullListener(key: String, callback: (String?) -> Unit): SettingsListener {
        return addGenericListener(key, String::class.java) { callback(it as? String) }
    }
}
