package com.ledger.app.util

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/* ═══════════════════════════════════════════
   BILL SPLITTING — pure maths, no UI. A receipt is a list of items, each shared equally by the
   people who had it; charges (service charge, SST, discount, rounding) are then shared in
   proportion to what each person ordered, the way a restaurant bill really divides.
   ═══════════════════════════════════════════ */

/** One line on the receipt. [people] share it equally; empty means everyone. */
data class SplitItem(
    val id: String,
    val name: String,
    val price: Double,
    val qty: Int = 1,
    val people: Set<String> = emptySet(),
) {
    val line: Double get() = price * qty.coerceAtLeast(1)
}

/**
 * The charges on top of the items. Malaysian receipts put the service charge on the subtotal and
 * SST on the subtotal plus the service charge; [discount] is a flat amount off the bill, and
 * [roundTo5Sen] applies the 5-sen rounding mechanism to the final total.
 */
data class SplitCharges(
    val servicePct: Double = 0.0,
    val sstPct: Double = 0.0,
    val discount: Double = 0.0,
    val roundTo5Sen: Boolean = false,
)

data class SplitResult(
    val subtotal: Double,
    val service: Double,
    val sst: Double,
    val discount: Double,
    val rounding: Double,
    val total: Double,
    /** Each person's share of [total], in cents-exact amounts that add up to it. */
    val shares: Map<String, Double>,
    /** Each person's share of the items alone, before charges. */
    val itemShares: Map<String, Double>,
)

private fun cents(v: Double): Long = (v * 100).roundToLong()
private fun money(c: Long): Double = c / 100.0

/** Round a total to the nearest 5 sen (Bank Negara's rounding mechanism for cash bills). */
fun roundTo5Sen(v: Double): Double {
    val c = cents(v)
    val r = c % 5
    return money(if (r >= 3) c + (5 - r) else c - r)
}

/**
 * Split [items] between [people] (in display order; the first is "me"). Each share is a whole
 * number of cents and the shares add up exactly to the total: the leftover cents from rounding go
 * to whoever had the largest fractional remainder.
 */
fun computeSplit(people: List<String>, items: List<SplitItem>, charges: SplitCharges): SplitResult {
    val everyone = people.toSet()
    val itemShares = LinkedHashMap<String, Double>().apply { people.forEach { put(it, 0.0) } }
    for (item in items) {
        if (item.line <= 0) continue
        val who = item.people.filter { it in everyone }.ifEmpty { people }
        if (who.isEmpty()) continue
        val each = item.line / who.size
        for (p in who) itemShares[p] = (itemShares[p] ?: 0.0) + each
    }
    val subtotal = items.sumOf { it.line.coerceAtLeast(0.0) }
    val service = money(cents(subtotal * charges.servicePct.coerceIn(0.0, 100.0) / 100))
    val sst = money(cents((subtotal + service) * charges.sstPct.coerceIn(0.0, 100.0) / 100))
    val beforeDiscount = subtotal + service + sst
    val discount = charges.discount.coerceIn(0.0, beforeDiscount)
    val raw = money(cents(beforeDiscount - discount))
    val total = if (charges.roundTo5Sen) roundTo5Sen(raw) else raw
    val rounding = money(cents(total - raw))

    /* Shares in proportion to each person's items, then whole cents by largest remainder. */
    val shares = LinkedHashMap<String, Double>()
    val totalCents = cents(total)
    if (subtotal > 0 && people.isNotEmpty()) {
        val exact = people.associateWith { (itemShares[it] ?: 0.0) / subtotal * totalCents }
        val floors = exact.mapValues { floor(it.value).toLong() }
        var left = totalCents - floors.values.sum()
        val order = people.sortedByDescending { exact.getValue(it) - floors.getValue(it) }
        val extra = HashMap<String, Long>()
        for (p in order) {
            if (left <= 0) break
            if ((itemShares[p] ?: 0.0) <= 0) continue
            extra[p] = 1; left--
        }
        for (p in people) shares[p] = money(floors.getValue(p) + (extra[p] ?: 0))
    } else {
        people.forEach { shares[it] = 0.0 }
    }
    return SplitResult(
        subtotal = money(cents(subtotal)),
        service = service,
        sst = sst,
        discount = money(cents(discount)),
        rounding = rounding,
        total = total,
        shares = shares,
        itemShares = itemShares.mapValues { money(cents(it.value)) },
    )
}

/** True when the shares add up to the total to the cent — a guard the UI can show. */
fun SplitResult.balanced(): Boolean = abs(cents(shares.values.sum()) - cents(total)) == 0L
