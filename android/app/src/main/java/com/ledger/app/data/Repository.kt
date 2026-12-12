package com.ledger.app.data

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.ledgerDataStore by preferencesDataStore(name = "ledger")

/**
 * Persistence layer — JSON blobs in DataStore, keyed exactly like the web app's
 * localStorage (`ledger-*`), so backups are byte-compatible between platforms.
 */
class Repository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        coerceInputValues = true
        isLenient = true
    }

    data class StoredData(
        val theme: AppTheme? = null,
        val savedTheme: AppTheme? = null,
        val prefs: Prefs? = null,
        val settings: Settings? = null,
        val expenses: List<Expense>? = null,
        val categories: List<Category>? = null,
        val catBudgets: Map<String, Double>? = null,
        val topUps: List<TopUp>? = null,
        val balance: Balance? = null,
        val piggy: Piggy? = null,
        val piggies: List<Piggy>? = null,
        val recurring: List<Rule>? = null,
        /** Keys whose blob exists but could not be decoded — never treat them as absent. */
        val corruptKeys: Set<String> = emptySet(),
    )

    private suspend fun readRaw(key: String): String? {
        val k = stringPreferencesKey(key)
        return context.ledgerDataStore.data.map { it[k] }.first()
    }

    private suspend inline fun <reified T> write(key: String, value: T) {
        // Store null slices as absent, not the JSON literal "null" — otherwise the loader
        // can't tell a null value apart from an unreadable blob and flags a false corruption.
        if (value == null) {
            context.ledgerDataStore.edit { it.remove(stringPreferencesKey(key)) }
            return
        }
        val k = stringPreferencesKey(key)
        context.ledgerDataStore.edit { it[k] = json.encodeToString(value) }
    }

    private suspend fun remove(key: String) {
        val k = stringPreferencesKey(key)
        context.ledgerDataStore.edit { it.remove(k) }
    }

    suspend fun load(): StoredData {
        val corrupt = mutableSetOf<String>()

        /** Decode a present blob; distinguish "missing" (null) from "corrupt". */
        suspend fun <T> read(key: String, decode: (String) -> T?): T? {
            val raw = readRaw(key) ?: return null
            // A nullable slice persisted as the JSON literal "null" (older builds) is absent.
            if (raw == "null" || raw.isBlank()) return null
            val t = runCatching { decode(raw) }
                .onFailure { Log.w(TAG, "Couldn't decode $key — keeping raw value", it) }
                .getOrNull()
            if (t == null) corrupt.add(key)
            return t
        }

        val piggiesList: List<Piggy>? = read("ledger-piggies") { json.decodeFromString(it) }
        val oldPiggy: Piggy? = read("ledger-piggy") { json.decodeFromString(it) }
        /* A stored `[]` decodes to a NON-null empty list, so it slips past the `?:` below and
           leaves consumers calling .first() on nothing (crashing at startup). There is always at
           least one piggy, so an empty list is normalised back to the default. */
        val resolvedPiggies =
            (piggiesList ?: oldPiggy?.let { listOf(it) } ?: listOf(Piggy())).ifEmpty { listOf(Piggy()) }
        return StoredData(
            theme = read("ledger-theme") { json.decodeFromString(it) },
            savedTheme = read("ledger-theme-saved") { json.decodeFromString(it) },
            prefs = read("ledger-prefs") { json.decodeFromString(it) },
            settings = read("ledger-settings") { json.decodeFromString(it) },
            expenses = read("ledger-expenses") { json.decodeFromString(it) },
            categories = read("ledger-cats") { json.decodeFromString(it) },
            catBudgets = read("ledger-catbudgets") { json.decodeFromString(it) },
            topUps = read("ledger-topups") { json.decodeFromString(it) },
            balance = read("ledger-balance") { json.decodeFromString(it) },
            piggy = resolvedPiggies.firstOrNull(),
            piggies = resolvedPiggies,
            recurring = read("ledger-recurring") { json.decodeFromString(it) },
            corruptKeys = corrupt,
        )
    }

    suspend fun saveTheme(v: AppTheme) = write("ledger-theme", v)
    suspend fun saveSavedTheme(v: AppTheme?) = write("ledger-theme-saved", v)
    suspend fun savePrefs(v: Prefs) = write("ledger-prefs", v)
    suspend fun saveSettings(v: Settings?) = write("ledger-settings", v)
    suspend fun saveExpenses(v: List<Expense>) = write("ledger-expenses", v)
    suspend fun saveCategories(v: List<Category>) = write("ledger-cats", v)
    suspend fun saveCatBudgets(v: Map<String, Double>) = write("ledger-catbudgets", v)
    suspend fun saveTopUps(v: List<TopUp>) = write("ledger-topups", v)
    suspend fun saveBalance(v: Balance) = write("ledger-balance", v)
    suspend fun savePiggies(v: List<Piggy>) {
        write("ledger-piggies", v)
        v.firstOrNull()?.let { write("ledger-piggy", it) }
    }

    suspend fun savePiggy(v: Piggy) = savePiggies(listOf(v))
    suspend fun saveRecurring(v: List<Rule>) = write("ledger-recurring", v)

    val appContext: Context get() = context

    /* ─── Payment capture (device-only, never synced) ─── */

    private fun decodePrefs(raw: String?): Prefs? =
        raw?.let { runCatching { json.decodeFromString<Prefs>(it) }.getOrNull() }

    /** The saved prefs, read again only when they change (for the capture service). */
    fun prefsFlow(): Flow<Prefs?> = rawFlow("ledger-prefs").map { decodePrefs(it) }.flowOn(Dispatchers.Default)

    private inline fun <reified T> decodeList(raw: String?): List<T> =
        raw?.let { runCatching { json.decodeFromString<List<T>>(it) }.getOrNull() } ?: emptyList()

    /* Every write to the store re-emits it, so each list is decoded only when its own key changed,
       and off the main thread. */
    private fun rawFlow(key: String): Flow<String?> =
        context.ledgerDataStore.data.map { it[stringPreferencesKey(key)] }.distinctUntilChanged()

    fun capturedFlow(): Flow<List<Captured>> =
        rawFlow(K_CAPTURED).map { decodeList<Captured>(it) }.flowOn(Dispatchers.Default)

    fun captureLogFlow(): Flow<List<CaptureLogItem>> =
        rawFlow(K_CAPTURE_LOG).map { decodeList<CaptureLogItem>(it) }.flowOn(Dispatchers.Default)

    /**
     * Records one notification from a watched app in a single atomic edit. [dedupeKey] guards
     * against apps that post the same alert again: an identical one within ten minutes is ignored.
     */
    suspend fun recordCapture(dedupeKey: String, log: CaptureLogItem, payment: Captured?) {
        val now = System.currentTimeMillis()
        context.ledgerDataStore.edit { prefs ->
            val seenK = stringPreferencesKey(K_CAPTURE_SEEN)
            val seen = (prefs[seenK]?.let { runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }
                ?: emptyMap()).filterValues { now - it < DEDUPE_MS }
            if (dedupeKey in seen) return@edit
            prefs[seenK] = json.encodeToString(seen + (dedupeKey to now))
            val logK = stringPreferencesKey(K_CAPTURE_LOG)
            prefs[logK] = json.encodeToString((listOf(log) + decodeList<CaptureLogItem>(prefs[logK])).take(20))
            if (payment != null) addTo(prefs, listOf(payment))
        }
    }

    /** Puts payments on the pending list (an Undo, or an alert just taught). */
    suspend fun addCaptured(items: List<Captured>) {
        context.ledgerDataStore.edit { addTo(it, items) }
    }

    private fun addTo(prefs: MutablePreferences, items: List<Captured>) {
        val capK = stringPreferencesKey(K_CAPTURED)
        val ids = items.map { it.id }.toSet()
        prefs[capK] = json.encodeToString((decodeList<Captured>(prefs[capK]).filter { it.id !in ids } + items).takeLast(50))
    }

    suspend fun removeCaptured(ids: Set<String>) {
        context.ledgerDataStore.edit { prefs ->
            val capK = stringPreferencesKey(K_CAPTURED)
            prefs[capK] = json.encodeToString(decodeList<Captured>(prefs[capK]).filter { it.id !in ids })
        }
    }

    /** Saves [expenses] and takes [ids] off the pending list in one edit. */
    suspend fun saveExpensesTakingCaptured(expenses: List<Expense>, ids: Set<String>) {
        context.ledgerDataStore.edit { prefs ->
            prefs[stringPreferencesKey("ledger-expenses")] = json.encodeToString(expenses)
            val capK = stringPreferencesKey(K_CAPTURED)
            prefs[capK] = json.encodeToString(decodeList<Captured>(prefs[capK]).filter { it.id !in ids })
        }
    }

    suspend fun clearCaptureLog() = remove(K_CAPTURE_LOG)

    suspend fun updateCaptureLog(f: (List<CaptureLogItem>) -> List<CaptureLogItem>) {
        context.ledgerDataStore.edit { prefs ->
            val logK = stringPreferencesKey(K_CAPTURE_LOG)
            prefs[logK] = json.encodeToString(f(decodeList<CaptureLogItem>(prefs[logK])))
        }
    }

    suspend fun getLastSync(uid: String): Long {
        val k = stringPreferencesKey("ledger-synclast2")
        var result = 0L
        context.ledgerDataStore.edit { prefs ->
            val map = prefs[k]?.let { runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }
                ?: emptyMap()
            result = map[uid] ?: 0L
            if (result > System.currentTimeMillis() + 60000L) {
                prefs[k] = json.encodeToString(map.toMutableMap().apply { remove(uid) })
                result = 0L
            }
        }
        return result
    }

    suspend fun setLastSync(uid: String, t: Long) {
        val k = stringPreferencesKey("ledger-synclast2")
        context.ledgerDataStore.edit { prefs ->
            val map = prefs[k]?.let { runCatching { json.decodeFromString<Map<String, Long>>(it) }.getOrNull() }
                ?: emptyMap()
            prefs[k] = json.encodeToString(map.toMutableMap().apply { put(uid, t) })
        }
    }

    suspend fun getBudgetAlerts(): BudgetAlertState =
        readRaw("ledger-budgetalerts")?.let {
            runCatching { json.decodeFromString<BudgetAlertState>(it) }.getOrNull()
        } ?: BudgetAlertState()

    suspend fun saveBudgetAlerts(v: BudgetAlertState) = write("ledger-budgetalerts", v)

    suspend fun clearAll() {
        listOf(
            "ledger-theme", "ledger-theme-saved", "ledger-prefs", "ledger-settings",
            "ledger-expenses", "ledger-cats", "ledger-catbudgets", "ledger-topups",
            "ledger-balance", "ledger-piggy", "ledger-piggies", "ledger-recurring",
            "ledger-budgetalerts", K_CAPTURED, K_CAPTURE_LOG, K_CAPTURE_SEEN,
        ).forEach { remove(it) }
    }

    private companion object {
        const val TAG = "Repository"
        const val K_CAPTURED = "ledger-captured"
        const val K_CAPTURE_LOG = "ledger-capturelog"
        const val K_CAPTURE_SEEN = "ledger-captureseen"
        const val DEDUPE_MS = 10 * 60 * 1000L
    }
}
