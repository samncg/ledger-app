package com.ledger.app.ui.components.cards

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ledger.app.ui.LedgerState
import com.ledger.app.ui.LedgerViewModel
import com.ledger.app.ui.components.AppTextField
import com.ledger.app.ui.components.BUBBLE_SIZE
import com.ledger.app.ui.components.Btn
import com.ledger.app.ui.components.CardContainer
import com.ledger.app.ui.components.CatChip
import com.ledger.app.ui.components.ChipFlow
import com.ledger.app.ui.components.FieldLabel
import com.ledger.app.ui.components.SectionDesc
import com.ledger.app.ui.components.ToggleRow
import com.ledger.app.ui.components.innerSurfaceColor
import com.ledger.app.ui.t
import com.ledger.app.util.SplitCharges
import com.ledger.app.util.SplitItem
import com.ledger.app.util.SplitResult
import com.ledger.app.util.computeSplit
import com.ledger.app.util.fmt
import com.ledger.app.util.uid

/** The id that stands for the user in a split; friends are keyed by their name. */
private const val ME = "\u0000me"

private val SERVICE_OPTIONS = listOf(0.0, 5.0, 10.0)
private val SST_OPTIONS = listOf(0.0, 6.0, 8.0)

private fun pctLabel(p: Double) = if (p == 0.0) t("split.none") else "${p.toInt()}%"

/**
 * Split a bill with friends, typed in by hand: the people, the items and who had each one, then
 * service charge, SST, discount and 5-sen rounding. Everything is worked out live; "Log my share"
 * records only my part as a spend, and the summary can be shared to a chat.
 */
