package com.ledger.app.ui

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.ledger.app.data.AppTheme
import com.ledger.app.data.AuthUser
import com.ledger.app.data.Balance
import com.ledger.app.data.BudgetAlertState
import com.ledger.app.data.Cat
import com.ledger.app.data.Category
import com.ledger.app.data.CaptureLogItem
import com.ledger.app.data.CaptureTemplate
import com.ledger.app.data.Captured
import com.ledger.app.data.DayCell
import com.ledger.app.data.cleanTags
import com.ledger.app.data.Expense
import com.ledger.app.data.FirebaseConfig
import com.ledger.app.data.FirebaseManager
import com.ledger.app.data.FirebaseSyncSerializer
import com.ledger.app.data.FrequentEntry
import com.ledger.app.data.Piggy
import com.ledger.app.data.PiggyMove
import com.ledger.app.data.Prefs
import com.ledger.app.data.Repository
import com.ledger.app.data.Rule
import com.ledger.app.data.Settings
import com.ledger.app.data.spendRules
import com.ledger.app.data.TopUp
import com.ledger.app.data.Travel
import com.ledger.app.util.AmountChoice
import com.ledger.app.util.BillAlloc
import com.ledger.app.util.alertText
import com.ledger.app.util.buildPattern
import com.ledger.app.util.cleanMerchant
import com.ledger.app.util.Fx
import com.ledger.app.data.defaultCategories
import com.ledger.app.data.expCats
import com.ledger.app.data.sanitizeSettings
import com.ledger.app.util.NotificationHelper
import com.ledger.app.util.advanceDate
import com.ledger.app.util.addDays
import com.ledger.app.util.bitmapToReceiptDataUrl
import com.ledger.app.util.dayDiff
import com.ledger.app.util.dayKeyOf
import com.ledger.app.util.daysInMonth
import com.ledger.app.util.firstOfMonthKey
import com.ledger.app.util.fmt
import com.ledger.app.util.groupLabel
import com.ledger.app.util.monthLabel
import com.ledger.app.util.parseDate
import com.ledger.app.util.parseDateOrNull
import com.ledger.app.util.relativeDate
import com.ledger.app.util.splitSpending
import com.ledger.app.util.spreadDates
import com.ledger.app.util.spreadWindowFor
import com.ledger.app.util.todayKey
import com.ledger.app.util.uid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/* ═══════════════════════════════════════════
   STATE
   ═══════════════════════════════════════════ */

data class LedgerState(
    val ready: Boolean = false,
    val theme: AppTheme = DEFAULT_THEME,
    val savedTheme: AppTheme? = null,
    val prefs: Prefs = Prefs(),
    val settings: Settings? = null,
    val expenses: List<Expense> = emptyList(),
    val categories: List<Category> = defaultCategories(),
    val catBudgets: Map<String, Double> = emptyMap(),
    val topUps: List<TopUp> = emptyList(),
    val balance: Balance = Balance(),
    val piggy: Piggy = Piggy(),
    val piggies: List<Piggy> = listOf(Piggy()),
    val activePiggyId: String = "default",
    val recurring: List<Rule> = emptyList(),
    /* derived */
    val cats: List<Cat> = emptyList(),
    val cur: String = "MYR",
    val balancesOn: Boolean = true,
    val heroMode: String = "daily",
    val today: String = "",
    val topUpTotal: Double = 0.0,
    val effectiveMonthlyBudget: Double = 0.0,
    /** Today's allowance: the budget's daily share minus today's slice of spread bills. */
    val dailyBudget: Double = 0.0,
    /** The budget's daily share before any spread bills are set aside. */
    val baseDailyBudget: Double = 0.0,
    /** Today's share of spread bills (already taken out of [dailyBudget]). */
    val reservedToday: Double = 0.0,
    /** Spread-bill shares that fall inside the current period, past and future days alike. */
    val reservedPeriod: Double = 0.0,
    val dayCells: List<DayCell> = emptyList(),
    val elapsedDays: Int = 0,
    val runningBalance: Double = 0.0,
    val todaySpent: Double = 0.0,
    val todayRemaining: Double = 0.0,
    /** "Saved to balance" — only the months the user chose to count (see [bankedByMonth]). */
    val bankedSoFar: Double = 0.0,
    /** Leftover banked per "yyyy-MM" month, newest first; the full set behind [bankedSoFar]. */
    val bankedByMonth: List<Pair<String, Double>> = emptyList(),
    val bankBalance: Double = 0.0,
    val heroLabel: String = "",
    val heroValue: Double = 0.0,
    val piggyPct: Double = 0.0,
    val periodSpent: Double = 0.0,
    val budgetPctFull: Double = 0.0,
    val avgDailySpend: Double = 0.0,
    val daysOver: Int = 0,
    val projectedTotal: Double = 0.0,
    val projectedDelta: Double = 0.0,
    val frequentEntries: List<FrequentEntry> = emptyList(),
    /* travel mode */
    val travel: Travel = Travel(),
    val travelActive: Boolean = false,
    /** Home-units-per-foreign-unit rate, or 0 when unset. */
    val travelRate: Double = 0.0,
    /** Entries logged since the trip started, newest first. */
    val travelList: List<Expense> = emptyList(),
    /** Note/token → category memory learned from the user's own expenses. */
    val catMemory: CatMemory = CatMemory(),
    val authUser: AuthUser? = null,
    val syncError: Boolean = false,
    val syncErrorMsg: String = "",
    val lastSyncedAt: Long = 0L,
    val isFirebaseConfigured: Boolean = FirebaseConfig.isConfigured,
    /** True when a stored blob couldn't be decoded — sync is paused to avoid overwriting it. */
    val dataCorrupt: Boolean = false,
    /** Payments read from bank/wallet notifications, oldest first, waiting to be logged. */
    val captured: List<Captured> = emptyList(),
    /** The last notifications from watched apps, newest first, matched or not. */
    val captureLog: List<CaptureLogItem> = emptyList(),
) {
    val activePiggy: Piggy get() = piggies.find { it.id == activePiggyId } ?: piggies.firstOrNull() ?: Piggy()
}

data class ToastMsg(val id: Long, val msg: String, val type: String, val action: ToastAction? = null)
data class ToastAction(val label: String, val run: () -> Unit)
data class ConfirmReq(val title: String, val msg: String, val onConfirm: () -> Unit, val onCancel: () -> Unit)

/* ─── Breakdown ─── */
data class PieSlice(
    val id: String,
    val label: String,
    val color: String,
    val value: Double,
    val pct: Double,
    val dash: Double,
    val offset: Double
)

data class BreakdownData(
    val txnCount: Int,
    val categoryTotals: Map<String, Double>,
    val maxCategory: Double,
    val biggestInRange: Expense?,
    val totalSpent: Double,
    val rangeDays: Long,
    val rangeBudget: Double,
    val budgetPct: Double,
    val avgPerDay: Double,
    val topCategory: Cat?,
    val rangeLabel: String,
    val pieSlices: List<PieSlice>,
)

/* ─── Trend ─── */
data class TrendDay(val date: String, var total: Double, val byCat: MutableMap<String, Double>)
data class TrendSeries(val id: String, val label: String, val color: String, val value: (TrendDay) -> Double)
data class HeatCell(val date: String, val spent: Double, val level: Int)
data class HeatData(val weeks: Int, val total: Double, val cells: List<HeatCell>)
data class TrendData(
    val days: List<TrendDay>,
    val series: List<TrendSeries>,
    val max: Double,
    val budget: Double,
    val heat: HeatData
)

/* ─── Monthly insights ─── */
data class InsightsData(
    val thisMonth: Double,
    val lastMonth: Double,
    val changePct: Double?,
    val biggestCategoryLabel: String?,
    val biggestCategoryDelta: Double,
    val avgPerDay: Double,
    val daysElapsed: Int,
    val projected: Double,
    val monthlyBudget: Double,
    val bestDay: Pair<String, Double>?,
    val worstDay: Pair<String, Double>?,
)

/* ─── History ─── */
data class HistoryEntry(
    val type: String, // "expense" | "topup" | "piggy"
    val id: String,
    val date: String,
    val amount: Double,
    val note: String,
    val categories: List<String> = emptyList(),
    val category: String? = null,
    val receipt: String? = null,
    val tags: List<String> = emptyList(),
    val currency: String? = null,
    val foreignAmount: Double? = null,
    /** For "piggy" entries: the piggy bank the money moved into or out of. */
    val piggyName: String? = null,
)

data class HistoryGroup(val label: String?, val items: List<HistoryEntry>, val total: Double)
data class HistoryData(
    val entries: List<HistoryEntry>,
    val spentTotal: Double,
    val toppedTotal: Double,
    val activeFilterCount: Int,
    val groups: List<HistoryGroup>,
)

fun entryCats(e: HistoryEntry): List<String> =
    if (e.categories.isNotEmpty()) e.categories else e.category?.let { listOf(it) } ?: emptyList()

fun entryCats(e: Expense): List<String> =
    if (e.categories.isNotEmpty()) e.categories else e.category?.let { listOf(it) } ?: emptyList()

/* ═══════════════════════════════════════════
   VIEW MODEL — state machine ported from the
   web app's App() component
   ═══════════════════════════════════════════ */

class LedgerViewModel(private val repo: Repository) : ViewModel() {

    private val json = Json {
        ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true; coerceInputValues = true; isLenient =
        true
    }

    private val _state = MutableStateFlow(LedgerState())
    val state: StateFlow<LedgerState> = _state

    /* ─── Log form (shared by LogCard and HistoryCard) ─── */
    var amount by mutableStateOf("")
    var note by mutableStateOf("")
    var entryDate by mutableStateOf(todayKey())
    var selCats by mutableStateOf(listOf("food"))
    var receipt by mutableStateOf<String?>(null)
    var tags by mutableStateOf<List<String>>(emptyList())

    /** "" | "loading" | "ok" | "ok:<date>" | "error" — the Travel tab's rate-sync state. */
    var rateStatus by mutableStateOf("")
        private set
    var editingId by mutableStateOf<String?>(null); private set

    /* ─── Tags ─── */
    fun addTag(v: String) {
        val tag = cleanTags(listOf(v)).firstOrNull() ?: return
        if (tag !in tags) tags = (tags + tag).take(8)
    }

    fun removeTag(tag: String) {
        tags = tags.filter { it != tag }
    }

    /* ─── Toast & confirm ─── */
    var toast by mutableStateOf<ToastMsg?>(null); private set
    var confirm by mutableStateOf<ConfirmReq?>(null)

    fun toggleSelCat(id: String) {
        // Single-select — a new choice replaces the previous one.
        selCats = listOf(id)
    }

    /** Note editor — auto-picks a category from your history/keywords as you type. */
    fun onNoteChange(v: String) {
        note = v
        if (editingId != null) return
        val st = _state.value
        val available = st.cats.map { it.id }.toSet()
        suggestCategory(v, available, st.catMemory)?.let { if (selCats.firstOrNull() != it) selCats = listOf(it) }
    }

    private var authListener: FirebaseAuth.AuthStateListener? = null
    private var snapshotListener: ListenerRegistration? = null
    private var pushJob: Job? = null
    private var lastPushedJson: String? = null
    private var lastSyncPushTime: Long = 0L
    private var syncedUid: String? = null

    init {
        viewModelScope.launch {
            load()
            initFirebaseSync()
        }
        /* The capture service writes from its own coroutine, so the lists are watched rather than
           loaded once: a payment made while the app is open shows up straight away. */
        viewModelScope.launch {
            repo.capturedFlow().collect { list ->
                _state.value = _state.value.copy(captured = list.filter { it.id !in handled })
                autoLogPending()
            }
        }
        viewModelScope.launch {
            repo.captureLogFlow().collect { list -> _state.value = _state.value.copy(captureLog = list) }
        }
    }

    /* ─── Payment capture ─── */

    /** The pending capture the log form was filled from; logging the form clears it. */
    private var fromCaptureId: String? = null

    /**
     * Captures already logged or dismissed here. They leave the card at once and stay out of it,
     * even if the stored list (saved a moment later) is read back in between, so a double tap or
     * auto-log racing a tap can't log one payment twice.
     */
    private val handled = mutableSetOf<String>()

    /** [s], built from an older snapshot across suspending saves, with the capture lists as they
        are now: they change underneath (the service, a tap), and an old copy would bring back a
        payment already logged. */
    private fun LedgerState.withCaptureLists() =
        copy(captured = _state.value.captured, captureLog = _state.value.captureLog)

    private fun dropCaptured(ids: Set<String>) {
        handled += ids
        _state.value = _state.value.copy(captured = _state.value.captured.filter { it.id !in ids })
    }

    fun capturedCategory(c: Captured): String {
        val s = _state.value
        return suggestCategory(c.note, s.cats.map { it.id }.toSet(), s.catMemory)
            ?: s.cats.firstOrNull()?.id ?: "food"
    }

    /**
     * Logs captured payments as they are, under [cat] or each one's suggested category, with an
     * Undo. The expenses and the removal from the pending list are saved together, so a crash in
     * between can't log one twice. Going through [update] keeps cloud sync and budget alerts
     * working exactly as for a typed-in spend.
     */
    fun logCaptured(items: List<Captured>, cat: String? = null, auto: Boolean = false) {
        val s = _state.value
        val todo = items.filter { c -> c.id !in handled && s.captured.any { it.id == c.id } }
        if (todo.isEmpty()) return
        val ids = todo.map { it.id }.toSet()
        dropCaptured(ids)
        val entries = todo.map { c ->
            val k = cat ?: capturedCategory(c)
            Expense(id = uid(), date = c.date, amount = c.amount, categories = listOf(k), category = k, note = c.note.trim())
        }
        val next = s.expenses + entries
        update { it.copy(expenses = next) }
        viewModelScope.launch { repo.saveExpensesTakingCaptured(next, ids) }
        val one = todo.singleOrNull()
        val msg = when {
            one == null -> t(if (auto) "capture.autoLoggedMany" else "capture.loggedMany", "count" to todo.size)
            auto -> t("capture.autoLogged", "amount" to fmt(one.amount, s.cur), "note" to one.note.ifBlank { one.app })
            else -> t("toast.logged", "amount" to fmt(one.amount, s.cur),
                "category" to (s.cats.find { it.id == entries[0].category }?.label ?: entries[0].category))
        }
        /* Only what was logged without a tap can be undone, the same as a typed-in spend. Undo puts
           the payments back on the card, held there until the user taps them. */
        val entryIds = entries.map { it.id }.toSet()
        showToast(msg, "success", if (!auto) null else ToastAction(t("toast.actionUndo")) {
            val back = _state.value.expenses.filter { it.id !in entryIds }
            update { it.copy(expenses = back) }
            handled -= ids
            viewModelScope.launch {
                repo.saveExpenses(back)
                repo.addCaptured(todo.map { it.copy(held = true) })
            }
        })
        checkBudgetAlerts()
    }

