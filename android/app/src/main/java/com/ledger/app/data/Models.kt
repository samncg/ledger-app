package com.ledger.app.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import com.ledger.app.util.parseDateOrNull

/* ═══════════════════════════════════════════
   DATA MODEL — same shapes as the web app's
   localStorage (ledger-* keys), so backups
   move between platforms unchanged.
   ═══════════════════════════════════════════ */

/**
 * Accepts string ids, or bare numbers — older backups used numeric ids
 * (e.g. 1785579808521 instead of "1785579808521abc1").
 */
object StringOrNumberSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("StringOrNumber", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)

    override fun deserialize(decoder: Decoder): String {
        val json = decoder as? JsonDecoder
        return if (json != null) {
            val el = json.decodeJsonElement()
            if (el is JsonPrimitive && el !is JsonNull) el.content else el.toString()
        } else {
            decoder.decodeString()
        }
    }
}

@Serializable
data class Expense(
    @Serializable(with = StringOrNumberSerializer::class)
    val id: String,
    val date: String,
    val amount: Double,
    val categories: List<String> = emptyList(),
    val category: String? = null,
    val note: String = "",
    val receipt: String? = null,
    val tags: List<String> = emptyList(),
    /** Set only on entries logged in travel mode. `amount` stays in the home
    currency; these two carry the foreign figure for display. */
    val currency: String? = null,
    val foreignAmount: Double? = null,
    /** Set only on automated bills that are spread: the inclusive date window whose daily
    allowances share the cost (see util/Bills.kt). Absent = counts on [date]. */
    val spreadFrom: String? = null,
    val spreadTo: String? = null,
)

@Serializable
data class TopUp(
    @Serializable(with = StringOrNumberSerializer::class)
    val id: String,
    val amount: Double,
    val date: String,
    val note: String = "",
)

@Serializable
data class Balance(val start: Double = 0.0)

@Serializable
data class Piggy(
    @Serializable(with = StringOrNumberSerializer::class)
    val id: String = "default",
    val name: String = "Piggy bank",
    val target: Double = 0.0,
    val saved: Double = 0.0,
    val texture: String? = null,
    val soundId: String? = "coin",
    val soundCustom: String? = null,
    /** Every move in or out, oldest first, so History can show them. */
    val log: List<PiggyMove> = emptyList(),
)

/** One piggy bank move: [amount] > 0 went in from the bank balance, < 0 came back out. */
@Serializable
data class PiggyMove(
    @Serializable(with = StringOrNumberSerializer::class)
    val id: String,
    val date: String,
    val amount: Double,
)

@Serializable
data class Rule(
    @Serializable(with = StringOrNumberSerializer::class)
    val id: String,
    val type: String,      // "expense" | "budget" | "balance"
    val amount: Double,
    val category: String = "",
    val note: String = "",
    val freq: String,      // "daily" | "weekly" | "monthly" | "days"
    val start: String,
    val last: String? = null,
    val active: Boolean = true,
    /** "day" | "month" | "spread" — see util/Bills.kt. */
    val alloc: String = "day",
    /** Days between payments when [freq] is "days" (1–365); unused otherwise. */
    val every: Int = 1,
)

/**
 * Automations only post spending now; one-off top-ups go through Move money. Older budget and
 * balance rules are dropped wherever rules come in (storage, sync, backups).
 */
fun spendRules(rules: List<Rule>): List<Rule> = rules.filter { it.type == "expense" }

@Serializable
data class Settings(
    val monthlyBudget: Double,
    val periodDays: Int,
    val startDate: String,
)

/**
 * Clamp settings coming from a backup, Firestore or DataStore so malformed values
 * can't crash rendering (blank/unparseable [Settings.startDate]) or produce an
 * Infinity/NaN daily budget ([Settings.periodDays] <= 0).
 */
fun sanitizeSettings(s: Settings): Settings = Settings(
    monthlyBudget = if (s.monthlyBudget.isFinite()) s.monthlyBudget else 0.0,
    periodDays = s.periodDays.coerceAtLeast(1),
    startDate = parseDateOrNull(s.startDate)?.toString()
        ?: java.time.LocalDate.now().withDayOfMonth(1).toString(),
)

/** Tracks which budget-alert thresholds have already fired for a given period. */
@Serializable
data class BudgetAlertState(
    val period: String = "",
    val fired: List<String> = emptyList(),
)

@Serializable
data class Category(val id: String, val label: String, val glyph: String)

