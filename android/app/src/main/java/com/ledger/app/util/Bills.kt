package com.ledger.app.util

import com.ledger.app.data.Expense
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/* ═══════════════════════════════════════════
   BILL SPREADING — an automated spend can be counted over a window of days instead of
   landing on the day it was paid. Each day of the window sets aside an equal slice of the
   bill out of that day's allowance, and the bill itself no longer counts as that day's
   spending. The same rules live in the web app's src/lib/bills.js.
   ═══════════════════════════════════════════ */

/** How an automation's spend counts against the budget (`Rule.alloc`). */
object BillAlloc {
    /** The whole amount lands on the day it is paid (the original behaviour). */
    const val DAY = "day"
    /** Spread from the day it is paid to the end of that calendar month. */
    const val MONTH = "month"
    /** Spread from the day it is paid until the day before the next payment. */
    const val SPREAD = "spread"

    val all = listOf(DAY, MONTH, SPREAD)
}

/** A window longer than this is treated as malformed rather than walked day by day. */
private const val MAX_SPREAD_DAYS = 400L

/**
 * The spread window (`from` to `to`, inclusive) for a payment made on [day] by a rule with
 * this [alloc], or null when the payment simply lands on its day.
 */
fun spreadWindowFor(alloc: String, day: LocalDate, freq: String, anchor: LocalDate, every: Int = 1): Pair<String, String>? =
    when (alloc) {
        BillAlloc.MONTH -> todayKey(day) to todayKey(day.withDayOfMonth(day.lengthOfMonth()))
        BillAlloc.SPREAD -> {
            val until = advanceDate(day, freq, anchor, every).minusDays(1)
            todayKey(day) to todayKey(if (until.isBefore(day)) day else until)
        }
        else -> null
    }

/** The expense's spread window as dates, or null when it counts on its own day. */
fun Expense.spreadDates(): Pair<LocalDate, LocalDate>? {
    val from = parseDateOrNull(spreadFrom) ?: return null
    val to = parseDateOrNull(spreadTo) ?: return null
    if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > MAX_SPREAD_DAYS) return null
    return from to to
}

/**
 * Spending split for the allowance maths: [spentByDay] holds what each day actually spent
 * (spread bills excluded) and [reservedByDay] holds each day's share of the spread bills.
 */
data class BillSplit(
    val spentByDay: Map<String, Double>,
    val reservedByDay: Map<String, Double>,
)

fun splitSpending(expenses: List<Expense>): BillSplit {
    val spent = HashMap<String, Double>()
    val reserved = HashMap<String, Double>()
    for (e in expenses) {
        val window = e.spreadDates()
        if (window == null) {
            spent[e.date] = (spent[e.date] ?: 0.0) + e.amount
            continue
        }
        val (from, to) = window
        val days = ChronoUnit.DAYS.between(from, to) + 1
        val slice = e.amount / days
        var d = from
        while (!d.isAfter(to)) {
            val k = todayKey(d)
            reserved[k] = (reserved[k] ?: 0.0) + slice
            d = d.plusDays(1)
        }
    }
    return BillSplit(spent, reserved)
}