    /**
     * With "Log automatically" on, logs every waiting payment in one go. It runs whenever the
     * pending list changes and once the app has loaded, so payments that arrived while Ledger was
     * closed are logged the moment it opens. Transfers always wait (they are often not spending), and
     * so do held payments.
     */
    private fun autoLogPending() {
        val s = _state.value
        if (s.ready && s.prefs.captureAuto) logCaptured(s.captured.filter { !it.transfer && !it.held }, auto = true)
    }

    fun setCaptureAuto(on: Boolean) {
        updatePrefs { it.copy(captureAuto = on) }
        autoLogPending()
    }

    fun dismissCaptured(c: Captured) {
        dropCaptured(setOf(c.id))
        viewModelScope.launch { repo.removeCaptured(setOf(c.id)) }
        showToast(t("capture.dismissed"), "info", ToastAction(t("toast.actionUndo")) {
            handled -= c.id
            viewModelScope.launch { repo.addCaptured(listOf(c)) }
        })
    }

    /** Fills the log form from a capture so it can be changed before logging. */
    fun editCaptured(c: Captured) {
        cancelEdit()
        amount = if (c.amount % 1.0 == 0.0) c.amount.toLong().toString() else c.amount.toString()
        note = c.note
        entryDate = c.date
        selCats = listOf(capturedCategory(c))
        fromCaptureId = c.id
    }

    /** The log screen closed. A form filled from a capture and not logged is dropped: the capture
        is still waiting in its card, so a later spend can't be mistaken for it. */
    fun leftLogScreen() {
        if (fromCaptureId != null) cancelEdit()
    }

    /* ─── Teaching new apps ─── */

    /** Starts collecting alerts from [pkg] so one can be taught. */
    fun startLearning(pkg: String) = updatePrefs { p ->
        p.copy(captureLearning = (p.captureLearning + pkg).distinct())
    }

    fun stopLearning(pkg: String) = updatePrefs { p -> p.copy(captureLearning = p.captureLearning - pkg) }

    /** Drops everything taught for [pkg] and stops reading it. */
    fun forgetApp(pkg: String) = updatePrefs { p ->
        p.copy(
            captureTemplates = p.captureTemplates.filter { it.pkg != pkg },
            captureApps = p.captureApps - pkg,
            captureLearning = p.captureLearning - pkg,
        )
    }

    /**
     * Teaches Ledger [item]: [amount] is the figure the user picked, [payee] who was paid (null for
     * the app's name). Saves the pattern, starts reading the app, and turns this alert itself into
     * a captured payment. Returns false when no pattern could be made from it.
     */
    fun teachCapture(item: CaptureLogItem, amount: AmountChoice, payee: String?, transfer: Boolean): Boolean {
        val pattern = buildPattern(alertText(item.title, item.body), amount, payee)
        if (pattern == null) {
            showToast(t("capture.teachFailed"), "error")
            return false
        }
        val template = CaptureTemplate(item.pkg, item.app, pattern, item.text, transfer)
        updatePrefs { p ->
            p.copy(
                captureTemplates = (p.captureTemplates.filter { it.pkg != item.pkg || it.pattern != pattern } + template),
                captureApps = (p.captureApps + item.pkg).distinct(),
                captureLearning = p.captureLearning - item.pkg,
            )
        }
        val note = payee?.let { cleanMerchant(it) } ?: item.app
        /* Held: the alert is old enough that the user may have typed it in already. */
        val payment = Captured(uid(), item.pkg, item.app, amount.value, note, dayKeyOf(item.time), item.time, item.text, transfer, held = true)
        viewModelScope.launch {
            repo.updateCaptureLog { list -> list.map { if (it == item) it.copy(matched = true) else it } }
            repo.addCaptured(listOf(payment))
        }
        showToast(t("capture.learned", "app" to item.app), "success")
        return true
    }

    fun setCaptureApp(pkg: String, on: Boolean) = updatePrefs { p ->
        p.copy(captureApps = if (on) (p.captureApps + pkg).distinct() else p.captureApps - pkg)
    }

    fun clearCaptureLog() {
        viewModelScope.launch { repo.clearCaptureLog() }
    }

    /**
     * Liquid-glass default refreshes. The old values are stored explicitly, so changing the
     * Kotlin defaults alone would leave updating users on the old look — each step runs once
     * (keyed on [Prefs.glassDefaultsRev]) and then never again, so later hand-tuned values are kept.
     */
    private fun migrateGlassDefaults(p: Prefs): Prefs {
        var q = p
        /* 1 (v0.1.8): the refreshed material, forced on. */
        if (q.glassDefaultsRev < 1) q = q.copy(
            glassBlur = 0,
            glassBarBlur = 0,
            glassBarOpacity = 0,
            glassOpacity = 50,
            glassInnerOpacity = 40,
            glassRefractionHeight = 20,
            glassRefraction = 40,
            glassChromaticAmount = 100,
            glassDefaultsRev = 1,
        )
        /* 2: the bottom bar and bubbles get a blur and a tint, so what scrolls under them reads
           as frosted rather than as sharp, bent text, and the dark theme no longer turns the pill
           grey. Only values still at the old default of 0 move: a bar someone tuned stays as set. */
        if (q.glassDefaultsRev < 2) q = q.copy(
            glassBarBlur = if (q.glassBarBlur == 0) 12 else q.glassBarBlur,
            glassBarOpacity = if (q.glassBarOpacity == 0) 35 else q.glassBarOpacity,
            glassDefaultsRev = 2,
        )
        return q
    }

    /* ─── Loading & persistence plumbing ─── */

    private suspend fun load() {
        val d = repo.load()
        val rawExpenses = d.expenses ?: emptyList()
        val normalizedExpenses = com.ledger.app.data.normalizeExpenses(rawExpenses)
        if (rawExpenses != normalizedExpenses) {
            viewModelScope.launch { repo.saveExpenses(normalizedExpenses) }
        }
        val rawSettings = d.settings
        val safeSettings = rawSettings?.let { sanitizeSettings(it) }
        if (safeSettings != null && safeSettings != rawSettings) {
            viewModelScope.launch { repo.saveSettings(safeSettings) }
        }
        /* Always non-empty: the repository folds the legacy single `piggy` key in and normalises
           an empty list back to the default, so the .first() calls below are safe. */
        val piggies = (d.piggies ?: d.piggy?.let { listOf(it) } ?: listOf(Piggy())).ifEmpty { listOf(Piggy()) }

        /* Refresh the liquid-glass defaults for anyone updating from an older build (see
           [migrateGlassDefaults]); the migrated values are persisted once. */
        val loadedPrefs = d.prefs ?: Prefs()
        val migratedPrefs = migrateGlassDefaults(loadedPrefs)
        if (migratedPrefs != loadedPrefs) {
            viewModelScope.launch { repo.savePrefs(migratedPrefs) }
        }

        var s = LedgerState(
            ready = true,
            theme = d.theme ?: DEFAULT_THEME,
            savedTheme = d.savedTheme,
            prefs = migratedPrefs,
            settings = safeSettings,
            expenses = normalizedExpenses,
            categories = d.categories ?: defaultCategories(),
            catBudgets = d.catBudgets ?: emptyMap(),
            topUps = d.topUps ?: emptyList(),
            balance = d.balance ?: Balance(),
            piggy = piggies.first(),
            piggies = piggies,
            activePiggyId = piggies.first().id,
            recurring = spendRules(d.recurring ?: emptyList()),
            dataCorrupt = d.corruptKeys.isNotEmpty(),
        )
        val materialized = runRecurring(s)
        if (materialized != null) s = materialized
        s = syncMonthlyPeriod(s)
        _state.value = computeDerived(s.withCaptureLists())
        if (materialized != null) persistSliceChanges(materialized)
        if (d.corruptKeys.isNotEmpty()) {
            // A corrupt blob decodes to null; treat that as "present but unreadable" rather
            // than "absent" so it isn't silently overwritten with defaults / cloud data.
            val which = d.corruptKeys.joinToString(", ") { it.removePrefix("ledger-") }
            showToast(t("toast.corruptData", "keys" to which), "error")
        } else {
            // Push any period rollover so the cloud doesn't keep the stale start date.
            triggerDebouncedPush()
        }

        if (s.prefs.notificationsEnabled) {
            NotificationHelper.scheduleDailyReminder(repo.appContext, s.prefs.reminderHour, s.prefs.reminderMinute)
        }
        checkBudgetAlerts()
        /* Payments captured while the app was closed. */
        autoLogPending()
    }

    /** Keep the budget period equal to the current calendar month: realign the start to
    the 1st when the month rolls over, and sync periodDays to the month length. */
    private suspend fun syncMonthlyPeriod(s: LedgerState): LedgerState {
        val settings = s.settings ?: return s
        val today = parseDate(todayKey())
        val real = daysInMonth(today)
        val firstToday = firstOfMonthKey(today)
        val firstStart = firstOfMonthKey(parseDateOrNull(settings.startDate) ?: today)
        // If we've crossed into a new month, the old period is stale — roll it over.
        val needRealign = firstStart != firstToday
        if (!needRealign && settings.periodDays == real) return s
        val next = settings.copy(
            periodDays = real,
            startDate = if (needRealign) firstToday else settings.startDate
        )
        repo.saveSettings(next)
        return s.copy(settings = next)
    }

    private fun update(f: (LedgerState) -> LedgerState) {
        _state.value = computeDerived(f(_state.value))
        triggerDebouncedPush()
    }

    private suspend fun persistSliceChanges(s: LedgerState) {
        repo.saveExpenses(s.expenses)
        repo.saveTopUps(s.topUps)
        repo.saveBalance(s.balance)
        repo.saveRecurring(s.recurring)
    }

    /** Recompute all derived values (call on resume so the date rolls over). */
    fun refresh() {
        update { it }
        /* Post any automations that fell due while the app sat in memory — load() only runs once,
           so without this a bill due at midnight waited for the next cold start. */
        runRecurring(_state.value)?.let { materialized ->
            update { materialized }
            viewModelScope.launch { persistSliceChanges(materialized) }
        }
        val cur = _state.value
        cur.settings?.let { settings ->
            val today = parseDate(todayKey())
            val real = daysInMonth(today)
            val firstToday = firstOfMonthKey(today)
            val firstStart = firstOfMonthKey(parseDateOrNull(settings.startDate) ?: today)
            val needRealign = firstStart != firstToday
            if (needRealign || settings.periodDays != real) {
                val next = settings.copy(
                    periodDays = real,
                    startDate = if (needRealign) firstToday else settings.startDate
                )
                update { it.copy(settings = next) }
                viewModelScope.launch { repo.saveSettings(next) }
            }
        }
    }

    /* ─── Derived data (ported 1:1 from the web app) ─── */

