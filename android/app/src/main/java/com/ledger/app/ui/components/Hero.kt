package com.ledger.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Wallet
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledger.app.data.DayCell
import com.ledger.app.ui.LedgerState
import com.ledger.app.ui.parseColor
import com.ledger.app.ui.t
import com.ledger.app.util.relativeDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/* Hero — daily allowance, balance, stats, budget progress and the daily strip */
@Composable
fun Hero(
    s: LedgerState,
    myr: (Double) -> String,
    onMoveMoney: () -> Unit,
    /* True while a sheet is covering the dashboard: the budget bar holds its old width so the
       climb to the new figure happens once the sheet closes and the bar is actually on screen. */
    progressFrozen: Boolean = false,
    /* Counts or leaves out one "yyyy-MM" month in the "Saved to balance" figure. */
    onToggleSavedMonth: (String) -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    var showMonths by remember { mutableStateOf(false) }
    val countedMonths = s.bankedByMonth.count { it.first !in s.prefs.savedMonthsExcluded }
    val accent = parseColor(s.theme.accent) ?: cs.primary
    val positive = parseColor(s.theme.positive) ?: cs.primary
    val warning = parseColor(s.theme.warning) ?: cs.primary
    val negative = parseColor(s.theme.negative) ?: cs.primary

    GlassSurface(
        style = LocalGlassStyle.current,
        baseColor = cs.surface,
        accentColor = cs.primary,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            /* ── Top: label, value, badges, move-money button ── */
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        s.heroLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.6.sp,
                        color = cs.onSurfaceVariant
                    )
                    Text(
                        myr(s.heroValue),
                        fontSize = 34.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        color = if (s.heroValue < 0) negative else cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    ChipFlow {
                        /* What today's spending has come to so far — red once it runs past the allowance. */
                        Badge(if (s.todayRemaining < 0) negative else cs.onSurfaceVariant) {
                            Icon(Icons.Outlined.TrendingUp, null, Modifier.size(11.dp))
                            Text(t("hero.spentToday", "amount" to myr(s.todaySpent)), fontSize = 11.sp)
                        }
                        if (s.topUpTotal > 0) {
                            Badge(positive) {
                                Icon(Icons.Outlined.Bolt, null, Modifier.size(11.dp))
                                Text(
                                    "${myr(s.topUpTotal)} ${if (s.balancesOn) t("history.movedToBudget") else t("history.toppedUp")}",
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            if (s.todayRemaining < 0) {
                Spacer(Modifier.height(10.dp))
                Text(
                    t("hero.overTodayBy", "amount" to myr(-s.todayRemaining)),
                    fontSize = 12.5.sp, color = negative, fontWeight = FontWeight.SemiBold,
                )
            }

            /* ── Stats ── */
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBox(
                    t("hero.dailyAllowance"),
                    myr(s.dailyBudget),
                    /* With bills spread over today, say where the rest of the allowance went. */
                    if (s.reservedToday > 0.005) t("hero.billsSetAside", "amount" to myr(s.reservedToday))
                    else t(
                        "screen.dashboard.perDays",
                        "amount" to myr(s.effectiveMonthlyBudget),
                        "days" to s.settings?.periodDays
                    ),
                    Modifier.weight(1f)
                )
                if (s.balancesOn) {
                    StatBox(
                        t("hero.savedToBalance"),
                        myr(s.bankedSoFar),
                        if (countedMonths < s.bankedByMonth.size) t(
                            "hero.savedMonthsNote",
                            "n" to countedMonths,
                            "total" to s.bankedByMonth.size
                        ) else t("hero.leftoverBanked"),
                        Modifier.weight(1f),
                        valueColor = if (s.bankedSoFar < 0) negative else positive,
                        expanded = showMonths,
                        onClick = { showMonths = !showMonths },
                    )
                } else {
                    StatBox(
                        if (s.runningBalance < 0) t("hero.totalOver") else t("hero.rollover"),
                        myr(Math.abs(s.runningBalance)),
                        if (s.runningBalance < 0) t("hero.spentOverAllowance") else t("hero.unspentCarries"),
                        Modifier.weight(1f),
                        valueColor = if (s.runningBalance < 0) negative else positive,
                    )
                }
            }
            if (s.balancesOn && showMonths) {
                Spacer(Modifier.height(8.dp))
                SavedMonthsPicker(s, myr, positive, negative, onToggleSavedMonth)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatBox(
                    t("hero.avgPerDay"), myr(s.avgDailySpend),
                    (if (s.avgDailySpend <= s.dailyBudget) t("hero.underAllowance") else t("hero.overAllowance")) + if (s.daysOver > 0) " · " + t(
                        "screen.dashboard.daysOver",
                        "days" to s.daysOver
                    ) else "",
                    Modifier.weight(1f),
                )
                StatBox(
                    t("hero.projectedTotal"), myr(s.projectedTotal),
                    if (s.projectedDelta < 0) t(
                        "hero.overIfPace",
                        "amount" to myr(-s.projectedDelta)
                    ) else t("hero.leftIfPace", "amount" to myr(s.projectedDelta)),
                    Modifier.weight(1f),
                    valueColor = if (s.projectedDelta < 0) negative else cs.onSurface,
                )
            }

            /* ── Budget progress ── */
            Spacer(Modifier.height(14.dp))
            /* The real share used, uncapped, so going over reads as e.g. "112% used" in red. */
            val budgetUsed = if (s.effectiveMonthlyBudget > 0) s.periodSpent / s.effectiveMonthlyBudget * 100 else 0.0
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    t("hero.budgetProgress"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp,
                    color = cs.onSurfaceVariant
                )
                Text(
                    "${myr(s.periodSpent)} / ${myr(s.effectiveMonthlyBudget)} · " +
                        t("hero.pctUsed", "pct" to Math.round(budgetUsed)),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (budgetUsed > 100) negative else cs.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            /* The fill climbs into its new width instead of jumping, and the ticks quicken as it
               lands, so a spend logged in the sheet is felt arriving here. */
            val budgetFill = rememberRampingProgress(
                target = (s.budgetPctFull / 100.0).toFloat(),
                frozen = progressFrozen,
            )
            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(cs.surfaceVariant)) {
                Box(
                    Modifier.fillMaxWidth(budgetFill).height(8.dp)
                        .background(if (s.periodSpent > s.effectiveMonthlyBudget) negative else accent, CircleShape),
                )
            }

            /* ── Daily spend strip ── */
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    t("hero.dailySpendPeriod"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp,
                    color = cs.onSurfaceVariant
                )
                Text(
                    t("hero.dayOf", "day" to s.elapsedDays, "total" to s.settings?.periodDays),
                    fontSize = 11.sp,
                    color = cs.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(8.dp))
            // Slide-your-finger daily strip — move across the bars to inspect each day's date + spending.
            var selIdx by remember { mutableStateOf(-1) }
            var stripWidthPx by remember { mutableStateOf(0) }
            val barTick = rememberHapticTick()
            val density = LocalDensity.current
            val barSpacingPx = with(density) { 3.dp.toPx() }
            val days = s.dayCells.size
            Row(
                Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(10.dp)).background(innerSurfaceColor())
                    .padding(8.dp)
                    .onSizeChanged { stripWidthPx = it.width }
                    .pointerInput(days, stripWidthPx, barSpacingPx) {
                        if (days == 0 || stripWidthPx <= 0) return@pointerInput
                        val innerW = stripWidthPx
                        val stride = (innerW - barSpacingPx * (days - 1)) / days + barSpacingPx
                        fun indexAt(x: Float): Int = ((x / stride).toInt()).coerceIn(0, days - 1)
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            selIdx = indexAt(down.position.x)
                            barTick()
                            // Only steal the gesture once it's clearly horizontal; a mostly
                            // vertical drag must be left to the parent LazyColumn to scroll.
                            val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                                change.consume()
                            } ?: return@awaitEachGesture
                            val slopIdx = indexAt(slop.position.x)
                            if (slopIdx != selIdx) {
                                selIdx = slopIdx
                                barTick()
                            }
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                val idx = indexAt(change.position.x)
                                if (idx != selIdx) {
                                    selIdx = idx
                                    barTick()
                                }
                                change.consume()
                            }
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                s.dayCells.forEachIndexed { idx, c ->
                    val pct: Double =
                        if (c.isFuture) 8.0 else (c.spent / ((s.dailyBudget.coerceAtLeast(0.0001)) * 1.6) * 100).coerceIn(
                            8.0,
                            100.0
                        )
                    val color = if (c.isFuture) cs.surfaceVariant else when {
                        c.delta > 3 -> positive
                        c.delta >= -s.dailyBudget * 0.4 -> warning
                        else -> negative
                    }
                    val alpha = if (c.isFuture) 0.35f else 1f
                    val selected = idx == selIdx
                    Box(
                        Modifier
                            .weight(1f)
                            .height(((pct / 100) * 48).dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(color.copy(alpha = alpha))
                            .let { m ->
                                if (c.isToday || selected) m.border(
                                    1.5.dp,
                                    accent,
                                    RoundedCornerShape(3.dp)
                                ) else m
                            },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            val sel = if (selIdx in s.dayCells.indices) s.dayCells[selIdx] else null
            Text(
                if (sel == null) t("screen.dashboard.slideHint")
                else "${
                    relativeDate(
                        sel.date,
                        s.today
                    )
                } · " + if (sel.isFuture) t("screen.dashboard.noSpendingYet") else t(
                    "screen.dashboard.spent",
                    "amount" to myr(sel.spent)
                ),
                fontSize = 11.sp,
                color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LegendDot(positive, t("hero.under"))
                LegendDot(warning, t("hero.near"))
                LegendDot(negative, t("hero.over2"))
                LegendDot(accent, t("hero.today"))
            }

            /* A wide bar at the foot of the card: the floating Settings bubble sits over the card's
               top corner, so anything tappable lives down here instead. */
            Spacer(Modifier.height(12.dp))
            Btn(
                if (s.balancesOn) t("hero.moveMoney") else t("hero.topUp"),
                onClick = onMoveMoney,
                variant = "secondary",
                modifier = Modifier.fillMaxWidth(),
                icon = if (s.balancesOn) Icons.Outlined.Wallet else Icons.Outlined.Bolt
            )
        }
    }
}

@Composable
private fun Badge(color: Color, content: @Composable () -> Unit) {
    Surface(shape = CircleShape, color = color.copy(alpha = 0.15f), contentColor = color) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) { content() }
    }
}

