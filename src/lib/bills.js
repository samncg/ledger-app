/* ═══════════════════════════════════════════
   BILL SPREADING — an automated spend can be counted over a window of days instead of
   landing on the day it was paid. Each day of the window sets aside an equal slice of the
   bill out of that day's allowance, and the bill itself no longer counts as that day's
   spending. Same rules as the Android app's util/Bills.kt.
   ═══════════════════════════════════════════ */
import { addDays, advanceDate, dayDiff, todayKey } from './helpers';

/* How an automation's spend counts against the budget (rule.alloc):
   day    — the whole amount lands on the day it is paid (the original behaviour)
   month  — spread from the day it is paid to the end of that calendar month
   spread — spread from the day it is paid until the day before the next payment
   (with an "every N days" rule that is exactly the N days the payment covers) */
export const BILL_ALLOC = ['day', 'month', 'spread'];

/* A window longer than this is treated as malformed rather than walked day by day. */
const MAX_SPREAD_DAYS = 400;
const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

/* The spread window {from,to} (inclusive date keys) for a payment made on `day` by a rule
   with this alloc, or null when the payment simply lands on its day. */
export const spreadWindowFor = (alloc, day, freq, anchor, every) => {
  if (alloc === 'month') {
    const d = new Date(day + 'T00:00:00');
    return { from: day, to: todayKey(new Date(d.getFullYear(), d.getMonth() + 1, 0)) };
  }
  if (alloc === 'spread') {
    const until = addDays(todayKey(advanceDate(day, freq, anchor, every)), -1);
    return { from: day, to: until < day ? day : until };
  }
  return null;
};

/* The expense's spread window, or null when it counts on its own day. */
export const spreadDates = e => {
  const from = e && e.spreadFrom, to = e && e.spreadTo;
  if (!DATE_RE.test(from || '') || !DATE_RE.test(to || '')) return null;
  const len = dayDiff(from, to);
  if (!(len >= 0) || len > MAX_SPREAD_DAYS) return null;
  return { from, to };
};

/* Spending split for the allowance maths: spentByDay holds what each day actually spent
   (spread bills excluded), reservedByDay holds each day's share of the spread bills. */
export const splitSpending = expenses => {
  const spentByDay = {}, reservedByDay = {};
  for (const e of expenses) {
    const w = spreadDates(e);
    if (!w) { spentByDay[e.date] = (spentByDay[e.date] || 0) + e.amount; continue; }
    const slice = e.amount / (dayDiff(w.from, w.to) + 1);
    for (let d = w.from; d <= w.to; d = addDays(d, 1)) reservedByDay[d] = (reservedByDay[d] || 0) + slice;
  }
  return { spentByDay, reservedByDay };
};