    private fun computeDerived(s: LedgerState): LedgerState {
        val today = todayKey()
        val cur = s.prefs.currency.ifEmpty { "MYR" }
        /* Keep the string table in step with the pref before anything renders. */
        Strings.setLang(s.prefs.lang)
        val balancesOn = s.prefs.balancesEnabled
        val heroMode = if (balancesOn && s.prefs.heroMode == "balance") "balance" else "daily"
        val cats = s.categories.map { Cat(it.id, it.label, it.glyph, s.theme.catColors[it.id] ?: "#7c8896") }
        val topUpTotal = s.topUps.sumOf { it.amount }
        val effectiveMonthlyBudget = s.settings?.let { it.monthlyBudget + topUpTotal } ?: 0.0
        val baseDaily = s.settings?.let { effectiveMonthlyBudget / it.periodDays } ?: 0.0
        /* Spread bills don't count as their day's spending; instead each day of their window sets
           aside a slice of them out of that day's allowance (util/Bills.kt). */
        val split = splitSpending(s.expenses)
        val spentByDay = split.spentByDay
        val reservedByDay = split.reservedByDay
        fun allowanceOn(date: String) = baseDaily - (reservedByDay[date] ?: 0.0)
        val reservedToday = reservedByDay[today] ?: 0.0
        val dailyBudget = baseDaily - reservedToday

        val (dayCells, elapsedDays, runningBalance) = if (s.settings == null) {
            Triple(emptyList<DayCell>(), 0, 0.0)
        } else {
            var running = 0.0
            val cells = (0 until s.settings.periodDays).map { i ->
                val date = addDays(s.settings.startDate, i)
                // A day is future if its date is after today, so a start date in the
                // future doesn't pull a not-yet-started day into spend/pace maths.
                val isFuture = date > today
                val spent = spentByDay[date] ?: 0.0
                val delta = if (isFuture) 0.0 else allowanceOn(date) - spent
                if (!isFuture) running += delta
                DayCell(date, spent, delta, isFuture, date == today)
            }
            Triple(cells, cells.count { !it.isFuture }, running)
        }

        val todaySpent = spentByDay[today] ?: 0.0
        val todayRemaining = dailyBudget - todaySpent

        /* Bank balance = starting money, plus each day's leftover allowance banked back at the
           end of the day, minus each day's allowance taken out at the start of it, minus money
           moved over to the monthly budget. Withdrawing the allowance at the start of the day and
           banking the leftover back at the end leaves only what was actually spent gone, so the
           balance tracks the bank account instead of gaining the budget out of nowhere. The window
           runs from the earliest logged day (or the current period's start if that is older)
           through today, so a spend dated inside a past month moves the balance like any other —
           and the balance no longer loses its history when the period rolls over. Leftovers use
           the CURRENT net dailyBudget (monthlyBudget + net topUps), so it always agrees with the
           "Daily allowance" shown — no per-day topUp inflation.
           A spread bill left the account in full on the day it was paid, but only its slices up to
           today have come out of the allowances walked here — so the not-yet-allocated rest
           ([unallocated]) is taken off the balance as well, keeping it equal to the real money. */
        val byMonth = linkedMapOf<String, Double>()
        val (bankedAll, daysCovered) = if (s.settings == null) 0.0 to 0 else {
            val earliest = s.expenses.minOfOrNull { it.date }
            val anchor = if (earliest != null && earliest < s.settings.startDate) earliest
            else s.settings.startDate
            var banked = 0.0
            var days = 0
            var d = parseDate(anchor)
            val end = parseDate(today)
            while (!d.isAfter(end)) {
                val left = allowanceOn(d.toString()) - (spentByDay[d.toString()] ?: 0.0)
                // Overspends either drain the bank balance (bank the negative leftover)
                // or come out of the total budget (bank only the positive leftover),
                // controlled by prefs.overspendFromBalance.
                val bank = if (s.prefs.overspendFromBalance) left else max(0.0, left)
                banked += bank
                val month = d.toString().substring(0, 7)
                byMonth[month] = (byMonth[month] ?: 0.0) + bank
                days++
                d = d.plusDays(1)
            }
            banked to days
        }
        val unallocated = if (s.settings == null) 0.0 else {
            val earliest = s.expenses.minOfOrNull { it.date }
            val anchor = if (earliest != null && earliest < s.settings.startDate) earliest
            else s.settings.startDate
            val paid = s.expenses.filter { it.spreadDates() != null && it.date <= today }.sumOf { it.amount }
            val allocated = reservedByDay.entries.filter { (d, _) -> d in anchor..today }.sumOf { it.value }
            paid - allocated
        }
        val bankBalance =
            s.balance.start - daysCovered * baseDaily - topUpTotal + bankedAll - unallocated
        /* "Saved to balance" shows only the months the user picked to count; the bank balance
           above still walks every day, since it has to match the real account. Months are stored
           as the ones left OUT, so a new month is counted without the user ticking it. */
        /* The not-yet-allocated rest of a spread bill already left the account, so it is not
           leftover saved — the same amount the bank balance takes off. It comes off the current
           month, so with every month counted the figure matches the full "saved" total. */
        val curMonth = today.substring(0, 7)
        byMonth[curMonth] = (byMonth[curMonth] ?: 0.0) - unallocated
        val bankedByMonth = byMonth.entries.sortedByDescending { it.key }.map { it.key to it.value }
        val bankedSoFar = bankedByMonth.filter { it.first !in s.prefs.savedMonthsExcluded }.sumOf { it.second }
        val activePiggy = s.piggies.find { it.id == s.activePiggyId } ?: s.piggies.firstOrNull() ?: Piggy()
        val piggyPct = if (activePiggy.target > 0) min(100.0, activePiggy.saved / activePiggy.target * 100) else 0.0
        val heroLabel = if (heroMode == "balance") t("hero.labelBalance") else t("hero.labelAvailable")
        val heroValue = if (heroMode == "balance") bankBalance else todayRemaining
        /* The period's spend counts every spread-bill slice inside it, future days included —
           that money is already committed — on top of what has actually been spent so far. */
        val reservedPeriod = dayCells.sumOf { reservedByDay[it.date] ?: 0.0 }
        val periodSpent = dayCells.filter { !it.isFuture }.sumOf { it.spent } + reservedPeriod
        val budgetPctFull =
            if (effectiveMonthlyBudget > 0) min(100.0, periodSpent / effectiveMonthlyBudget * 100) else 0.0

        val avgDailySpend = if (s.settings != null && elapsedDays > 0)
            dayCells.filter { !it.isFuture }.sumOf { it.spent } / elapsedDays else 0.0
        val daysOver = dayCells.count { !it.isFuture && it.delta < 0 }
        val projectedTotal = s.settings?.let { avgDailySpend * it.periodDays + reservedPeriod } ?: 0.0
        val projectedDelta = s.settings?.let { effectiveMonthlyBudget - projectedTotal } ?: 0.0

        /* Frequent / smart quick-log suggestions */
        val frequentEntries = s.expenses
            .groupBy { "${it.category}|${it.amount}|${it.note.trim().lowercase()}" }
            .map { (_, es) ->
                val e0 = es.first()
                FrequentEntry(e0.category ?: "", e0.amount, e0.note, es.size, es.maxOf { it.date })
            }
            .filter { it.count > 1 }
            .sortedWith(compareByDescending<FrequentEntry> { it.count }.thenByDescending { it.last })
            .take(4)

        /* History-aware category memory for the log form's auto-pick. */
        val catMemory = buildCategoryMemory(s.expenses)

        /* Travel mode — the trip page lists entries tagged "travel" since the trip
           started. `amount` is always the home-currency figure; `foreignAmount` is
           display-only, so budgets and statistics need no special casing. */
        val travel = s.prefs.travel
        val travelRate = if (travel.rate > 0) travel.rate else 0.0
        val travelActive = travel.active && travel.currency.isNotEmpty()
        val travelList =
            if (travelActive) s.expenses.filter {
                "travel" in it.tags && (travel.start.isEmpty() || it.date >= travel.start)
            }.sortedByDescending { it.date }
            else emptyList()

        return s.copy(
            cats = cats, cur = cur, balancesOn = balancesOn, heroMode = heroMode, today = today,
            topUpTotal = topUpTotal, effectiveMonthlyBudget = effectiveMonthlyBudget, dailyBudget = dailyBudget,
            baseDailyBudget = baseDaily, reservedToday = reservedToday, reservedPeriod = reservedPeriod,
            dayCells = dayCells, elapsedDays = elapsedDays, runningBalance = runningBalance,
            todaySpent = todaySpent, todayRemaining = todayRemaining, bankedSoFar = bankedSoFar,
            bankedByMonth = bankedByMonth,
            bankBalance = bankBalance, heroLabel = heroLabel, heroValue = heroValue,
            piggyPct = piggyPct,
            periodSpent = periodSpent, budgetPctFull = budgetPctFull, avgDailySpend = avgDailySpend,
            daysOver = daysOver, projectedTotal = projectedTotal, projectedDelta = projectedDelta,
            travel = travel, travelActive = travelActive, travelRate = travelRate, travelList = travelList,
            frequentEntries = frequentEntries, catMemory = catMemory,
        )
    }

    /* ─── Breakdown (range-driven) ─── */
    fun breakdown(s: LedgerState, range: String, from: String, to: String, end: String = s.today): BreakdownData {
        val start = when (range) {
            "week" -> addDays(end, -6)
            "month" -> firstOfMonthKey(parseDate(end))
            "all" -> null
            "custom" -> from.ifEmpty { null }
            else -> s.settings?.startDate ?: end
        }
        val effEnd = if (range == "custom") to.ifEmpty { end } else end
        val ovExp = s.expenses.filter { e -> (start == null || e.date >= start) && e.date <= effEnd }

        val totals = linkedMapOf<String, Double>().apply { s.cats.forEach { put(it.id, 0.0) } }
        for (e in ovExp) for (c in expCats(e)) totals[c] = (totals[c] ?: 0.0) + e.amount

        val maxCategory = max(1.0, totals.values.maxOrNull() ?: 0.0)
        val biggest = ovExp.maxByOrNull { it.amount }
        val totalSpent = ovExp.sumOf { it.amount }
        val rangeDays = when {
            start != null -> max(1L, dayDiff(start, effEnd) + 1)
            ovExp.isEmpty() -> 1L
            else -> max(1L, dayDiff(ovExp.minOf { it.date }, effEnd) + 1)
        }
        /* Bills count as spending on the day they were paid here, so the range budget is the plain
           daily share — taking their slices out of it as well would count them twice. */
        val rangeBudget = s.baseDailyBudget * rangeDays
        val budgetPct = if (rangeBudget > 0) totalSpent / rangeBudget * 100 else 0.0
        /* Spread bills are one-off payments spread over many days, not day-to-day spending, so they
           stay out of the per-day average (they still count in the range's total). */
        val avgPerDay = ovExp.filter { it.spreadDates() == null }.sumOf { it.amount } / rangeDays
        val topCategory = s.cats.filter { (totals[it.id] ?: 0.0) > 0 }.maxByOrNull { totals[it.id] ?: 0.0 }
        val rangeLabel = when (range) {
            "period" -> t("card.breakdown.rangeLabelPeriod"); "week" -> t("card.breakdown.rangeLabelWeek")
            "month" -> monthLabel(end, 0); "all" -> t("card.breakdown.rangeLabelAll")
            else -> t("card.breakdown.rangeLabelCustom")
        }
        val pool = totals.values.sum()
        val pieSlices = if (pool <= 0) emptyList() else {
            var cumulative = 0.0
            s.cats.map { c ->
                val v = totals[c.id] ?: 0.0
                val frac = v / pool
                val dash = frac * 100
                val slice = PieSlice(c.id, c.label, c.color, v, frac * 100, dash, cumulative)
                cumulative += dash
                slice
            }.filter { it.value > 0 }
        }
        return BreakdownData(
            ovExp.size, totals, maxCategory, biggest, totalSpent, rangeDays, rangeBudget,
            budgetPct, avgPerDay, topCategory, rangeLabel, pieSlices,
        )
    }

    /* ─── Trend chart data ─── */
    fun trend(s: LedgerState, range: Int, series: List<String>, end: String = s.today): TrendData {
        val map = linkedMapOf<String, TrendDay>()
        for (i in range - 1 downTo 0) {
            val date = addDays(end, -i)
            map[date] = TrendDay(date, 0.0, mutableMapOf())
        }
        for (e in s.expenses) {
            val d = map[e.date] ?: continue
            d.total += e.amount
            for (c in expCats(e)) d.byCat[c] = (d.byCat[c] ?: 0.0) + e.amount
        }
        val list = mutableListOf<TrendSeries>()
        if (series.contains("__total__")) list.add(TrendSeries("__total__", "Total", s.theme.accent) { d -> d.total })
        for (id in series) {
            if (id == "__total__") continue
            val c = s.cats.find { it.id == id } ?: continue
            list.add(TrendSeries(id, c.label, c.color) { d -> d.byCat[id] ?: 0.0 })
        }
        val maxValue =
            max(s.dailyBudget * 1.3, map.values.flatMap { d -> list.map { it.value(d) } }.maxOrNull() ?: 0.0).let {
                max(
                    it,
                    1.0
                )
            }

        /* GitHub-style spending heatmap data (weeks as columns, Mon–Sun rows) */
        val endDate = parseDate(end)
        val start = endDate.minusDays((range - 1).toLong())
        val first =
            start.minusDays((((start.dayOfWeek.value % 7) + 6) % 7).toLong()) // Monday on/before the range start
        val spentByDay = s.expenses.groupBy({ it.date }, { it.amount }).mapValues { (_, v) -> v.sum() }
        val cells = mutableListOf<HeatCell>()
        var total = 0.0;
        var mx = 0.0
        var d = first
        while (!d.isAfter(endDate)) {
            val date = todayKey(d)
            val spent = spentByDay[date] ?: 0.0
            total += spent
            if (spent > mx) mx = spent
            cells.add(HeatCell(date, spent, 0))
            d = d.plusDays(1)
        }
        val top = if (mx > 0) mx else 1.0
        val leveled =
            cells.map { it.copy(level = if (it.spent == 0.0) 0 else min(4, max(1, ceil(it.spent / top * 4).toInt()))) }
        return TrendData(
            map.values.toList(), list, maxValue, s.dailyBudget,
            HeatData(ceil(leveled.size / 7.0).toInt(), total, leveled),
        )
    }

