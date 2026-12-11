package com.ledger.app.util

/* ═══════════════════════════════════════════
   PAYMENT CAPTURE — reads a payment out of a
   bank or e-wallet notification. Pure Kotlin so
   it can be unit-tested without a device.
   ═══════════════════════════════════════════ */

/** What the parser found in one notification. */
data class ParsedPayment(val amount: Double, val note: String, val transfer: Boolean = false)

/* Words that mark money sent to a person or account rather than paid to a shop. A transfer is
   often not spending (moving money to your own bank, paying a friend back), so it is flagged. */
private val TRANSFER_WORDS = listOf(
    "transfer", "transferred", "transfer to", "sent to", "you sent", "duitnow transfer",
    "fund transfer", "pindahan", "dipindahkan",
)

/** True when an alert reads as a transfer, not a payment ("Payment To:" stays a payment). */
fun isTransferAlert(text: String): Boolean =
    TRANSFER_WORDS.any { containsWord(text, it) } &&
        listOf("payment", "paid", "purchase", "spent", "pembayaran").none { containsWord(text, it) }

/* Words that mean money went out. */
private val SPEND_WORDS = listOf(
    "paid", "payment", "spent", "purchase", "purchased", "deducted", "debited", "charged",
    "transferred to", "transfer to", "sent to", "you sent", "duitnow to", "pay to",
    "transaction of", "transaction at", "card ending", "pembayaran", "dibayar", "belanja",
)

/* Words that mean money came in, or that the payment didn't go through. These win over spending
   words: "Payment received" is income, not spending. */
private val SKIP_WORDS = listOf(
    "received", "receive", "credited", "refund", "refunded", "reload", "top up", "top-up", "topup",
    "incoming", "deposit", "you got", "you've got", "otp", "tac", "verification code", "failed",
    "unsuccessful", "declined", "cancelled", "canceled", "reversed", "request", "diterima",
)

/* Words of an offer ("Get RM5 cashback when you pay…"). They skip the alert only when nothing
   says a payment actually happened, so "Paid RM10. You earned 5 points" is still captured. */
private val PROMO_WORDS = listOf("voucher", "promo", "cashback", "cash back", "reward", "earn", "win", "offer", "get")
private val DONE_WORDS = listOf("paid", "spent", "deducted", "debited", "charged", "successful", "successfully", "berjaya")

private val NUMBER = """([0-9]{1,3}(?:,[0-9]{3})+(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)"""

/* Text after "at" / "to" (or "To:", as Touch 'n Go writes it) that names where the money went, up to the next clause. */
private val MERCHANT = Regex(
    """\b(?:at|to|@|kepada|di)\s*:?\s+([^.,;:!\n]+?)(?=\s+(?:on|via|using|with|for|from|is|was|has|ref|reference|dated|at|successful|successfully|berjaya|completed)\b|[.,;:!\n]|$)""",
    RegexOption.IGNORE_CASE,
)

private fun containsWord(text: String, word: String): Boolean {
    val w = Regex.escape(word.trim())
    return Regex("""(?<![a-z])$w(?![a-z])""", RegexOption.IGNORE_CASE).containsMatchIn(text)
}

/**
 * Reads [title] and [text] of a notification. Returns null unless it looks like money leaving
 * the account in [currency] (RM and MYR always count). [fallbackNote] names the payment when no
 * merchant is found, e.g. the app's name.
 */
fun parsePayment(title: String, text: String, currency: String = "MYR", fallbackNote: String = ""): ParsedPayment? {
    val all = "$title. $text".replace(' ', ' ')
    if (SKIP_WORDS.any { containsWord(all, it) }) return null
    if (PROMO_WORDS.any { containsWord(all, it) } && DONE_WORDS.none { containsWord(all, it) }) return null
    if (SPEND_WORDS.none { containsWord(all, it) }) return null

    val tokens = buildList {
        add("RM"); add("MYR")
        add(currency)
        CURRENCIES[currency]?.symbol?.let { add(it) }
    }.distinct().sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    val amountRe = Regex("""(?:$tokens)\s?$NUMBER""", RegexOption.IGNORE_CASE)

    /* The first amount that isn't a balance ("Balance: RM 50.00"). */
    val amount = amountRe.findAll(all).firstOrNull { m ->
        val before = all.substring(maxOf(0, m.range.first - 22), m.range.first).lowercase()
        "balance" !in before && "baki" !in before && "limit" !in before
    }?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() ?: return null
    if (amount <= 0) return null

    val merchant = MERCHANT.findAll(all)
        .map { it.groupValues[1].trim() }
        .firstOrNull { m -> m.isNotEmpty() && !amountRe.containsMatchIn(m) && m.any { it.isLetter() } }
        ?.let { cleanMerchant(it) }
    return ParsedPayment(amount, merchant ?: fallbackNote, transfer = isTransferAlert(all))
}