@Serializable
data class AppTheme(
    val bg: String = "#000000",
    val surface: String = "#000000",
    val surface2: String = "#0a0a0a",
    val text: String = "#ffffff",
    val textDim: String = "#9a9a9a",
    val textMuted: String = "#5c5c5c",
    val border: String = "rgba(255,255,255,0.10)",
    val borderStrong: String = "rgba(255,255,255,0.22)",
    val accent: String = "#ffffff",
    val accentFg: String = "#000000",
    val negative: String = "#ff5c5c",
    val warning: String = "#e8c15a",
    val positive: String = "#5bd488",
    val catColors: Map<String, String> = defaultCatColors,
)

@Serializable
data class Prefs(
    val currency: String = "MYR",
    val compact: Boolean = false,
    val pieThickness: Float = 3.6f,
    val pieGap: Float = 0f,
    val groupHistory: Boolean = true,
    val trendStyle: String = "line", // "line" | "heatmap"
    val heatColors: Map<String, String> = defaultHeatColors,
    val font: String = "default",    // default | sans | serif | mono | cursive
    val cardOrder: List<String> = defaultCardOrder,
    val balancesEnabled: Boolean = true,
    val overspendFromBalance: Boolean = true, // deduct overspends from bank balance (else monthly budget)
    val savedMonthsExcluded: List<String> = emptyList(), // "yyyy-MM" months left out of "Saved to balance"
    val heroMode: String = "daily",  // "daily" | "balance"
    val wallpaper: String? = null,
    val wallpaperDim: Int = 60,
    val wallBlur: Int = 0,
    val notificationsEnabled: Boolean = true,
    val reminderHour: Int = 20,
    val reminderMinute: Int = 0,
    val budgetAlertsEnabled: Boolean = true,
    val appLockEnabled: Boolean = false,
    val glassEnabled: Boolean = false,
    val glassScreens: Boolean = false,
    val glassScreensInside: Boolean = false,
    val glassBlur: Int = 0,
    val glassOpacity: Int = 50,      // how solid the card material is (0 = clear, 100 = most solid)
    val glassRefraction: Int = 40,
    val glassRefractionHeight: Int = 20,
    val glassChromaticAmount: Int = 100,
    val glassInnerOpacity: Int = 40, // opacity of the panels nested inside glass cards (0 = clear, 100 = solid)
    val glassBarBlur: Int = 12,      // blur for the UI glass that is not a card (bottom bar, bubbles)
    val glassBarOpacity: Int = 35,   // how solid that non-card glass is, set apart from the cards
    val glassBar: Boolean = true,    // liquid glass for the bottom bar and bubbles (cards have their own toggle)
    val glassDefaultsRev: Int = 0,   // bumped when the liquid-glass defaults are refreshed, to migrate older stores
    val leftHanded: Boolean = false, // mirror the floating buttons to the left, for left-handed use
    val edgeBlur: Boolean = true,    // progressive blur+fade at the top and bottom of the screen
    val lang: String = "en",         // UI language: en | es | zh | ru | th | ja | ko
    val widgetDark: Boolean = true, // dark widget theme; false = light
    val travel: Travel = Travel(),
    /** Friends recently added to a bill split, newest first, so they're one tap away next time.
    Kept on this device only (not synced). */
    val splitFriends: List<String> = emptyList(),
    /** Packages whose notifications are read for payments (see CaptureService). Kept on this
    device only (not synced): the apps installed differ from phone to phone. */
    val captureApps: List<String> = emptyList(),
    /** Log captured payments straight away instead of waiting for a tap. Device-only. */
    val captureAuto: Boolean = false,
    /** Apps picked under "Teach a new app" whose alerts are being collected until one is taught. */
    val captureLearning: List<String> = emptyList(),
    /** Alert patterns taught from real alerts — how any app but Touch 'n Go is read. Device-only. */
    val captureTemplates: List<CaptureTemplate> = emptyList(),
)

/** One taught alert pattern (see util/Capture.kt buildPattern). */
@Serializable
data class CaptureTemplate(
    val pkg: String,
    val app: String,
    val pattern: String,
    /** The alert it was taught from, shown so the user knows which kind of alert it reads. */
    val example: String,
    /** Taught as a transfer: its captures always wait for the user, even with auto-log on. */
    val transfer: Boolean = false,
)