    /* ─── History (merge + filter + sort + group) ─── */
    fun history(
        s: LedgerState,
        filterCats: List<String>,
        filterTags: List<String>,
        search: String,
        dateFrom: String,
        dateTo: String,
        sort: String,
        group: Boolean,
    ): HistoryData {
        /* One pass over the ledger, filtering and totalling together. The previous shape made
           ~8 full passes (map + four filters + two sums + a per-group sum), which is 20-30 ms of
           main-thread work on a few hundred entries — enough to drop frames every time this card
           recomposes: opening History, logging a spend, or changing a filter. */
        val catFilter = if (filterCats.isNotEmpty()) filterCats.toHashSet() else null
        val tagFilter = if (filterTags.isNotEmpty()) filterTags.toHashSet() else null
        val q = if (search.isNotBlank()) search.trim().lowercase() else null
        val hasFrom = dateFrom.isNotEmpty()
        val hasTo = dateTo.isNotEmpty()

        val list = ArrayList<HistoryEntry>(s.expenses.size + s.topUps.size)
        var spentTotal = 0.0
        var toppedTotal = 0.0

        for (e in s.expenses) {
            if (catFilter != null && entryCats(e).none { it in catFilter }) continue
            if (tagFilter != null && e.tags.none { it in tagFilter }) continue
            if (q != null &&
                !(e.note.lowercase().contains(q) ||
                        entryCats(e).any { it.lowercase().contains(q) } ||
                        e.tags.any { it.lowercase().contains(q) })
            ) {
                continue
            }
            if (hasFrom && e.date < dateFrom) continue
            if (hasTo && e.date > dateTo) continue
            list.add(
                HistoryEntry(
                    "expense", e.id, e.date, e.amount, e.note, e.categories, e.category,
                    e.receipt, e.tags, e.currency, e.foreignAmount,
                )
            )
            spentTotal += e.amount
        }

        /* A category or tag filter hides transfers: they carry neither. */
        if (catFilter == null && tagFilter == null) {
            for (t in s.topUps) {
                if (q != null &&
                    !(t.note.lowercase().contains(q) || "move to budget".contains(q) ||
                            "top up".contains(q) || "return to balance".contains(q))
                ) {
                    continue
                }
                if (hasFrom && t.date < dateFrom) continue
                if (hasTo && t.date > dateTo) continue
                list.add(HistoryEntry("topup", t.id, t.date, t.amount, t.note))
                toppedTotal += t.amount
            }
            /* Piggy bank moves, only while the balance system (and so the piggy card) is on. */
            if (s.balancesOn) {
                for (p in s.piggies) for (mv in p.log) {
                    if (q != null && !(p.name.lowercase().contains(q) || "piggy bank".contains(q))) continue
                    if (hasFrom && mv.date < dateFrom) continue
                    if (hasTo && mv.date > dateTo) continue
                    list.add(HistoryEntry("piggy", "${p.id}-${mv.id}", mv.date, mv.amount, "", piggyName = p.name))
                }
            }
        }

        val sorted = when (sort) {
            "date-asc" -> list.sortedWith(compareBy({ it.date }, { it.id }))
            "amount-desc" -> list.sortedByDescending { it.amount }
            "amount-asc" -> list.sortedBy { it.amount }
            else -> list.sortedWith(compareByDescending<HistoryEntry> { it.date }.thenByDescending { it.id })
        }
        val activeFilterCount =
            (if (search.isNotBlank()) 1 else 0) + (if (hasFrom || hasTo) 1 else 0) +
                    (if (sort != "date-desc") 1 else 0) + filterCats.size + filterTags.size

        val groups: List<HistoryGroup> = if (!group || sort.startsWith("amount")) {
            listOf(HistoryGroup(null, sorted, 0.0))
        } else {
            /* Preserve first-seen order; a HashMap alone would reshuffle the sections. */
            val order = ArrayList<String>()
            val byLabel = HashMap<String, MutableList<HistoryEntry>>()
            for (e in sorted) {
                val label = groupLabel(e.date, s.today)
                byLabel.getOrPut(label) { order.add(label); ArrayList() }.add(e)
            }
            order.map { label ->
                val items = byLabel.getValue(label)
                var total = 0.0
                for (e in items) if (e.type == "expense") total += e.amount
                HistoryGroup(label, items, total)
            }
        }
        return HistoryData(sorted, spentTotal, toppedTotal, activeFilterCount, groups)
    }

    /* ─── Automations (recurring entries) ─── */

    /**
     * Cursor (date key) the next occurrences are generated from. Tolerates blank or
     * malformed rule dates (from a backup / Firestore) by falling back to today, and
     * keeps monthly rules anchored on the original start day-of-month.
     */
    private fun ruleCursor(r: Rule, today: String): String {
        val last = r.last
        if (last != null) {
            val lastDate = parseDateOrNull(last) ?: return today
            return todayKey(advanceDate(lastDate, r.freq, parseDateOrNull(r.start) ?: lastDate, r.every))
        }
        return parseDateOrNull(r.start)?.let { todayKey(it) } ?: today
    }

    /** Materialize any due recurring entries. Returns the new state if changed. */
    private fun runRecurring(s: LedgerState, rules: List<Rule> = s.recurring): LedgerState? {
        val today = todayKey()
        val ex = s.expenses.toMutableList()
        var changed = false
        val next = rules.map { r ->
            if (!r.active || r.type != "expense") return@map r
            val from = ruleCursor(r, today)
            val cursor = parseDateOrNull(from) ?: return@map r
            val end = parseDate(today)
            if (cursor.isAfter(end)) return@map r
            val step = parseDateOrNull(r.start) ?: cursor
            val occ = mutableListOf<String>()
            var cur = cursor
            while (!cur.isAfter(end)) {
                occ.add(todayKey(cur)); cur = advanceDate(cur, r.freq, step, r.every)
            }
            val cat = r.category.ifEmpty { "other" }
            for (day in occ) {
                val window = spreadWindowFor(r.alloc, parseDate(day), r.freq, step, r.every)
                ex.add(
                    Expense(
                        uid(),
                        day,
                        r.amount,
                        listOf(cat),
                        cat,
                        if (r.note.isNotEmpty()) "${r.note} (auto)" else "",
                        spreadFrom = window?.first,
                        spreadTo = window?.second,
                    )
                )
            }
            changed = true
            r.copy(last = occ.last())
        }
        if (!changed) return null
        return s.copy(expenses = ex, recurring = next)
    }

    fun runRecurringNow() {
        val materialized = runRecurring(_state.value) ?: return
        update { materialized }
        viewModelScope.launch { persistSliceChanges(materialized) }
        showToast(t("toast.automatedEntriesAdded"), "success")
    }

    fun addAutomation(
        amountStr: String,
        catId: String,
        freq: String,
        start: String,
        note: String,
        alloc: String = BillAlloc.DAY,
        everyStr: String = "",
    ) {
        val v = amountStr.toDoubleOrNull() ?: return
        if (v <= 0) {
            showToast(t("toast.invalidAmount"), "error"); return
        }
        if (start.isEmpty()) {
            showToast(t("toast.pickStartDate"), "error"); return
        }
        val every = everyStr.trim().toIntOrNull()
        if (freq == "days" && (every == null || every !in 1..365)) {
            showToast(t("toast.invalidEveryDays"), "error"); return
        }
        val rule = Rule(
            uid(),
            "expense",
            v,
            catId,
            note.trim(),
            freq,
            start.ifEmpty { _state.value.today },
            null,
            true,
            if (alloc in BillAlloc.all) alloc else BillAlloc.DAY,
            if (freq == "days") every ?: 1 else 1,
        )
        val next = _state.value.recurring + rule
        update { it.copy(recurring = next) }
        viewModelScope.launch { repo.saveRecurring(next) }
        showToast(t("toast.automationAdded"), "success")
        val materialized = runRecurring(_state.value, next) // backfill occurrences up to today
        if (materialized != null) {
            update { materialized }
            viewModelScope.launch { persistSliceChanges(materialized) }
        }
    }

    fun removeAutomation(id: String) {
        val removed = _state.value.recurring.find { it.id == id }
        val next = _state.value.recurring.filter { it.id != id }
        update { it.copy(recurring = next) }
        viewModelScope.launch { repo.saveRecurring(next) }
        if (removed != null) showToast(t("toast.automationRemoved"), "info", ToastAction(t("toast.actionUndo")) {
            val restored = _state.value.recurring + removed
            update { it.copy(recurring = restored) }
            viewModelScope.launch { repo.saveRecurring(restored) }
            showToast(t("toast.restored"), "success")
        })
    }

    /**
     * Pause or resume a rule. Resuming skips the payments that fell due while it was paused:
     * they are marked as done, so only a payment due today (or later) is posted.
     */
    fun toggleAutomation(id: String) {
        val r = _state.value.recurring.find { it.id == id } ?: return
        val today = _state.value.today
        var nextRule = r.copy(active = !r.active)
        if (nextRule.active) {
            var last = r.last
            var d = ruleCursor(r, today)
            while (d < today) {
                last = d
                d = ruleCursor(r.copy(last = d), today)
            }
            nextRule = nextRule.copy(last = last)
        }
        val next = _state.value.recurring.map { if (it.id == id) nextRule else it }
        update { it.copy(recurring = next) }
        viewModelScope.launch { repo.saveRecurring(next) }
        if (nextRule.active) {
            val materialized = runRecurring(_state.value, next)
            if (materialized != null) {
                update { materialized }
                viewModelScope.launch { persistSliceChanges(materialized) }
            }
        }
    }

    fun nextRun(r: Rule): String {
        if (!r.active) return t("card.auto.paused")
        val from = ruleCursor(r, _state.value.today)
        val diff = dayDiff(_state.value.today, from)
        return when {
            diff <= 0 -> t("card.auto.dueToday")
            diff == 1L -> t("card.auto.tomorrow")
            else -> t("card.auto.inDays", "n" to diff)
        }
    }

    /* ─── Setup ─── */

    fun saveSetup(budgetStr: String, daysStr: String, startDate: String, currency: String, balanceStr: String) {
        val s = _state.value
        val budget = budgetStr.toDoubleOrNull()
        val days = daysStr.toIntOrNull()
        if (budget == null || budget < 0 || days == null || days <= 0) {
            showToast(t("toast.invalidAmountPeriod"), "error"); return
        }
        var bal: Double? = null
        if (s.balancesOn) {
            bal = if (balanceStr.isBlank()) null else balanceStr.toDoubleOrNull()
            /* A negative balance is legitimate — overspends drain it — so only junk is rejected. */
            if (bal != null && !bal.isFinite()) {
                showToast(t("toast.invalidBalance"), "error"); return
            }
        }
        val settings = Settings(budget, days, startDate.ifEmpty { firstOfMonthKey() })
        var prefs = s.prefs
        if (s.settings == null) prefs = prefs.copy(currency = currency)
        var balance = s.balance
        if (s.balancesOn) {
            if (bal != null) balance = balance.copy(start = bal)
            else if (s.settings == null) balance = Balance(0.0)
        }
        update { it.copy(settings = settings, prefs = prefs, balance = balance) }
        viewModelScope.launch {
            repo.saveSettings(settings); repo.savePrefs(prefs); repo.saveBalance(balance)
        }
        showToast(if (s.settings != null) t("toast.budgetUpdated") else t("toast.budgetSaved"), "success")
    }

    /* ─── Move money & balance ─── */

    fun submitMoney(mode: String, amountStr: String, note: String) {
        when (mode) {
            "budget" -> addTopUp(amountStr, note)
            "return" -> returnToBalance(amountStr, note)
            "withdraw" -> withdrawFromBalance(amountStr)
            else -> addToBalance(amountStr)
        }
    }

    private fun addTopUp(amountStr: String, note: String) {
        val s = _state.value
        val v = amountStr.toDoubleOrNull() ?: return
        if (v <= 0) {
            showToast(if (s.balancesOn) t("toast.invalidAmount") else t("toast.invalidTopUpAmount"), "error"); return
        }
        if (s.balancesOn && v > s.bankBalance) {
            showToast(t("toast.notEnoughForMove", "amount" to fmt(s.bankBalance, s.cur)), "error"); return
        }
        val entry = TopUp(uid(), v, s.today, note.trim())
        val next = s.topUps + entry
        update { it.copy(topUps = next) }
        viewModelScope.launch { repo.saveTopUps(next) }
        showToast(
            if (s.balancesOn) t("toast.movedToBudget", "amount" to fmt(v, s.cur))
            else t("toast.toppedUp", "amount" to fmt(v, s.cur)),
            "success",
        )
    }

    private fun addToBalance(amountStr: String) {
        val s = _state.value
        val v = amountStr.toDoubleOrNull() ?: return
        if (v <= 0) {
            showToast(t("toast.invalidAmount"), "error"); return
        }
        val next = s.balance.copy(start = s.balance.start + v)
        update { it.copy(balance = next) }
        viewModelScope.launch { repo.saveBalance(next) }
        showToast(t("toast.addedToBalance", "amount" to fmt(v, s.cur)), "success")
    }

    private fun returnToBalance(amountStr: String, note: String) {
        val s = _state.value
        val v = amountStr.toDoubleOrNull() ?: return
        if (v <= 0) {
            showToast(t("toast.invalidAmount"), "error"); return
        }
        if (s.topUpTotal <= 0) {
            showToast(
                t("toast.nothingToReturn"),
                "error"
            ); return
        }
        if (v > s.topUpTotal) {
            showToast(
                t("toast.returnTooMuch", "amount" to fmt(s.topUpTotal, s.cur)),
                "error"
            ); return
        }
        val entry = TopUp(uid(), -v, s.today, note.trim())
        val next = s.topUps + entry
        update { it.copy(topUps = next) }
        viewModelScope.launch { repo.saveTopUps(next) }
        showToast(t("toast.returnedToBalance", "amount" to fmt(v, s.cur)), "success")
    }

    private fun withdrawFromBalance(amountStr: String) {
        val s = _state.value
        val v = amountStr.toDoubleOrNull() ?: return
        if (v <= 0) {
            showToast(t("toast.invalidAmount"), "error"); return
        }
        if (s.bankBalance <= 0) {
            showToast(t("toast.nothingToWithdraw"), "error"); return
        }
        if (v > s.bankBalance) {
            showToast(t("toast.notEnoughForWithdraw", "amount" to fmt(s.bankBalance, s.cur)), "error"); return
        }
        val next = s.balance.copy(start = s.balance.start - v)
        update { it.copy(balance = next) }
        viewModelScope.launch { repo.saveBalance(next) }
        showToast(t("toast.withdrewFromBalance", "amount" to fmt(v, s.cur)), "success")
    }

    fun removeTopUp(id: String) {
        val s = _state.value
        val removed = s.topUps.find { it.id == id }
        val next = s.topUps.filter { it.id != id }
        update { it.copy(topUps = next) }
        viewModelScope.launch { repo.saveTopUps(next) }
        if (removed != null) showToast(t("toast.transferRemoved"), "info", ToastAction(t("toast.actionUndo")) {
            val restored = s.topUps.filter { it.id != id } + removed
            update { it.copy(topUps = restored) }
            viewModelScope.launch { repo.saveTopUps(restored) }
            showToast(t("toast.restored"), "success")
        })
    }

    /* ─── Piggy bank operations ─── */

    fun selectPiggy(id: String) {
        update { it.copy(activePiggyId = id) }
    }

    fun addPiggy(name: String, target: Double = 0.0, texture: String? = null, soundId: String = "coin") {
        val s = _state.value
        val newId = uid()
        val newPiggy = Piggy(
            id = newId,
            name = name.ifBlank { "Piggy #${s.piggies.size + 1}" },
            target = target,
            saved = 0.0,
            texture = texture,
            soundId = soundId,
            soundCustom = null
        )
        val next = s.piggies + newPiggy
        update { it.copy(piggies = next, activePiggyId = newId) }
        viewModelScope.launch { repo.savePiggies(next) }
        showToast(t("toast.piggyCreated", "name" to newPiggy.name), "success")
    }