@Composable
fun SplitCard(vm: LedgerViewModel, s: LedgerState, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current

    var billName by rememberSaveable { mutableStateOf("") }
    val friends = remember { mutableStateListOf<String>() }
    var friendDraft by rememberSaveable { mutableStateOf("") }
    var payer by rememberSaveable { mutableStateOf(ME) }
    val items = remember { mutableStateListOf<SplitItem>() }
    var itemName by rememberSaveable { mutableStateOf("") }
    var itemPrice by rememberSaveable { mutableStateOf("") }
    var itemQty by rememberSaveable { mutableStateOf("") }
    var evenAmount by rememberSaveable { mutableStateOf("") }
    var servicePct by rememberSaveable { mutableStateOf(0.0) }
    var sstPct by rememberSaveable { mutableStateOf(0.0) }
    var discount by rememberSaveable { mutableStateOf("") }
    var round5 by rememberSaveable { mutableStateOf(false) }
    var catId by rememberSaveable {
        mutableStateOf(s.cats.firstOrNull { it.id == "food" }?.id ?: s.cats.firstOrNull()?.id ?: "other")
    }

    val people = listOf(ME) + friends
    fun nameOf(id: String) = if (id == ME) t("split.me") else id
    val charges = SplitCharges(servicePct, sstPct, discount.toDoubleOrNull() ?: 0.0, round5)
    val result = computeSplit(people, items, charges)
    val myShare = result.shares[ME] ?: 0.0

    fun addFriend(raw: String) {
        val name = raw.trim()
        if (name.isEmpty()) return
        if (name.equals(t("split.me"), ignoreCase = true) || friends.any { it.equals(name, ignoreCase = true) }) {
            vm.showToast(t("split.dupFriend", "name" to name), "error"); return
        }
        friends.add(name)
    }

    fun removeFriend(name: String) {
        friends.remove(name)
        if (payer == name) payer = ME
        /* Drop them from items too; an item left with no one goes back to everyone. */
        for (i in items.indices) items[i] = items[i].copy(people = items[i].people - name)
    }

    fun addItem() {
        val price = itemPrice.toDoubleOrNull()
        if (price == null || price <= 0) {
            vm.showToast(t("toast.invalidAmount"), "error"); return
        }
        val qty = itemQty.toIntOrNull()?.coerceIn(1, 99) ?: 1
        items.add(SplitItem(uid(), itemName.trim().ifEmpty { t("split.itemName") + " ${items.size + 1}" }, price, qty))
        itemName = ""; itemPrice = ""; itemQty = ""
    }

    CardContainer(
        title = t("split.title"),
        icon = Icons.Outlined.Groups,
        trailing = {
            Text(
                t("split.backToLog"),
                color = cs.primary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onBack() }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        },
        /* The screen's back bubble floats over this corner (unless left-handed). */
        trailingClearance = if (s.prefs.leftHanded) 0.dp else BUBBLE_SIZE,
    ) {
        AppTextField(
            value = billName, onChange = { billName = it },
            modifier = Modifier.fillMaxWidth(), placeholder = t("split.billPlaceholder"),
        )

        /* ── People ── */
        Spacer(Modifier.height(14.dp))
        FieldLabel(t("split.people"))
        ChipFlow {
            CatChip(t("split.me"), null, selected = true) {}
            friends.forEach { f ->
                CatChip("$f  ✕", null, selected = true) { removeFriend(f) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(
                value = friendDraft, onChange = { friendDraft = it },
                modifier = Modifier.weight(1f), placeholder = t("split.friendPlaceholder"),
                onDone = { addFriend(friendDraft); friendDraft = "" },
            )
            Btn(t("split.addFriend"), onClick = { addFriend(friendDraft); friendDraft = "" }, variant = "secondary", small = true, icon = Icons.Outlined.Add)
        }
        val recent = s.prefs.splitFriends.filter { r -> friends.none { it.equals(r, ignoreCase = true) } }
        if (recent.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(t("split.recent"), fontSize = 11.sp, color = cs.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            ChipFlow { recent.forEach { r -> CatChip("+ $r", null, selected = false) { addFriend(r) } } }
        }

        if (friends.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            FieldLabel(t("split.paidBy"))
            ChipFlow { people.forEach { p -> CatChip(nameOf(p), null, selected = payer == p) { payer = p } } }
        }

        /* ── Items ── */
        Spacer(Modifier.height(14.dp))
        FieldLabel(t("split.items"))
        if (items.isEmpty()) SectionDesc(t("split.itemsHint"))
        items.forEachIndexed { index, item ->
            ItemRow(
                item = item, people = people, nameOf = ::nameOf, cur = s.cur,
                onToggle = { p ->
                    val cur = item.people
                    val next = when {
                        p == null -> emptySet()
                        p in cur -> cur - p
                        else -> cur + p
                    }
                    /* Everyone ticked is the same as "everyone": keep it as the empty set. */
                    items[index] = item.copy(people = if (next.size >= people.size) emptySet() else next)
                },
                onRemove = { items.removeAt(index) },
            )
        }
        Spacer(Modifier.height(8.dp))
        AppTextField(
            value = itemName, onChange = { itemName = it },
            modifier = Modifier.fillMaxWidth(), placeholder = t("split.itemPlaceholder"),
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(
                value = itemPrice, onChange = { itemPrice = it },
                modifier = Modifier.weight(1f), placeholder = t("split.price"), mono = true, numeric = true,
            )
            AppTextField(
                value = itemQty, onChange = { v -> itemQty = v.filter { it.isDigit() }.take(2) },
                modifier = Modifier.width(72.dp), placeholder = t("split.qty"), mono = true, numeric = true,
                onDone = { addItem() },
            )
            Btn(t("split.addItem"), onClick = { addItem() }, small = true, icon = Icons.Outlined.Add)
        }
        /* The quick way when nobody wants to itemise: one amount shared by everyone. */
        Spacer(Modifier.height(10.dp))
        Text(t("split.evenTitle"), fontSize = 11.sp, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppTextField(
                value = evenAmount, onChange = { evenAmount = it },
                modifier = Modifier.weight(1f), placeholder = t("split.evenPlaceholder"), mono = true, numeric = true,
            )
            Btn(
                t("split.evenAdd"),
                onClick = {
                    val v = evenAmount.toDoubleOrNull()
                    if (v == null || v <= 0) vm.showToast(t("toast.invalidAmount"), "error")
                    else { items.add(SplitItem(uid(), t("split.evenItem"), v)); evenAmount = "" }
                },
                variant = "secondary", small = true,
            )
        }

        /* ── Charges ── */
        Spacer(Modifier.height(14.dp))
        FieldLabel(t("split.service"))
        ChipFlow { SERVICE_OPTIONS.forEach { o -> CatChip(pctLabel(o), null, selected = servicePct == o) { servicePct = o } } }
        Spacer(Modifier.height(10.dp))
        FieldLabel(t("split.sst"))
        ChipFlow { SST_OPTIONS.forEach { o -> CatChip(pctLabel(o), null, selected = sstPct == o) { sstPct = o } } }
        Spacer(Modifier.height(10.dp))
        FieldLabel(t("split.discount"))
        AppTextField(
            value = discount, onChange = { discount = it },
            modifier = Modifier.fillMaxWidth(), placeholder = "0.00", mono = true, numeric = true,
        )
        ToggleRow(t("split.rounding"), t("split.roundingDesc"), round5) { round5 = it }

        /* ── Summary ── */
        if (result.total > 0) {
            Spacer(Modifier.height(10.dp))
            Summary(result, servicePct, sstPct, people, ::nameOf, payer, s.cur)

            Spacer(Modifier.height(14.dp))
            FieldLabel(t("split.category"))
            ChipFlow {
                s.cats.forEach { c -> CatChip(c.label, c.color, selected = catId == c.id) { catId = c.id } }
            }
            Spacer(Modifier.height(12.dp))
            Btn(
                t("split.logShare", "amount" to fmt(myShare, s.cur)),
                onClick = {
                    val note = billName.trim().ifEmpty { t("split.title") }
                    if (vm.addSplitShare(myShare, catId, note, friends.toList())) onBack()
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = myShare > 0,
                icon = Icons.Outlined.Add,
            )
            Spacer(Modifier.height(8.dp))
            Btn(
                t("split.share"),
                onClick = {
                    vm.rememberSplitFriends(friends.toList())
                    val text = summaryText(billName, result, servicePct, sstPct, people, ::nameOf, payer, s.cur)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    context.startActivity(Intent.createChooser(send, null))
                },
                modifier = Modifier.fillMaxWidth(),
                variant = "ghost",
                icon = Icons.Outlined.Share,
            )
        }
    }
}

@Composable
private fun ItemRow(
    item: SplitItem,
    people: List<String>,
    nameOf: (String) -> String,
    cur: String,
    onToggle: (String?) -> Unit,
    onRemove: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(innerSurfaceColor()).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.qty > 1) Text("${item.qty} × ${fmt(item.price, cur)}", fontSize = 11.sp, color = cs.onSurfaceVariant)
            }
            Text(fmt(item.line, cur), fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = onRemove) {
                Icon(Icons.Outlined.Delete, t("card.auto.remove"), Modifier.size(16.dp), tint = cs.onSurfaceVariant)
            }
        }
        /* Who had it: tap names to share it between them; "Everyone" (the default) clears the pick. */
        if (people.size > 1) {
            ChipFlow {
                CatChip(t("split.everyone"), null, selected = item.people.isEmpty()) { onToggle(null) }
                people.forEach { p -> CatChip(nameOf(p), null, selected = p in item.people) { onToggle(p) } }
            }
        }
    }
}