/** A payment read from a bank or wallet notification, waiting for the user to log or dismiss it. */
@Serializable
data class Captured(
    val id: String,
    val pkg: String,
    val app: String,
    val amount: Double,
    val note: String,
    val date: String,
    val time: Long,
    /** The notification's own words, shown so the user can check what was read. */
    val text: String,
    /** Money sent to a person or account, not paid to a shop — never logged automatically. */
    val transfer: Boolean = false,
    /** Waits for a tap even with auto-log on: its automatic log was undone, or it was just taught
        from an old alert the user may have typed in already. */
    val held: Boolean = false,
)

/** One recent notification from a watched app, kept (last 20) so the parser can be tuned. */
@Serializable
data class CaptureLogItem(
    val app: String,
    val text: String,
    val time: Long,
    val matched: Boolean,
    /* Kept so an alert Ledger couldn't read can be taught from (absent on older entries). */
    val pkg: String = "",
    val title: String = "",
    val body: String = "",
)

/** Travel mode — while `active`, the home page is replaced by a travel page and
entries are entered in `currency`, converted at `rate` (home units per 1
foreign unit) and tagged "travel". */
@Serializable
data class Travel(
    val active: Boolean = false,
    val name: String = "",
    val currency: String = "USD",
    val rate: Double = 1.0,
    val start: String = "",
    /** Refresh the rate from the ECB reference set when a trip starts or a currency changes. */
    val rateAuto: Boolean = true,
    /** Reference date of the last fetched rate, as reported by the rate source. */
    val rateUpdatedAt: String = "",
)

@Serializable
data class AuthUser(
    val uid: String,
    val name: String? = null,
    val email: String? = null,
    val photoUrl: String? = null,
)

/* ─── Derived (non-persisted) types ─── */

data class Cat(val id: String, val label: String, val glyph: String, val color: String)

data class DayCell(
    val date: String,
    val spent: Double,
    val delta: Double,
    val isFuture: Boolean,
    val isToday: Boolean,
)

data class FrequentEntry(
    val category: String,
    val amount: Double,
    val note: String,
    val count: Int,
    val last: String,
)

/** Enforce single-category selection across all expenses */
fun normalizeExpense(e: Expense): Expense {
    val cat = (e.categories.firstOrNull() ?: e.category) ?: "food"
    return e.copy(category = cat, categories = listOf(cat))
}

fun normalizeExpenses(list: List<Expense>): List<Expense> = list.map(::normalizeExpense)

/** Effective category list for an expense — returns single category */
fun expCats(e: Expense): List<String> {
    val cat = (e.categories.firstOrNull() ?: e.category) ?: "food"
    return listOf(cat)
}

/* ─── Defaults ─── */

fun defaultCategories(): List<Category> = listOf(
    Category("food", "Food", "◇"),
    Category("transport", "Transport", "→"),
    Category("social", "Social", "◎"),
    Category("shopping", "Shopping", "□"),
    Category("other", "Other", "·"),
)

val defaultCatColors = mapOf(
    "food" to "#5b9fd4",
    "transport" to "#e8c15a",
    "social" to "#ff6b8b",
    "shopping" to "#a68bfa",
    "other" to "#5bd488",
)

val defaultHeatColors = mapOf(
    "l0" to "transparent",
    "l1" to "#9be9a8",
    "l2" to "#40c463",
    "l3" to "#30a14e",
    "l4" to "#216e39",
)

val defaultCardOrder =
    listOf("log", "breakdown", "insights", "trend", "history", "auto", "piggy", "backup")

/**
 * Merge a stored card order with the known cards: keep the user's order, drop unknown
 * ids, and append cards added since — so shipping a new card never resets a layout.
 */
fun mergeCardOrder(stored: List<String>): List<String> {
    val kept = stored.filter { it in defaultCardOrder }.distinct()
    return kept + defaultCardOrder.filter { it !in kept }
}

/**
 * Normalises a tag list the same way the web app does: trims, drops leading
 * `#`, removes blanks and duplicates, and caps the list at 8.
 */
fun cleanTags(tags: List<String>?): List<String> =
    (tags ?: emptyList())
        .map { it.trim().trimStart('#').trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(8)

/**
 * Cards rendered on the dashboard. Log-spend and History live behind their own
 * destinations, so they're filtered out here; piggy hides when the bank balance
 * system is off.
 */
fun dashboardCardOrder(stored: List<String>, balancesOn: Boolean): List<String> =
    mergeCardOrder(stored).filter { it != "log" && it != "history" }.filter { balancesOn || it != "piggy" }