    fun renamePiggy(id: String, newName: String) {
        val s = _state.value
        val next = s.piggies.map { if (it.id == id) it.copy(name = newName.ifBlank { it.name }) else it }
        update { it.copy(piggies = next) }
        viewModelScope.launch { repo.savePiggies(next) }
        showToast(t("toast.piggyRenamed"), "success")
    }

    fun savePiggyTarget(id: String, amountStr: String) {
        val s = _state.value
        val v = amountStr.toDoubleOrNull()
        if (v == null || v.isNaN() || v < 0) {
            showToast(t("toast.invalidGoalAmount"), "error"); return
        }
        val next = s.piggies.map { if (it.id == id) it.copy(target = v) else it }
        update { it.copy(piggies = next) }
        viewModelScope.launch { repo.savePiggies(next) }
        showToast(
            if (v > 0) t("toast.savingsGoalSet", "amount" to fmt(v, s.cur)) else t("toast.savingsGoalCleared"),
            "success"
        )
    }

    /** A piggy bank with one more move on its log (amount > 0 in, < 0 out). */
    private fun Piggy.withMove(amount: Double): Piggy =
        copy(log = log + PiggyMove(uid(), todayKey(), amount))

    /** Returns true when the deposit went through, so the card can close its amount row. */
    fun depositPiggy(id: String, amountStr: String): Boolean {
        val s = _state.value
        val v = amountStr.toDoubleOrNull()
        if (v == null || v <= 0) {
            showToast(t("toast.invalidAmount"), "error"); return false
        }
        if (v > s.bankBalance) {
            showToast(t("toast.notEnoughForAdd", "amount" to fmt(s.bankBalance, s.cur)), "error"); return false
        }
        val targetPiggy = s.piggies.find { it.id == id } ?: s.activePiggy
        val prev = targetPiggy.saved
        val saved = prev + v
        val balance = s.balance.copy(start = s.balance.start - v)
        val next = s.piggies.map { if (it.id == targetPiggy.id) it.copy(saved = saved).withMove(v) else it }
        update { it.copy(balance = balance, piggies = next) }
        viewModelScope.launch { repo.saveBalance(balance); repo.savePiggies(next) }
        showToast(t("toast.addedToPiggy", "amount" to fmt(v, s.cur), "name" to targetPiggy.name), "success")
        if (targetPiggy.target > 0 && prev < targetPiggy.target && saved >= targetPiggy.target) {
            showToast(t("toast.goalComplete", "name" to targetPiggy.name), "success")
        }
        return true
    }

    /** Take part of a piggy bank back into the bank balance. */
    fun withdrawPiggy(id: String, amountStr: String): Boolean {
        val s = _state.value
        val v = amountStr.toDoubleOrNull()
        if (v == null || v <= 0) {
            showToast(t("toast.invalidAmount"), "error"); return false
        }
        val targetPiggy = s.piggies.find { it.id == id } ?: s.activePiggy
        if (v > targetPiggy.saved + 1e-9) {
            showToast(
                t("toast.piggyNotEnough", "name" to targetPiggy.name, "amount" to fmt(targetPiggy.saved, s.cur)),
                "error",
            ); return false
        }
        val balance = s.balance.copy(start = s.balance.start + v)
        val next = s.piggies.map {
            if (it.id == targetPiggy.id) it.copy(saved = (it.saved - v).coerceAtLeast(0.0)).withMove(-v) else it
        }
        update { it.copy(balance = balance, piggies = next) }
        viewModelScope.launch { repo.saveBalance(balance); repo.savePiggies(next) }
        showToast(t("toast.piggyWithdrew", "name" to targetPiggy.name, "amount" to fmt(v, s.cur)), "success")
        return true
    }

    fun breakPiggy(id: String) {
        val s = _state.value
        val targetPiggy = s.piggies.find { it.id == id } ?: s.activePiggy
        if (targetPiggy.saved <= 0) {
            showToast(t("toast.piggyEmpty", "name" to targetPiggy.name), "error"); return
        }
        confirm = ConfirmReq(
            title = t("confirm.breakPiggyTitle", "name" to targetPiggy.name),
            msg = t("confirm.breakPiggyMsg", "amount" to fmt(targetPiggy.saved, s.cur)),
            onConfirm = {
                /* Read the state as it is now, not when the dialog opened: an automation may
                   have changed the balance in between. */
                val now = _state.value
                val amt = now.piggies.find { it.id == targetPiggy.id }?.saved ?: 0.0
                dismissConfirm()
                if (amt > 0) {
                    val balance = now.balance.copy(start = now.balance.start + amt)
                    val next = now.piggies.map {
                        if (it.id == targetPiggy.id) it.copy(saved = 0.0).withMove(-amt) else it
                    }
                    update { it.copy(balance = balance, piggies = next) }
                    viewModelScope.launch { repo.saveBalance(balance); repo.savePiggies(next) }
                    showToast(
                        t("toast.piggyBroken", "name" to targetPiggy.name, "amount" to fmt(amt, now.cur)),
                        "success"
                    )
                }
            },
            onCancel = { dismissConfirm() },
        )
    }

    fun deletePiggy(id: String) {
        val s = _state.value
        if (s.piggies.size <= 1) {
            showToast(t("toast.cannotDeleteOnlyPiggy"), "error"); return
        }
        val targetPiggy = s.piggies.find { it.id == id } ?: return
        confirm = ConfirmReq(
            title = t("confirm.deletePiggyTitle", "name" to targetPiggy.name),
            msg = if (targetPiggy.saved > 0) t(
                "confirm.deletePiggyWithSavings",
                "amount" to fmt(targetPiggy.saved, s.cur)
            ) else t("confirm.deletePiggy", "name" to targetPiggy.name),
            onConfirm = {
                val now = _state.value
                val amt = now.piggies.find { it.id == id }?.saved ?: 0.0
                val balance =
                    if (amt > 0) now.balance.copy(start = now.balance.start + amt) else now.balance
                val next = now.piggies.filter { it.id != id }
                dismissConfirm()
                if (next.isNotEmpty()) {
                    val newActiveId = if (now.activePiggyId == id) next.first().id else now.activePiggyId
                    update { it.copy(balance = balance, piggies = next, activePiggyId = newActiveId) }
                    viewModelScope.launch { repo.saveBalance(balance); repo.savePiggies(next) }
                    showToast(t("toast.piggyDeleted", "name" to targetPiggy.name), "success")
                }
            },
            onCancel = { dismissConfirm() },
        )
    }

    fun updatePiggyTexture(id: String, texture: String?) {
        val s = _state.value
        val next = s.piggies.map { if (it.id == id) it.copy(texture = texture) else it }
        update { it.copy(piggies = next) }
        viewModelScope.launch { repo.savePiggies(next) }
    }

    fun updatePiggySound(id: String, soundId: String) {
        val s = _state.value
        val next = s.piggies.map { if (it.id == id) it.copy(soundId = soundId) else it }
        update { it.copy(piggies = next) }
        viewModelScope.launch { repo.savePiggies(next) }
    }

    /* ─── CRUD ─── */

    fun addExpense() {
        val s = _state.value
        val raw = amount.toDoubleOrNull() ?: return
        if (raw <= 0) return
        val cat = selCats.firstOrNull() ?: "food"
        /* In travel mode the typed figure is the foreign amount; `amount` always stores
           the home-currency equivalent so budgets and statistics stay comparable. */
        val abroad = s.travelActive && s.travelRate > 0
        val v = if (abroad) raw * s.travelRate else raw
        val entry = Expense(
            id = uid(),
            date = entryDate.ifEmpty { s.today },
            amount = v,
            categories = listOf(cat),
            category = cat,
            note = note.trim(),
            receipt = receipt,
            tags = if (abroad) cleanTags(tags + listOf("travel", s.travel.name)) else cleanTags(tags),
            currency = if (abroad) s.travel.currency else null,
            foreignAmount = if (abroad) raw else null,
        )
        val next = s.expenses + entry
        update { it.copy(expenses = next) }
        /* The capture this form was filled from is now logged (as edited). */
        val fromCapture = fromCaptureId?.let { setOf(it) }.orEmpty()
        dropCaptured(fromCapture)
        fromCaptureId = null
        amount = ""; note = ""; entryDate = todayKey(); receipt = null; tags = emptyList()
        val catName = s.cats.find { it.id == cat }?.label ?: cat
        showToast(
            if (abroad) t(
                "toast.loggedAbroad",
                "amount" to fmt(raw, s.travel.currency),
                "home" to fmt(v, s.cur),
                "category" to catName
            )
            else t("toast.logged", "amount" to fmt(v, s.cur), "category" to catName),
            "success"
        )
        viewModelScope.launch {
            if (fromCapture.isEmpty()) repo.saveExpenses(next) else repo.saveExpensesTakingCaptured(next, fromCapture)
        }
        checkBudgetAlerts()
    }

    fun startEdit(e: HistoryEntry) {
        editingId = e.id
        /* Show the foreign figure when editing an entry that was logged abroad. */
        val shown = if (e.currency != null && e.foreignAmount != null) e.foreignAmount else e.amount
        amount = if (shown % 1.0 == 0.0) shown.toLong().toString() else shown.toString()
        note = e.note
        selCats = entryCats(e).take(1).ifEmpty { listOf("food") } // single-select
        entryDate = e.date
        receipt = e.receipt
        tags = cleanTags(e.tags)
    }

    fun updateExpense() {
        val s = _state.value
        val id = editingId ?: return
        val raw = amount.toDoubleOrNull() ?: return
        if (raw <= 0) return
        val cat = selCats.firstOrNull() ?: "food"
        val next = s.expenses.map { cur ->
            if (cur.id != id) cur
            else {
                val abroad = cur.currency != null && cur.foreignAmount != null
                val v = if (abroad && s.travelRate > 0) raw * s.travelRate else raw
                val newDate = entryDate.ifEmpty { s.today }
                /* Moving a spread bill to another day moves its window with it. */
                val shift = if (cur.spreadDates() != null && newDate != cur.date)
                    runCatching { dayDiff(cur.date, newDate).toInt() }.getOrNull()
                else null
                cur.copy(
                    amount = v,
                    categories = listOf(cat),
                    category = cat,
                    note = note.trim(),
                    date = newDate,
                    receipt = receipt,
                    tags = cleanTags(tags),
                    foreignAmount = if (abroad) raw else cur.foreignAmount,
                    spreadFrom = if (shift != null) addDays(cur.spreadFrom!!, shift) else cur.spreadFrom,
                    spreadTo = if (shift != null) addDays(cur.spreadTo!!, shift) else cur.spreadTo,
                )
            }
        }
        update { it.copy(expenses = next) }
        cancelEdit()
        showToast(t("toast.spendUpdated"), "success")
        viewModelScope.launch { repo.saveExpenses(next) }
        checkBudgetAlerts()
    }

    fun cancelEdit() {
        fromCaptureId = null
        editingId = null; amount = ""; note = ""; entryDate = todayKey(); receipt = null; tags = emptyList()
    }

    fun removeExpense(id: String) {
        val s = _state.value
        val removed = s.expenses.find { it.id == id }
        val removedIndex = s.expenses.indexOfFirst { it.id == id }
        val next = s.expenses.filter { it.id != id }
        if (editingId == id) cancelEdit()
        update { it.copy(expenses = next) }
        viewModelScope.launch { repo.saveExpenses(next) }
        if (removed != null) showToast(t("toast.spendRemoved"), "info", ToastAction(t("toast.actionUndo")) {
            // Re-insert at the original index so undo preserves ordering.
            val current = _state.value.expenses.filter { it.id != id }.toMutableList()
            current.add(removedIndex.coerceIn(0, current.size), removed)
            update { it.copy(expenses = current) }
            viewModelScope.launch { repo.saveExpenses(current) }
            showToast(t("toast.restored"), "success")
            checkBudgetAlerts()
        })
        checkBudgetAlerts()
    }

    /**
     * Log my share of a split bill as an ordinary spend tagged "split", and remember the friends
     * on it for next time. Amounts are in the home currency. Returns false when there is nothing
     * to log.
     */
    fun addSplitShare(amount: Double, catId: String, note: String, friends: List<String>): Boolean {
        val s = _state.value
        if (amount <= 0.0) {
            showToast(t("split.noShare"), "error"); return false
        }
        val cat = catId.ifEmpty { s.categories.firstOrNull()?.id ?: "other" }
        val entry = Expense(
            id = uid(),
            date = s.today,
            amount = Math.round(amount * 100) / 100.0,
            categories = listOf(cat),
            category = cat,
            note = note.trim(),
            tags = cleanTags(listOf("split")),
        )
        val next = s.expenses + entry
        update { it.copy(expenses = next) }
        viewModelScope.launch { repo.saveExpenses(next) }
        rememberSplitFriends(friends)
        val catName = s.cats.find { it.id == cat }?.label ?: cat
        showToast(t("toast.logged", "amount" to fmt(entry.amount, s.cur), "category" to catName), "success")
        checkBudgetAlerts()
        return true
    }

    /** Keep the friends from a split at the front of the recent list (at most 12, no repeats). */
    fun rememberSplitFriends(friends: List<String>) {
        val clean = friends.map { it.trim() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) return
        updatePrefs { p ->
            p.copy(splitFriends = (clean + p.splitFriends).distinctBy { it.lowercase() }.take(12))
        }
    }

    fun duplicateExpense(id: String) {
        val s = _state.value
        val e = s.expenses.find { it.id == id } ?: return
        /* A copy is a plain one-day entry: the spread window belonged to the original bill. */
        val entry = e.copy(id = uid(), date = s.today, spreadFrom = null, spreadTo = null)
        val next = s.expenses + entry
        update { it.copy(expenses = next) }
        viewModelScope.launch { repo.saveExpenses(next) }
        showToast(t("toast.duplicated", "amount" to fmt(e.amount, s.cur)), "success")
    }

    fun saveCatBudgets(next: Map<String, Double>) {
        update { it.copy(catBudgets = next) }
        viewModelScope.launch { repo.saveCatBudgets(next) }
    }

    /* ─── Categories ─── */

