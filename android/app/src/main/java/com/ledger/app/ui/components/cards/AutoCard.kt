package com.ledger.app.ui.components.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledger.app.ui.FREQ_OPTIONS
import com.ledger.app.ui.LedgerState
import com.ledger.app.ui.LedgerViewModel
import com.ledger.app.ui.components.AppTextField
import com.ledger.app.ui.components.Btn
import com.ledger.app.ui.components.BUBBLE_SIZE
import com.ledger.app.ui.components.CardContainer
import com.ledger.app.ui.components.EmptyState
import com.ledger.app.ui.components.SelectField
import com.ledger.app.ui.components.DateField
import com.ledger.app.ui.t
import com.ledger.app.data.Rule
import com.ledger.app.util.BillAlloc
import com.ledger.app.util.ruleEvery
import com.ledger.app.util.fmt
import com.ledger.app.util.relativeDate

/* Automations — recurring spending such as rent, subscriptions and phone plans */
@Composable
fun AutoCard(vm: LedgerViewModel, s: LedgerState) {
    val cs = MaterialTheme.colorScheme
    var autoAmount by remember { mutableStateOf("") }
    /* Defaults to the first category that actually exists: a hard-coded "food" would point at a
       category the user is free to delete, and the new rule would then reference a missing id. */
    var autoCat by remember { mutableStateOf(s.cats.firstOrNull()?.id ?: "food") }
    var autoFreq by remember { mutableStateOf("monthly") }
    var autoEvery by remember { mutableStateOf("30") }
    var autoStart by remember { mutableStateOf(s.today) }
    var autoNote by remember { mutableStateOf("") }
    var autoAlloc by remember { mutableStateOf(BillAlloc.DAY) }

    CardContainer(
        title = t("card.auto.title"),
        icon = Icons.Outlined.Bolt,
        count = if (s.recurring.isNotEmpty()) "(${s.recurring.size})" else null,
        /* This card heads its page, under the Settings bubble's corner (unless left-handed). */
        trailingClearance = if (s.prefs.leftHanded) 0.dp else BUBBLE_SIZE,
        trailing = if (s.recurring.isNotEmpty()) {
            {
                Text(
                    t("card.auto.runNow"),
                    color = cs.primary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { vm.runRecurringNow() }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        } else null,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(
                value = autoAmount,
                onChange = { autoAmount = it },
                modifier = Modifier.weight(1f),
                placeholder = t("card.auto.amount"),
                mono = true,
                numeric = true
            )
            SelectField(
                value = autoCat, modifier = Modifier.weight(1f),
                options = s.cats.map { it.id to "${it.glyph} ${it.label}" },
                onChange = { autoCat = it },
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectField(
                value = autoFreq, modifier = Modifier.weight(1f),
                options = FREQ_OPTIONS.map { (k, _) -> k to autoFreqLabel(k) },
                onChange = { autoFreq = it },
            )
            /* "Every N days": the N, e.g. 28 or 30 for a prepaid phone plan. It takes the date's
               place, and the date moves to its own line: three fields squeezed the frequency
               down to "Every I". */
            if (autoFreq == "days") {
                AppTextField(
                    value = autoEvery,
                    onChange = { v -> autoEvery = v.filter { it.isDigit() }.take(3) },
                    modifier = Modifier.weight(1f),
                    placeholder = t("card.auto.daysPlaceholder"),
                    mono = true,
                    numeric = true,
                )
            } else {
                DateField(value = autoStart, onChange = { autoStart = it }, modifier = Modifier.weight(1f))
            }
        }
        if (autoFreq == "days") {
            Spacer(Modifier.height(8.dp))
            DateField(value = autoStart, onChange = { autoStart = it }, modifier = Modifier.fillMaxWidth())
        }
        /* How a bill counts: all on its day, or spread over the days it pays for. */
        Spacer(Modifier.height(8.dp))
        SelectField(
            value = autoAlloc, modifier = Modifier.fillMaxWidth(),
            options = BillAlloc.all.map { it to allocLabel(it) },
            onChange = { autoAlloc = it },
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(
                value = autoNote,
                onChange = { autoNote = it },
                modifier = Modifier.weight(1f),
                placeholder = t("card.auto.notePlaceholder")
            )
            Btn(
                t("card.auto.add"),
                onClick = {
                    vm.addAutomation(autoAmount, autoCat, autoFreq, autoStart, autoNote, autoAlloc, autoEvery)
                    autoAmount = ""; autoNote = ""
                },
                icon = Icons.Outlined.Add
            )
        }

        if (s.recurring.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            s.recurring.forEach { r ->
                val cat = s.cats.find { it.id == r.category }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(8.dp))
                            .background(cs.surfaceVariant.copy(alpha = if (r.active) 1f else 0.5f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(cat?.glyph ?: "◌", fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            /* Amount first: a long frequency ("Every 30 days") used to push it into the ellipsis. */
                            "${fmt(r.amount, s.cur)} · ${cat?.label ?: r.category}",
                            fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (r.note.isNotEmpty()) {
                            Text(
                                r.note,
                                fontSize = 11.sp,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            ruleFreqLabel(r) + " · " +
                                t("card.auto.started", "date" to relativeDate(r.start, s.today), "next" to vm.nextRun(r)) +
                                    (allocTag(r.alloc)?.let { " · $it" } ?: ""),
                            fontSize = 10.5.sp, color = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { vm.toggleAutomation(r.id) }) {
                        Icon(
                            if (r.active) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            if (r.active) t("card.auto.pause") else t("card.auto.resume"),
                            Modifier.size(16.dp),
                            tint = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { vm.removeAutomation(r.id) }) {
                        Icon(
                            Icons.Outlined.Delete,
                            t("card.auto.remove"),
                            Modifier.size(16.dp),
                            tint = cs.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            EmptyState("↻", t("card.auto.emptyTitle"), t("card.auto.emptyDesc"))
        }
    }
}

private fun allocLabel(alloc: String): String = when (alloc) {
    BillAlloc.MONTH -> t("card.auto.allocMonth")
    BillAlloc.SPREAD -> t("card.auto.allocSpread")
    else -> t("card.auto.allocDay")
}

/** Short tag for a rule row; a plain on-the-day bill needs none. */
private fun allocTag(alloc: String): String? = when (alloc) {
    BillAlloc.MONTH -> t("card.auto.allocMonthTag")
    BillAlloc.SPREAD -> t("card.auto.allocSpreadTag")
    else -> null
}

/* FREQ_OPTIONS lives outside this card, so its labels are mapped to card keys here. */
private fun autoFreqLabel(id: String): String = when (id) {
    "daily" -> t("card.auto.freqDaily")
    "weekly" -> t("card.auto.freqWeekly")
    "monthly" -> t("card.auto.freqMonthly")
    "days" -> t("card.auto.freqDays")
    else -> id
}

/** A rule's frequency as shown in its row: "Every 30 days" rather than the picker's "Every N days". */
private fun ruleFreqLabel(r: Rule): String =
    if (r.freq == "days") t("card.auto.everyDays", "n" to ruleEvery(r.every)) else autoFreqLabel(r.freq)