@Composable
private fun Summary(
    r: SplitResult,
    servicePct: Double,
    sstPct: Double,
    people: List<String>,
    nameOf: (String) -> String,
    payer: String,
    cur: String,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(innerSurfaceColor()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SumLine(t("split.subtotal"), fmt(r.subtotal, cur))
        if (r.service > 0) SumLine("${t("split.service")} ${servicePct.toInt()}%", fmt(r.service, cur))
        if (r.sst > 0) SumLine("${t("split.sst")} ${sstPct.toInt()}%", fmt(r.sst, cur))
        if (r.discount > 0) SumLine(t("split.discount"), "−" + fmt(r.discount, cur))
        if (r.rounding != 0.0) SumLine(t("split.roundingAdj"), (if (r.rounding > 0) "+" else "−") + fmt(Math.abs(r.rounding), cur))
        SumLine(t("split.total"), fmt(r.total, cur), bold = true)
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = cs.outline.copy(alpha = 0.4f))
        Text(t("split.shares"), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        people.forEach { p -> SumLine(nameOf(p), fmt(r.shares[p] ?: 0.0, cur)) }
        if (people.size > 1) {
            Spacer(Modifier.height(4.dp))
            owesLines(r, people, nameOf, payer, cur).forEach {
                Text(it, fontSize = 11.5.sp, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SumLine(label: String, value: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 12.5.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Text(value, fontSize = 12.5.sp, fontFamily = FontFamily.Monospace, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }
}

/** Who owes whom: everyone who didn't pay owes the payer their share. */
private fun owesLines(r: SplitResult, people: List<String>, nameOf: (String) -> String, payer: String, cur: String): List<String> =
    people.filter { it != payer && (r.shares[it] ?: 0.0) > 0 }.map { p ->
        val amount = fmt(r.shares[p] ?: 0.0, cur)
        when {
            payer == ME -> t("split.owesYou", "name" to nameOf(p), "amount" to amount)
            p == ME -> t("split.youOwe", "name" to nameOf(payer), "amount" to amount)
            else -> t("split.owes", "name" to nameOf(p), "payer" to nameOf(payer), "amount" to amount)
        }
    }

/** Plain text for a chat: the bill, its charges, each share and who owes whom. */
private fun summaryText(
    billName: String,
    r: SplitResult,
    servicePct: Double,
    sstPct: Double,
    people: List<String>,
    nameOf: (String) -> String,
    payer: String,
    cur: String,
): String = buildString {
    appendLine("${billName.trim().ifEmpty { t("split.title") }} — ${fmt(r.total, cur)}")
    val parts = mutableListOf("${t("split.subtotal")} ${fmt(r.subtotal, cur)}")
    if (r.service > 0) parts += "${t("split.service")} ${servicePct.toInt()}% ${fmt(r.service, cur)}"
    if (r.sst > 0) parts += "${t("split.sst")} ${sstPct.toInt()}% ${fmt(r.sst, cur)}"
    if (r.discount > 0) parts += "${t("split.discount")} −${fmt(r.discount, cur)}"
    if (r.rounding != 0.0) parts += "${t("split.roundingAdj")} ${fmt(r.rounding, cur)}"
    appendLine(parts.joinToString(" · "))
    appendLine()
    people.forEach { p -> appendLine("${nameOf(p)}: ${fmt(r.shares[p] ?: 0.0, cur)}") }
    val owes = owesLines(r, people, nameOf, payer, cur)
    if (owes.isNotEmpty()) {
        appendLine()
        owes.forEach { appendLine(it) }
    }
}.trimEnd()