private val SMALL_WORDS = setOf("the", "and", "of", "at", "by", "for", "dan")

/* "STARBUCKS KLCC SDN BHD" → "Starbucks Klcc"; trims trailing ids and keeps it short. */
internal fun cleanMerchant(raw: String): String {
    var m = raw.replace(Regex("""\s+"""), " ").trim()
    m = m.replace(Regex("""\b(sdn\.? ?bhd\.?|bhd\.?|plt|enterprise)\b""", RegexOption.IGNORE_CASE), "").trim()
    m = m.replace(Regex("""[\s\-#*]*\d{4,}$"""), "").trim()
    if (m.length > 40) m = m.take(40).trim()
    /* All-caps bank text reads better in title case; mixed case is kept as written. */
    if (m == m.uppercase()) {
        /* In a short shop name, short words are usually initials or brands (XM FOOD, ZUS COFFEE)
           and stay in capitals. Longer names are mostly people (AHMAD BIN ALI): all title case. */
        val words = m.split(' ')
        m = words.joinToString(" ") { w ->
            if (words.size <= 2 && w.length <= 3 && w.lowercase() !in SMALL_WORDS) w
            else w.lowercase().replaceFirstChar { it.uppercase() }
        }
    }
    return m
}

/* ═══════════════════════════════════════════
   TAUGHT PATTERNS — any app other than Touch 'n Go
   is read only after the user teaches Ledger one
   of its real alerts: which figure is the amount
   and who was paid. That alert becomes a pattern
   (the same words, with the amount, the payee and
   any codes or dates left open).
   ═══════════════════════════════════════════ */

/** Touch 'n Go eWallet: the one app read out of the box, with [parsePayment]. */
const val TNG_PKG = "my.com.tngdigital.ewallet"

/** Title and text as one string, with whitespace evened out, the form patterns are built on. */
fun alertText(title: String, body: String): String {
    fun norm(x: String) = x.replace('\u00A0', ' ').replace(Regex("""[ \t\r]+"""), " ")
        .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    return listOf(norm(title), norm(body)).filter { it.isNotEmpty() }.joinToString("\n")
}

/** One figure in an alert that could be the amount paid; [range] is its place in [alertText]. */
data class AmountChoice(val value: Double, val shown: String, val range: IntRange)

private val ANY_NUMBER = Regex("""(?<![0-9.,])(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\.[0-9]{1,2})?(?![0-9])""")

/** The figures in [text] a user can pick as the amount — decimals or ones after a currency first. */
fun amountChoices(text: String): List<AmountChoice> =
    ANY_NUMBER.findAll(text).mapNotNull { m ->
        val v = m.value.replace(",", "").toDoubleOrNull() ?: return@mapNotNull null
        if (v <= 0) return@mapNotNull null
        val before = text.substring(maxOf(0, m.range.first - 4), m.range.first)
        val money = '.' in m.value || Regex("""(RM|MYR|\$|€|£|¥|₩|฿)\s?$""", RegexOption.IGNORE_CASE).containsMatchIn(before)
        if (!money) return@mapNotNull null
        AmountChoice(v, m.value, m.range)
    }.toList()

/**
 * Phrases in [text] that could name who was paid, likeliest first: the words after "to" / "at",
 * then runs of capitalised words (NASI KANDAR PELITA), then the alert split at its punctuation.
 * Times, dates and codes are left out.
 */
fun payeeChoices(text: String): List<String> {
    val afterTo = MERCHANT.findAll(text).map { it.groupValues[1] }
    val capsWord = """[A-Z0-9&'.\-]*[A-Z][A-Z0-9&'.\-]*(?![a-z])"""
    val capsRuns = Regex("""(?<![A-Za-z])$capsWord(?: +$capsWord)*""")
        .findAll(text).map { it.value }.filter { r -> r.count { it.isLetter() } >= 3 }
    val pieces = text.split(Regex("""\n|[:;!·]\s|\.(?=\s|$)|,\s|\s-\s|:$"""))
    return (afterTo + capsRuns + pieces)
        .map { it.trim().trimEnd('.', ':', ',') }
        .filter { p ->
            p.length in 2..48 && p.any { it.isLetter() } &&
                ANY_NUMBER.find(p)?.value?.contains('.') != true &&
                p.split(' ').any { !isCode(it) }
        }
        .distinctBy { it.lowercase() }
        .take(8)
        .toList()
}

/* A word with a digit in it, or a long one in mixed case (kH2BLuUZ), is a code, date, time or
   reference that changes from alert to alert. */