    fun addCategory(name: String, glyph: String) {
        val s = _state.value
        val n = name.trim()
        if (n.isEmpty()) {
            showToast(t("toast.enterCategoryName"), "error"); return
        }
        val id = n.lowercase().replace(Regex("\\s+"), "-").replace(Regex("[^a-z0-9-]"), "")
        if (id.isEmpty() || s.cats.any { it.id == id }) {
            showToast(t("toast.invalidCategoryName"), "error"); return
        }
        val next = s.categories + Category(id, n, glyph.ifEmpty { "★" })
        val theme = s.theme.copy(catColors = s.theme.catColors + (id to "#7c8896"))
        update { it.copy(categories = next, theme = theme) }
        viewModelScope.launch { repo.saveCategories(next); repo.saveTheme(theme) }
        showToast(t("toast.categoryAdded", "name" to n), "success")
    }

    fun removeCategory(id: String) {
        val s = _state.value
        if (s.expenses.any { expCats(it).contains(id) }) {
            showToast(t("toast.cannotDeleteCategory"), "error"); return
        }
        val next = s.categories.filter { it.id != id }
        update { it.copy(categories = next) }
        viewModelScope.launch { repo.saveCategories(next) }
        if (selCats.contains(id)) {
            selCats = (selCats.filter { it != id }).ifEmpty { listOf(next.firstOrNull()?.id ?: "food") }
        }
        showToast(t("toast.categoryRemoved"))
    }

    /* ─── Theme ─── */

    fun applyPreset(key: String) {
        val preset = PRESETS[key] ?: return
        update { it.copy(theme = preset, savedTheme = null) }
        viewModelScope.launch { repo.saveTheme(preset); repo.saveSavedTheme(null) }
        showToast(t("toast.themeApplied", "name" to key.replaceFirstChar { it.uppercase() }), "success")
    }

    fun updateColor(k: String, v: String) {
        update { it.copy(theme = setThemeField(it.theme, k, v), savedTheme = null) }
        viewModelScope.launch { repo.saveTheme(_state.value.theme); repo.saveSavedTheme(null) }
    }

    fun updateCatColor(catId: String, v: String) {
        update { it.copy(theme = it.theme.copy(catColors = it.theme.catColors + (catId to v)), savedTheme = null) }
        viewModelScope.launch { repo.saveTheme(_state.value.theme); repo.saveSavedTheme(null) }
    }

    fun resetTheme() {
        update { it.copy(theme = DEFAULT_THEME, savedTheme = null) }
        viewModelScope.launch { repo.saveTheme(DEFAULT_THEME); repo.saveSavedTheme(null) }
        showToast(t("toast.themeReset"), "success")
    }

    /** Ending a trip changes nothing about the entries — confirm first so it isn't a surprise. */
    fun endTravel() {
        confirm = ConfirmReq(
            title = t("confirm.endTripTitle"),
            msg = t("confirm.endTripMsg"),
            onConfirm = {
                updatePrefs { it.copy(travel = it.travel.copy(active = false)) }
                dismissConfirm()
                showToast(t("toast.tripEnded"), "info")
            },
            onCancel = { dismissConfirm() },
        )
    }

    /**
     * Pulls the current market rate for the active trip. `auto` respects the user's
     * automatic-sync toggle. Refreshing only affects *future* entries: every logged spend
     * keeps the home-currency amount it was recorded with, so this never rewrites history.
     */
    fun refreshTravelRate(auto: Boolean = false) {
        val p = _state.value.prefs
        val tr = p.travel
        if (!tr.active || tr.currency.isBlank()) {
            rateStatus = ""
            return
        }
        if (auto && !tr.rateAuto) return
        rateStatus = "loading"
        viewModelScope.launch {
            val res = Fx.fetchRate(tr.currency, p.currency.ifEmpty { "MYR" })
            if (res == null) {
                rateStatus = "error"
                return@launch
            }
            val (rate, date) = res
            updatePrefs { it.copy(travel = it.travel.copy(rate = rate, rateUpdatedAt = date)) }
            rateStatus = if (date.isNotEmpty()) "ok:$date" else "ok"
        }
    }

    fun setLanguage(lang: String) = updatePrefs { it.copy(lang = lang) }

    private fun setThemeField(t: AppTheme, k: String, v: String): AppTheme = when (k) {
        "bg" -> t.copy(bg = v); "surface" -> t.copy(surface = v); "surface2" -> t.copy(surface2 = v)
        "text" -> t.copy(text = v); "textDim" -> t.copy(textDim = v); "textMuted" -> t.copy(textMuted = v)
        "border" -> t.copy(border = v); "borderStrong" -> t.copy(borderStrong = v)
        "accent" -> t.copy(accent = v); "accentFg" -> t.copy(accentFg = v)
        "negative" -> t.copy(negative = v); "warning" -> t.copy(warning = v); "positive" -> t.copy(positive = v)
        else -> t
    }

    fun isDark(theme: AppTheme): Boolean {
        val hex = theme.bg.removePrefix("#")
        if (hex.length != 6) return true
        val r = hex.substring(0, 2).toIntOrNull(16) ?: 0
        val g = hex.substring(2, 4).toIntOrNull(16) ?: 0
        val b = hex.substring(4, 6).toIntOrNull(16) ?: 0
        return (r * 0.299 + g * 0.587 + b * 0.114) < 128
    }

    fun toggleLightDark() {
        val s = _state.value
        if (s.savedTheme != null) {
            val saved = s.savedTheme!!
            update { it.copy(theme = saved, savedTheme = null) }
            viewModelScope.launch { repo.saveTheme(saved); repo.saveSavedTheme(null) }
            showToast(t("toast.restoredPreviousTheme"), "success")
            return
        }
        val target = if (isDark(s.theme)) PRESETS["paper"]!! else PRESETS["mono"]!!
        update { it.copy(theme = target, savedTheme = s.theme) }
        viewModelScope.launch { repo.saveTheme(target); repo.saveSavedTheme(s.theme) }
        showToast(if (isDark(s.theme)) t("toast.paperThemeApplied") else t("toast.monoThemeApplied"), "success")
    }

    /* ─── Prefs ─── */

    /** Count or leave out one "yyyy-MM" month in the "Saved to balance" figure. */
    fun toggleSavedMonth(month: String) = updatePrefs { p ->
        p.copy(
            savedMonthsExcluded = if (month in p.savedMonthsExcluded) p.savedMonthsExcluded - month
            else p.savedMonthsExcluded + month
        )
    }

    fun updatePrefs(f: (Prefs) -> Prefs) {
        val next = f(_state.value.prefs)
        update { it.copy(prefs = next) }
        viewModelScope.launch { repo.savePrefs(next) }
    }

    /* ─── Wallpaper & Notifications ─── */

    fun setWallpaperFromUri(context: android.content.Context, uri: android.net.Uri) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val mime = context.contentResolver.getType(uri)
                if (mime?.startsWith("image/") != true) {
                    showToast(t("toast.chooseImageFile"), "error")
                    return@launch
                }
                val inputStream = context.contentResolver.openInputStream(uri) ?: return@launch
                val ext = "jpg"
                val file = java.io.File(context.filesDir, "wallpaper_${System.currentTimeMillis()}.$ext")
                context.filesDir.listFiles { _, name -> name.startsWith("wallpaper_") }?.forEach { it.delete() }