@Composable
private fun StatBox(
    label: String,
    value: String,
    note: String,
    modifier: Modifier = Modifier,
    valueColor: Color? = null,
    /* Set for a stat that opens something below it; shows a chevron that flips while [expanded]. */
    onClick: (() -> Unit)? = null,
    expanded: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(innerSurfaceColor())
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, fontSize = 10.5.sp, letterSpacing = 0.4.sp, color = cs.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
            )
            if (onClick != null) {
                Icon(
                    Icons.Outlined.KeyboardArrowDown, null,
                    Modifier.size(14.dp).rotate(if (expanded) 180f else 0f),
                    tint = cs.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            value,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = valueColor ?: cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(note, fontSize = 10.sp, color = cs.onSurfaceVariant, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The months behind "Saved to balance", each one tapped to count it or leave it out. */
@Composable
private fun SavedMonthsPicker(
    s: LedgerState,
    myr: (Double) -> String,
    positive: Color,
    negative: Color,
    onToggle: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val fmt = remember(s.prefs.lang) {
        DateTimeFormatter.ofPattern("MMM yyyy", Locale.forLanguageTag(s.prefs.lang.ifEmpty { "en" }))
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(innerSurfaceColor())
            .padding(12.dp)
    ) {
        Text(t("hero.savedMonthsTitle"), fontSize = 10.5.sp, letterSpacing = 0.4.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        Text(t("hero.savedMonthsHint"), fontSize = 10.sp, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        ChipFlow {
            s.bankedByMonth.forEach { (month, amount) ->
                val on = month !in s.prefs.savedMonthsExcluded
                val name = runCatching { YearMonth.parse(month).format(fmt) }.getOrDefault(month)
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .border(1.dp, if (on) cs.outline else cs.outlineVariant, RoundedCornerShape(50))
                        .background(if (on) cs.surface else Color.Transparent)
                        .clickable { onToggle(month) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        name, fontSize = 12.sp,
                        color = if (on) cs.onSurface else cs.onSurfaceVariant,
                        textDecoration = if (on) null else TextDecoration.LineThrough,
                    )
                    Text(
                        myr(amount), fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                        color = if (!on) cs.onSurfaceVariant else if (amount < 0) negative else positive,
                        textDecoration = if (on) null else TextDecoration.LineThrough,
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Text(label, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Health badge — ported from the web app's healthBadge(). */
@Composable
fun HealthBadge(s: LedgerState) {
    if (s.settings == null) return
    val positive = parseColor(s.theme.positive) ?: MaterialTheme.colorScheme.primary
    val warning = parseColor(s.theme.warning) ?: MaterialTheme.colorScheme.primary
    val negative = parseColor(s.theme.negative) ?: MaterialTheme.colorScheme.error
    val (color, text) = when {
        s.todayRemaining < 0 -> negative to "● " + t("screen.dashboard.overToday")
        s.dailyBudget > 0 && s.todayRemaining / s.dailyBudget < 0.2 -> warning to "● " + t("screen.dashboard.nearLimit")
        else -> positive to "● " + t("screen.dashboard.onTrack")
    }
    Badge(color) { Text(text, fontSize = 11.sp) }
}