private val DATE_WORDS = setOf(
    "am", "pm", "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
    "january", "february", "march", "april", "june", "july", "august", "september", "october", "november",
    "december", "mon", "tue", "wed", "thu", "fri", "sat", "sun", "monday", "tuesday", "wednesday",
    "thursday", "friday", "saturday", "sunday", "today", "yesterday",
)

private fun isCode(w: String): Boolean =
    w.any { it.isDigit() } || w.trim('.', ',', ':', ';', '(', ')').lowercase() in DATE_WORDS || (w.length >= 6 && w.drop(1).any { it.isUpperCase() } && w.drop(1).any { it.isLowerCase() })

private fun literalRegex(segment: String): String = buildString {
    Regex("""\s+|\S+""").findAll(segment).forEach { t ->
        when {
            t.value.isBlank() -> append("""\s+""")
            isCode(t.value) -> append("""\S+?""")
            else -> append(Regex.escape(t.value))
        }
    }
}

/**
 * Builds a pattern from one alert's [text] (from [alertText]): [amount] is the figure the user
 * picked, [payee] the phrase naming who was paid (null to use the app's name). Every place the
 * payee appears is left open, so a title like "Payment To: X" matches whoever is paid next.
 * Returns null if the result wouldn't read the alert it came from.
 */
fun buildPattern(text: String, amount: AmountChoice, payee: String?): String? {
    data class Span(val range: IntRange, val kind: Int) // 0 amount, 1 payee (captured), 2 payee (again)
    val spans = mutableListOf(Span(amount.range, 0))
    if (!payee.isNullOrBlank()) {
        var first = true
        Regex(Regex.escape(payee), RegexOption.IGNORE_CASE).findAll(text).forEach { m ->
            if (m.range.first > amount.range.last || m.range.last < amount.range.first) {
                spans += Span(m.range, if (first) 1 else 2); first = false
            }
        }
        if (first) return null
    }
    spans.sortBy { it.range.first }
    val sb = StringBuilder("^")
    var at = 0
    for (sp in spans) {
        if (sp.range.first < at) return null
        sb.append(literalRegex(text.substring(at, sp.range.first)))
        sb.append(
            when (sp.kind) {
                0 -> """(?<amt>[0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
                1 -> """(?<who>.+?)"""
                else -> """.+?"""
            }
        )
        at = sp.range.last + 1
    }
    sb.append(literalRegex(text.substring(at))).append("$")
    val pattern = sb.toString()
    val back = matchPattern(pattern, text, "") ?: return null
    return if (kotlin.math.abs(back.amount - amount.value) < 0.005) pattern else null
}

/** Reads an alert with a taught pattern; null when it doesn't fit. */
fun matchPattern(pattern: String, text: String, fallbackNote: String, transfer: Boolean = false): ParsedPayment? {
    val m = runCatching { Regex(pattern, RegexOption.IGNORE_CASE).find(text) }.getOrNull() ?: return null
    val amount = m.groups["amt"]?.value?.replace(",", "")?.toDoubleOrNull() ?: return null
    if (amount <= 0) return null
    val who = runCatching { m.groups["who"]?.value }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    return ParsedPayment(amount, who?.let { cleanMerchant(it) } ?: fallbackNote, transfer)
}

/** Package names of payment apps common in Malaysia, suggested first in the app picker. */
val KNOWN_PAYMENT_APPS = setOf(
    "my.com.tngdigital.ewallet",   // Touch 'n Go eWallet
    "com.maybank2u.life",          // MAE
    "com.cimb.octo",
    "com.cimbmalaysia",
    "my.com.rhbgroup.rhbmobilebanking",
    "com.pbb.mypb",                // Public Bank
    "my.com.hongleongconnect.mobile",
    "com.ambank.ambankonline",
    "com.grabtaxi.passenger",
    "com.shopee.my",
    "my.com.myboost",
    "com.bigpay.bigpay",
    "com.gxbank.app",
    "my.com.aeonbank",
)

private val PAYMENT_LABEL_HINTS = listOf(
    "bank", "pay", "wallet", "mae", "maybank", "cimb", "rhb", "public", "hong leong", "ambank",
    "touch 'n go", "tng", "grab", "shopee", "boost", "bsn", "bank islam", "uob", "ocbc", "hsbc",
    "alliance", "affin", "gx", "aeon", "setel", "card",
)

/** True for apps that are probably a bank or wallet, so the picker can list them first. */
fun looksLikePaymentApp(pkg: String, label: String): Boolean =
    pkg in KNOWN_PAYMENT_APPS || PAYMENT_LABEL_HINTS.any { label.lowercase().contains(it) }