                inputStream.use { input ->
                    file.outputStream().use { out ->
                        input.copyTo(out)
                    }
                }
                val path = file.absolutePath
                updatePrefs { it.copy(wallpaper = path) }
                showToast(t("toast.wallpaperSet"), "success")
            } catch (e: Exception) {
                showToast(t("toast.wallpaperSetFailed"), "error")
            }
        }
    }

    fun setWallpaperPreset(mode: String) {
        updatePrefs { it.copy(wallpaper = mode) }
    }

    fun clearWallpaper(context: android.content.Context) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            context.filesDir.listFiles { _, name -> name.startsWith("wallpaper_") }?.forEach { it.delete() }
            updatePrefs { it.copy(wallpaper = null) }
            showToast(t("toast.wallpaperRemoved"), "success")
        }
    }

    /* ─── Receipt photos ─── */

    /** Decode, downscale and attach [uri] as the pending expense's receipt. */
    fun setReceiptFromUri(context: android.content.Context, uri: android.net.Uri) {
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@runCatching null
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: return@runCatching null
                    bitmapToReceiptDataUrl(bmp)
                }.getOrNull()
            }
            if (data != null) {
                receipt = data
                showToast(t("toast.receiptAttached"), "success")
            } else {
                showToast(t("toast.receiptReadFailed"), "error")
            }
        }
    }

    fun clearReceipt() {
        receipt = null
    }

    fun updateWallpaperDim(dim: Int) {
        updatePrefs { it.copy(wallpaperDim = dim.coerceIn(0, 90)) }
    }

    fun updateWallBlur(blur: Int) {
        updatePrefs { it.copy(wallBlur = blur.coerceIn(0, 20)) }
    }

    fun toggleNotifications(enabled: Boolean, context: android.content.Context) {
        updatePrefs { it.copy(notificationsEnabled = enabled) }
        if (enabled) {
            NotificationHelper.scheduleDailyReminder(
                context,
                _state.value.prefs.reminderHour,
                _state.value.prefs.reminderMinute
            )
            showToast(t("toast.remindersOn"), "success")
        } else {
            NotificationHelper.cancelDailyReminder(context)
            showToast(t("toast.remindersOff"), "info")
        }
    }

    fun setReminderTime(hour: Int, minute: Int, context: android.content.Context) {
        updatePrefs { it.copy(reminderHour = hour, reminderMinute = minute) }
        if (_state.value.prefs.notificationsEnabled) {
            NotificationHelper.scheduleDailyReminder(context, hour, minute)
            showToast(t("toast.reminderTimeUpdated"), "success")
        }
    }

    fun toggleBudgetAlerts(enabled: Boolean) {
        updatePrefs { it.copy(budgetAlertsEnabled = enabled) }
        showToast(if (enabled) t("toast.budgetAlertsEnabled") else t("toast.budgetAlertsDisabled"), "info")
    }

    /* ─── Budget alerts (80% / 100%, once per period) ─── */

    /**
     * Fire notifications when the monthly budget or a per-category budget crosses 80%
     * and 100%. Each threshold fires at most once per period (the period is recorded
     * alongside the fired set), and the OS permission is respected inside
     * [NotificationHelper.showBudgetAlert].
     */
    private fun checkBudgetAlerts() {
        val s = _state.value
        if (!s.prefs.budgetAlertsEnabled) return
        val settings = s.settings ?: return
        if (s.effectiveMonthlyBudget <= 0 && s.catBudgets.isEmpty()) return
        val period = settings.startDate
        val context = repo.appContext
        viewModelScope.launch {
            val stored = repo.getBudgetAlerts()
            val fired = if (stored.period == period) stored.fired.toMutableSet() else mutableSetOf()
            val newlyCrossed = mutableListOf<Pair<String, String>>() // title to message

            fun check(id: String, label: String, spent: Double, budget: Double, isMonthly: Boolean) {
                if (budget <= 0) return
                val pct = spent / budget * 100
                for (threshold in listOf(80, 100)) {
                    if (pct + 0.0001 >= threshold && fired.add("$id:$threshold")) {
                        val scopeLabel = if (isMonthly) t("toast.monthlyBudget") else label
                        val title = if (threshold >= 100) t("toast.budgetExceeded") else t("toast.budgetAlert80")
                        newlyCrossed.add(
                            title to t(
                                "toast.budgetUsed",
                                "scope" to scopeLabel,
                                "spent" to fmt(spent, s.cur),
                                "budget" to fmt(budget, s.cur)
                            )
                        )
                    }
                }
            }

            if (s.effectiveMonthlyBudget > 0) {
                check("monthly", t("toast.thisMonth"), s.periodSpent, s.effectiveMonthlyBudget, true)
            }
            s.catBudgets.forEach { (catId, budget) ->
                val label = s.cats.find { it.id == catId }?.label ?: catId
                val spent = s.expenses
                    .filter { it.date >= period && it.date <= s.today && expCats(it).contains(catId) }
                    .sumOf { it.amount }
                check("cat:$catId", label, spent, budget, false)
            }

            if (newlyCrossed.isNotEmpty()) {
                repo.saveBudgetAlerts(BudgetAlertState(period, fired.toList()))
                newlyCrossed.forEach { (title, msg) ->
                    NotificationHelper.showBudgetAlert(context, title, msg)
                }
            }
        }
    }

    /* ─── Monthly insights (month-over-month) ─── */

    /** Calendar-month comparison of spending, derived here rather than in the composable. */
    fun insights(s: LedgerState): InsightsData {
        val today = parseDateOrNull(s.today) ?: LocalDate.now()
        val monthStart = firstOfMonthKey(today)
        val daysElapsed = today.dayOfMonth
        val daysTotal = daysInMonth(today)
        val prevMonth = today.withDayOfMonth(1).minusMonths(1)
        val prevStart = prevMonth.withDayOfMonth(1).toString()
        val prevEnd = prevMonth.withDayOfMonth(prevMonth.lengthOfMonth()).toString()

        val thisExp = s.expenses.filter { it.date >= monthStart && it.date <= s.today }
        val lastExp = s.expenses.filter { it.date >= prevStart && it.date <= prevEnd }
        val thisMonth = thisExp.sumOf { it.amount }
        val lastMonth = lastExp.sumOf { it.amount }
        val changePct = if (lastMonth > 0) (thisMonth - lastMonth) / lastMonth * 100 else null

        val thisByCat = thisExp.groupBy { expCats(it).firstOrNull() ?: "other" }
            .mapValues { (_, v) -> v.sumOf { it.amount } }
        val lastByCat = lastExp.groupBy { expCats(it).firstOrNull() ?: "other" }
            .mapValues { (_, v) -> v.sumOf { it.amount } }
        val biggestCatId = (thisByCat.keys + lastByCat.keys)
            .maxByOrNull { abs((thisByCat[it] ?: 0.0) - (lastByCat[it] ?: 0.0)) }
        val biggestDelta = biggestCatId?.let { (thisByCat[it] ?: 0.0) - (lastByCat[it] ?: 0.0) } ?: 0.0
        val biggestLabel = biggestCatId?.let { id -> s.cats.find { it.id == id }?.label ?: id }

        /* Spread bills are paid once, not every day: they stay in the month's totals, but the
           daily average, the month-end projection and best/worst day use day-to-day spending
           only, with the bills added back to the projection once rather than per day. */
        val (bills, everyday) = thisExp.partition { it.spreadDates() != null }
        val billsThisMonth = bills.sumOf { it.amount }
        val avgPerDay = if (daysElapsed > 0) everyday.sumOf { it.amount } / daysElapsed else 0.0
        val byDay = everyday.groupBy { it.date }.mapValues { (_, v) -> v.sumOf { it.amount } }

        return InsightsData(
            thisMonth = thisMonth,
            lastMonth = lastMonth,
            changePct = changePct,
            biggestCategoryLabel = if (biggestDelta != 0.0) biggestLabel else null,
            biggestCategoryDelta = biggestDelta,
            avgPerDay = avgPerDay,
            daysElapsed = daysElapsed,
            projected = avgPerDay * daysTotal + billsThisMonth,
            monthlyBudget = s.effectiveMonthlyBudget,
            bestDay = byDay.minByOrNull { it.value }?.toPair(),
            worstDay = byDay.maxByOrNull { it.value }?.toPair(),
        )
    }

    fun testReminderNotification(context: android.content.Context) {
        NotificationHelper.showDailyReminder(context)
        showToast(t("toast.testNotificationSent"), "success")
    }

    fun toggleGlass(enabled: Boolean) {
        updatePrefs { it.copy(glassEnabled = enabled) }
        showToast(if (enabled) t("toast.glassEnabled") else t("toast.glassDisabled"), "info")
    }

    fun updateGlassBlur(blur: Int) {
        updatePrefs { it.copy(glassBlur = blur.coerceIn(0, 24)) }
    }

    fun updateGlassBarBlur(blur: Int) {
        updatePrefs { it.copy(glassBarBlur = blur.coerceIn(0, 24)) }
    }

    fun updateGlassOpacity(opacity: Int) {
        updatePrefs { it.copy(glassOpacity = opacity.coerceIn(20, 100)) }
    }

    fun updateGlassBarOpacity(opacity: Int) {
        updatePrefs { it.copy(glassBarOpacity = opacity.coerceIn(0, 100)) }
    }

    fun updateGlassInnerOpacity(opacity: Int) {
        updatePrefs { it.copy(glassInnerOpacity = opacity.coerceIn(0, 100)) }
    }

    fun updateGlassRefraction(refraction: Int) {
        updatePrefs { it.copy(glassRefraction = refraction.coerceIn(0, 40)) }
    }

    fun updateGlassRefractionHeight(height: Int) {
        updatePrefs { it.copy(glassRefractionHeight = height.coerceIn(0, 40)) }
    }

    fun updateGlassChromaticAberration(amount: Int) {
        updatePrefs { it.copy(glassChromaticAmount = amount.coerceIn(0, 100)) }
    }

    /* ─── Clear all ─── */

    fun clearAll() {
        val s = _state.value
        confirm = ConfirmReq(
            title = t("confirm.clearAllTitle"),
            msg = t("confirm.clearAllMsg"),
            onConfirm = {
                val freshPiggy = Piggy()
                update {
                    it.copy(
                        expenses = emptyList(),
                        settings = null,
                        categories = defaultCategories(),
                        catBudgets = emptyMap(),
                        topUps = emptyList(),
                        balance = Balance(0.0),
                        piggy = freshPiggy,
                        piggies = listOf(freshPiggy),
                        activePiggyId = freshPiggy.id,
                        recurring = emptyList()
                    )
                }
                viewModelScope.launch {
                    repo.saveExpenses(emptyList()); repo.saveSettings(null); repo.saveCategories(defaultCategories())
                    repo.saveCatBudgets(emptyMap()); repo.saveTopUps(emptyList()); repo.saveBalance(Balance(0.0))
                    repo.savePiggies(listOf(freshPiggy)); repo.saveRecurring(emptyList())
                }
                dismissConfirm()
                showToast(t("toast.allDataCleared"), "success")
            },
            onCancel = { dismissConfirm() },
        )
    }

    /* ─── Backup (JSON + CSV, same formats as the web app) ─── */

    fun exportJson(): String = buildJsonObject {
        put("type", "ledger-backup")
        put("version", 6)
        put("exportedAt", java.time.OffsetDateTime.now().toString())
        val s = _state.value
        put("settings", s.settings?.let { json.encodeToJsonElement(it) } ?: JsonNull)
        put("expenses", json.encodeToJsonElement(s.expenses))
        put("categories", json.encodeToJsonElement(s.categories))
        put("catBudgets", json.encodeToJsonElement(s.catBudgets))
        put("topUps", json.encodeToJsonElement(s.topUps))
        put("balance", json.encodeToJsonElement(s.balance))
        put("piggy", json.encodeToJsonElement(s.piggies.firstOrNull() ?: Piggy()))
        put("piggies", json.encodeToJsonElement(s.piggies))
        put("recurring", json.encodeToJsonElement(s.recurring))
        /* Device-only prefs stay out: an import keeps the phone's own anyway, and taught patterns
           hold real alert text. */
        put("prefs", json.encodeToJsonElement(s.prefs.copy(
            captureApps = emptyList(), captureLearning = emptyList(), captureTemplates = emptyList(), splitFriends = emptyList(),
        )))
    }.toString()

    fun exportCsv(): String {
        val s = _state.value
        val rows = mutableListOf<List<String>>(listOf("Date", "Amount", "Currency", "Category", "Note"))
        val sorted = s.expenses.sortedWith(compareBy({ it.date }, { it.id }))
        for (e in sorted) {
            val catL = expCats(e).map { id -> s.cats.find { it.id == id }?.label ?: id }.joinToString(" + ")
            rows.add(listOf(e.date, "%.2f".format(e.amount), s.cur, catL, e.note.replace("\"", "\"\"")))
        }
        return rows.joinToString("\n") { row -> row.joinToString(",") { cell -> "\"$cell\"" } }
    }

    /** Import a web/Android backup JSON. Returns an error message, or null on success. */
    fun importData(raw: String): String? {
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return t("toast.importInvalidBackup")
        if (obj["expenses"] !is JsonArray) return t("toast.importInvalidBackup")
        val s = _state.value

        // Older/corrupted exports occasionally mangle the category key (e.g. "category'");
        // repair it so the expense still imports with its category.
        val expensesArr = obj["expenses"] as JsonArray
        val normalizedExpenses = JsonArray(expensesArr.map { normalizeExpenseElement(it) })
        val newExpenses = runCatching { json.decodeFromJsonElement<List<Expense>>(normalizedExpenses) }
            .getOrElse { return t("toast.importReadFailed", "detail" to it.message) }
        val finalExpenses = com.ledger.app.data.normalizeExpenses(newExpenses)

        var settings = s.settings
        obj["settings"]?.let { el ->
            if (el !is JsonNull && el is JsonObject &&
                el["monthlyBudget"] is JsonPrimitive && el["periodDays"] is JsonPrimitive && el["startDate"] is JsonPrimitive
            ) {
                settings = runCatching { json.decodeFromJsonElement<Settings>(el) }.getOrNull()
                    ?.let { sanitizeSettings(it) } ?: s.settings
            }
        }

        var categories = s.categories
        obj["categories"]?.let { el ->
            if (el is JsonArray) categories =
                runCatching { json.decodeFromJsonElement<List<Category>>(el) }.getOrNull() ?: s.categories
        }

        var catBudgets = s.catBudgets
        obj["catBudgets"]?.let { el ->
            if (el is JsonObject) catBudgets =
                runCatching { json.decodeFromJsonElement<Map<String, Double>>(el) }.getOrNull() ?: s.catBudgets
        }

        var topUps = s.topUps
        obj["topUps"]?.let { el ->
            if (el is JsonArray) topUps =
                runCatching { json.decodeFromJsonElement<List<TopUp>>(el) }.getOrNull() ?: s.topUps
        }

        var balance = s.balance
        obj["balance"]?.let { el ->
            if (el is JsonObject && el["start"] is JsonPrimitive) balance =
                runCatching { json.decodeFromJsonElement<Balance>(el) }.getOrNull() ?: s.balance
        }

        var piggies = s.piggies
        obj["piggies"]?.let { el ->
            if (el is JsonArray) piggies =
                runCatching { json.decodeFromJsonElement<List<Piggy>>(el) }.getOrNull() ?: s.piggies
        } ?: obj["piggy"]?.let { el ->
            if (el is JsonObject && el["target"] is JsonPrimitive && el["saved"] is JsonPrimitive) {
                val single = runCatching { json.decodeFromJsonElement<Piggy>(el) }.getOrNull()
                if (single != null) piggies = listOf(single)
            }
        }
        val piggy = piggies.firstOrNull() ?: Piggy()

        var recurring = s.recurring
        obj["recurring"]?.let { el ->
            if (el is JsonArray) recurring =
                runCatching { json.decodeFromJsonElement<List<Rule>>(el) }.getOrNull()?.let(::spendRules) ?: s.recurring
        }

        /* Prefs merge — imported keys win, missing keys keep current values. */
        var prefs = s.prefs
        obj["prefs"]?.let { el ->
            if (el is JsonObject) {
                val p = runCatching { json.decodeFromJsonElement<Prefs>(el) }.getOrNull()
                if (p != null) {
                    runCatching {
                        prefs = prefs.copy(
                            /* Every key the backup actually carries wins; keys it does not carry
                               keep the current value, so an older or partial backup (or one from
                               before a setting existed) can't reset anything. A full backup
                               restores the whole of Prefs — the previous version copied only
                               twelve fields, silently dropping language, travel, streaks and
                               every appearance setting on import. */
                            currency = if (el.containsKey("currency")) p.currency else prefs.currency,
                            compact = if (el.containsKey("compact")) p.compact else prefs.compact,
                            pieThickness = if (el.containsKey("pieThickness")) p.pieThickness else prefs.pieThickness,
                            pieGap = if (el.containsKey("pieGap")) p.pieGap else prefs.pieGap,
                            groupHistory = if (el.containsKey("groupHistory")) p.groupHistory else prefs.groupHistory,
                            trendStyle = if (el.containsKey("trendStyle")) p.trendStyle else prefs.trendStyle,
                            heatColors = if (el.containsKey("heatColors")) p.heatColors else prefs.heatColors,
                            font = if (el.containsKey("font")) p.font else prefs.font,
                            cardOrder = if (el.containsKey("cardOrder") && p.cardOrder.isNotEmpty())
                                p.cardOrder else prefs.cardOrder,
                            balancesEnabled = if (el.containsKey("balancesEnabled")) p.balancesEnabled
                            else prefs.balancesEnabled,
                            overspendFromBalance = if (el.containsKey("overspendFromBalance"))
                                p.overspendFromBalance else prefs.overspendFromBalance,
                            savedMonthsExcluded = if (el.containsKey("savedMonthsExcluded"))
                                p.savedMonthsExcluded else prefs.savedMonthsExcluded,
                            heroMode = if (el.containsKey("heroMode")) p.heroMode else prefs.heroMode,
                            wallpaper = if (el.containsKey("wallpaper")) p.wallpaper else prefs.wallpaper,
                            wallpaperDim = if (el.containsKey("wallpaperDim")) p.wallpaperDim else prefs.wallpaperDim,
                            wallBlur = if (el.containsKey("wallBlur")) p.wallBlur else prefs.wallBlur,
                            notificationsEnabled = if (el.containsKey("notificationsEnabled"))
                                p.notificationsEnabled else prefs.notificationsEnabled,
                            reminderHour = if (el.containsKey("reminderHour")) p.reminderHour else prefs.reminderHour,
                            reminderMinute = if (el.containsKey("reminderMinute")) p.reminderMinute
                            else prefs.reminderMinute,
                            budgetAlertsEnabled = if (el.containsKey("budgetAlertsEnabled"))
                                p.budgetAlertsEnabled else prefs.budgetAlertsEnabled,
                            appLockEnabled = if (el.containsKey("appLockEnabled")) p.appLockEnabled
                            else prefs.appLockEnabled,
                            glassEnabled = if (el.containsKey("glassEnabled")) p.glassEnabled else prefs.glassEnabled,
                            glassScreens = if (el.containsKey("glassScreens")) p.glassScreens else prefs.glassScreens,
                            glassScreensInside = if (el.containsKey("glassScreensInside"))
                                p.glassScreensInside else prefs.glassScreensInside,
                            glassBlur = if (el.containsKey("glassBlur")) p.glassBlur else prefs.glassBlur,
                            glassBarBlur = if (el.containsKey("glassBarBlur")) p.glassBarBlur else prefs.glassBarBlur,
                            glassOpacity = if (el.containsKey("glassOpacity")) p.glassOpacity else prefs.glassOpacity,
                            glassBarOpacity = if (el.containsKey("glassBarOpacity")) p.glassBarOpacity
                            else prefs.glassBarOpacity,
                            glassBar = if (el.containsKey("glassBar")) p.glassBar else prefs.glassBar,
                            leftHanded = if (el.containsKey("leftHanded")) p.leftHanded else prefs.leftHanded,
                            glassRefraction = if (el.containsKey("glassRefraction")) p.glassRefraction
                            else prefs.glassRefraction,
                            glassRefractionHeight = if (el.containsKey("glassRefractionHeight"))
                                p.glassRefractionHeight else prefs.glassRefractionHeight,
                            glassChromaticAmount = if (el.containsKey("glassChromaticAmount"))
                                p.glassChromaticAmount else prefs.glassChromaticAmount,
                            glassInnerOpacity = if (el.containsKey("glassInnerOpacity")) p.glassInnerOpacity
                            else prefs.glassInnerOpacity,
                            edgeBlur = if (el.containsKey("edgeBlur")) p.edgeBlur else prefs.edgeBlur,
                            lang = if (el.containsKey("lang")) p.lang else prefs.lang,
                            widgetDark = if (el.containsKey("widgetDark")) p.widgetDark else prefs.widgetDark,
                            travel = if (el.containsKey("travel")) p.travel else prefs.travel,
                        )
                    }
                }
            }
        }

        update {
            it.copy(
                settings = settings, expenses = finalExpenses, categories = categories,
                catBudgets = catBudgets, topUps = topUps, balance = balance,
                piggy = piggy, piggies = piggies, activePiggyId = piggy.id,
                recurring = recurring, prefs = prefs,
            )
        }
        viewModelScope.launch {
            repo.saveSettings(settings); repo.saveExpenses(finalExpenses); repo.saveCategories(categories)
            repo.saveCatBudgets(catBudgets); repo.saveTopUps(topUps); repo.saveBalance(balance)
            repo.savePiggies(piggies); repo.saveRecurring(recurring); repo.savePrefs(prefs)
        }
        showToast(t("toast.restoredEntries", "count" to finalExpenses.size), "success")
        checkBudgetAlerts()
        return null
    }

    /* ─── Cloud sync (Firebase + Google Auth) ─── */

    private fun initFirebaseSync() {
        if (!FirebaseConfig.isConfigured) return
        val auth = FirebaseManager.getAuth(repo.appContext) ?: return
        authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            val authUser = if (user != null) {
                AuthUser(
                    uid = user.uid,
                    name = user.displayName,
                    email = user.email,
                    photoUrl = user.photoUrl?.toString()
                )
            } else null

            _state.value = _state.value.copy(
                authUser = authUser,
                syncError = if (authUser == null) false else _state.value.syncError,
                syncErrorMsg = if (authUser == null) "" else _state.value.syncErrorMsg
            )

            if (authUser != null) {
                attachFirestoreListener(authUser.uid)
            } else {
                detachFirestoreListener()
                syncedUid = null
                lastPushedJson = null
            }
        }
        auth.addAuthStateListener(authListener!!)
    }

    private fun attachFirestoreListener(uid: String) {
        detachFirestoreListener()
        // Switching accounts must not reuse the previous account's dedupe state.
        if (syncedUid != uid) lastPushedJson = null
        val db = FirebaseManager.getFirestore(repo.appContext) ?: return
        try {
            snapshotListener = db.collection("ledger").document(uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        Log.w("LedgerViewModel", "Sync listener error", error)
                        _state.value = _state.value.copy(
                            syncError = true,
                            syncErrorMsg = error.localizedMessage ?: t("toast.syncError")
                        )
                        return@addSnapshotListener
                    }

                    if (snapshot != null && snapshot.exists()) {
                        val data = snapshot.data ?: emptyMap<String, Any?>()
                        viewModelScope.launch {
                            val last = repo.getLastSync(uid)
                            val local = _state.value
                            val localHasData =
                                local.settings != null || local.expenses.isNotEmpty() || local.topUps.isNotEmpty()
                            val rawExpenses = data["expenses"] as? List<*>
                            val rawTopUps = data["topUps"] as? List<*>
                            val cloudLooksDefault =
                                rawExpenses.isNullOrEmpty() && rawTopUps.isNullOrEmpty() && data["settings"] == null

                            val at = snapshot.get("updatedAt")
                            val remoteAt = when (at) {
                                is com.google.firebase.Timestamp -> at.toDate().time
                                is Number -> at.toLong()
                                else -> 0L
                            }

                            // If the user is on the intro screen (no local settings yet) and the
                            // cloud doc has a real save, load it immediately so the intro auto-closes.
                            val cloudHasSettings = data["settings"] != null
                            val localSettingsNull = _state.value.settings == null
                            if (cloudHasSettings && localSettingsNull) {
                                applyRemote(data)
                                repo.setLastSync(uid, remoteAt)
                                _state.value = _state.value.copy(
                                    lastSyncedAt = remoteAt,
                                    syncError = false,
                                    syncErrorMsg = ""
                                )
                                showToast(t("toast.syncedFromCloud"), "success")
                            } else if (remoteAt > last) {
                                if (cloudLooksDefault && localHasData) {
                                    pushSync(uid)
                                } else {
                                    applyRemote(data)
                                    repo.setLastSync(uid, remoteAt)
                                    _state.value = _state.value.copy(
                                        lastSyncedAt = remoteAt,
                                        syncError = false,
                                        syncErrorMsg = ""
                                    )
                                    if (last == 0L) {
                                        showToast(t("toast.syncedFromCloud"), "success")
                                    }
                                }
                            } else if (remoteAt == 0L) {
                                if (cloudLooksDefault || localHasData) {
                                    safePushSync(uid)
                                } else {
                                    applyRemote(data)
                                }
                            } else if (remoteAt < last) {
                                safePushSync(uid)
                            }
                        }
                    } else {
                        safePushSync(uid)
                    }
                    syncedUid = uid
                }
        } catch (e: Exception) {
            Log.w("LedgerViewModel", "Sync subscribe failed", e)
            _state.value = _state.value.copy(
                syncError = true,
                syncErrorMsg = e.localizedMessage ?: t("toast.syncSubscribeFailed")
            )
        }
    }

    private fun detachFirestoreListener() {
        snapshotListener?.remove()
        snapshotListener = null
    }

    private suspend fun applyRemote(data: Map<String, Any?>) {
        try {
            val parsed = FirebaseSyncSerializer.parseRemote(data, _state.value.prefs, _state.value.theme)
            var s = _state.value

            parsed.expenses?.let {
                val norm = com.ledger.app.data.normalizeExpenses(it)
                s = s.copy(expenses = norm)
                repo.saveExpenses(norm)
            }
            parsed.topUps?.let {
                s = s.copy(topUps = it)
                repo.saveTopUps(it)
            }
            parsed.balance?.let {
                s = s.copy(balance = it)
                repo.saveBalance(it)
            }
            parsed.piggies?.let {
                val activeId = if (it.any { p -> p.id == s.activePiggyId }) s.activePiggyId else it.first().id
                s = s.copy(piggies = it, piggy = it.first(), activePiggyId = activeId)
                repo.savePiggies(it)
            }
            parsed.recurring?.let(::spendRules)?.let {
                s = s.copy(recurring = it)
                repo.saveRecurring(it)
            }
            parsed.settings?.let {
                val safe = sanitizeSettings(it)
                s = s.copy(settings = safe)
                repo.saveSettings(safe)
            }
            parsed.categories?.let {
                s = s.copy(categories = it)
                repo.saveCategories(it)
            }
            parsed.catBudgets?.let {
                s = s.copy(catBudgets = it)
                repo.saveCatBudgets(it)
            }
            parsed.prefs?.let {
                s = s.copy(prefs = it)
                repo.savePrefs(it)
            }
            parsed.theme?.let {
                s = s.copy(theme = it)
                repo.saveTheme(it)
            }
            if (parsed.hasSavedThemeKey) {
                s = s.copy(savedTheme = parsed.savedTheme)
                repo.saveSavedTheme(parsed.savedTheme)
            }

            _state.value = computeDerived(s.withCaptureLists())
            checkBudgetAlerts()
        } catch (e: Exception) {
            Log.w("LedgerViewModel", "applyRemote failed", e)
        }
    }

    fun pushSync(targetUid: String? = null) {
        val uid = targetUid ?: _state.value.authUser?.uid ?: return
        val db = FirebaseManager.getFirestore(repo.appContext) ?: return
        try {
            val s = _state.value
            val payload = FirebaseSyncSerializer.buildPayload(
                expenses = s.expenses,
                topUps = s.topUps,
                balance = s.balance,
                piggies = s.piggies,
                recurring = s.recurring,
                settings = s.settings,
                categories = s.categories,
                catBudgets = s.catBudgets,
                prefs = s.prefs,
                theme = s.theme,
                savedTheme = s.savedTheme
            )

            val jsonStr = payload.toString()
            if (jsonStr == lastPushedJson) return
            lastPushedJson = jsonStr

            val writePayload = payload.toMutableMap()
            writePayload["updatedAt"] = FieldValue.serverTimestamp()

            db.collection("ledger").document(uid).set(writePayload)
                .addOnSuccessListener {
                    val now = System.currentTimeMillis()
                    viewModelScope.launch {
                        repo.setLastSync(uid, now)
                    }
                    _state.value = _state.value.copy(
                        syncError = false,
                        syncErrorMsg = "",
                        lastSyncedAt = now
                    )
                }
                .addOnFailureListener { e ->
                    Log.w("LedgerViewModel", "Sync push failed", e)
                    // The write didn't land — clear the dedupe marker so the same
                    // payload is retried instead of being skipped forever.
                    lastPushedJson = null
                    _state.value = _state.value.copy(
                        syncError = true,
                        syncErrorMsg = e.localizedMessage ?: t("toast.syncPushFailed")
                    )
                }
        } catch (e: Exception) {
            Log.w("LedgerViewModel", "Sync push failed", e)
            _state.value = _state.value.copy(
                syncError = true,
                syncErrorMsg = e.localizedMessage ?: t("toast.syncPushFailed")
            )
        }
    }

    private fun safePushSync(uid: String) {
        val now = System.currentTimeMillis()
        if (now - lastSyncPushTime < 3000L) return
        lastSyncPushTime = now
        pushSync(uid)
    }

    private fun triggerDebouncedPush() {
        // A corrupt local blob is left untouched — never push defaults over it.
        if (_state.value.dataCorrupt) return
        val user = _state.value.authUser ?: return
        if (syncedUid != user.uid) return
        pushJob?.cancel()
        pushJob = viewModelScope.launch {
            delay(1500L)
            pushSync(user.uid)
        }
    }

    fun manualSync() {
        val user = _state.value.authUser
        if (user == null) {
            showToast(t("toast.signInToSync"), "info")
            return
        }
        showToast(t("toast.syncing"), "info")
        lastPushedJson = null // Force push
        pushSync(user.uid)
    }

    fun signInGoogle(activity: Activity, launcher: ActivityResultLauncher<Intent>? = null) {
        if (!FirebaseConfig.isConfigured) {
            showToast(t("toast.syncNotConfigured"), "error")
            return
        }
        if (!FirebaseManager.init(activity)) {
            showToast(t("toast.firebaseLoadFailed"), "error")
            return
        }

        if (FirebaseConfig.webClientId.isNotBlank() && launcher != null) {
            try {
                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestIdToken(FirebaseConfig.webClientId)
                    .requestEmail()
                    .build()
                val client = GoogleSignIn.getClient(activity, gso)
                launcher.launch(client.signInIntent)
                return
            } catch (e: Exception) {
                Log.w("LedgerViewModel", "GoogleSignIn launch failed, falling back to OAuth provider", e)
            }
        }

        launchOAuthProvider(activity)
    }

    fun launchOAuthProvider(activity: Activity) {
        if (!FirebaseManager.init(activity)) {
            showToast(t("toast.firebaseLoadFailed"), "error")
            return
        }

        val auth = FirebaseAuth.getInstance()
        val provider = OAuthProvider.newBuilder("google.com")
            .addCustomParameter("prompt", "select_account")
            .build()

        val pendingResultTask = auth.pendingAuthResult
        if (pendingResultTask != null) {
            pendingResultTask
                .addOnSuccessListener {
                    showToast(t("toast.signedIn"), "success")
                }
                .addOnFailureListener { e ->
                    handleAuthError(e)
                }
        } else {
            auth.startActivityForSignInWithProvider(activity, provider)
                .addOnSuccessListener {
                    showToast(t("toast.signedIn"), "success")
                }
                .addOnFailureListener { e ->
                    handleAuthError(e)
                }
        }
    }

    fun signInWithGoogleToken(idToken: String) {
        val auth = FirebaseAuth.getInstance()
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        auth.signInWithCredential(credential)
            .addOnSuccessListener {
                showToast(t("toast.signedIn"), "success")
            }
            .addOnFailureListener { e ->
                handleAuthError(e)
            }
    }

    private fun handleAuthError(e: Exception) {
        val msg = e.localizedMessage ?: ""
        if (msg.contains("cancelled", ignoreCase = true) || msg.contains("canceled", ignoreCase = true) || msg.contains(
                "12501"
            ) || msg.contains("closed", ignoreCase = true)
        ) {
            showToast(t("toast.signInCancelled"), "info")
        } else if (msg.contains("INVALID APP ID", ignoreCase = true) || msg.contains(
                "INVALID_APP_ID",
                ignoreCase = true
            )
        ) {
            showToast(
                t("toast.firebaseAndroidAppMissing"),
                "error"
            )
        } else {
            showToast(msg.ifEmpty { t("toast.signInFailed") }, "error")
        }
    }

    fun signOutGoogle() {
        try {
            FirebaseAuth.getInstance().signOut()
            showToast(t("toast.signedOut"), "info")
        } catch (e: Exception) {
            showToast(t("toast.signOutFailed"), "error")
        }
    }

    override fun onCleared() {
        super.onCleared()
        detachFirestoreListener()
        authListener?.let {
            FirebaseAuth.getInstance().removeAuthStateListener(it)
        }
    }

    /* ─── Toast & confirm ─── */

    fun showToast(msg: String, type: String = "info", action: ToastAction? = null) {
        val id = System.currentTimeMillis()
        toast = ToastMsg(id, msg, type, action)
        viewModelScope.launch {
            delay(if (action != null) 6000 else 3500)
            if (toast?.id == id) toast = null
        }
    }

    fun dismissToast() {
        toast = null
    }

    fun runToastAction() {
        toast?.action?.run()
        toast = null
    }

    fun dismissConfirm() {
        confirm = null
    }
}

/**
 * Repairs expense elements from older/corrupted exports: if the `category` key
 * is missing but a mangled variant exists (e.g. "category'"), use it.
 */
private fun normalizeExpenseElement(el: JsonElement): JsonElement {
    if (el !is JsonObject) return el
    if (el.containsKey("category") || el.containsKey("categories")) return el
    val typo = el.entries.firstOrNull { (k, _) -> k.startsWith("category") } ?: return el
    return JsonObject(buildMap {
        putAll(el)
        put("category", typo.value)
    })
}
