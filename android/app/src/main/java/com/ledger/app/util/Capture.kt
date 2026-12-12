package com.ledger.app.util

/* ═══════════════════════════════════════════
   PAYMENT CAPTURE — reads a payment out of a
   bank or e-wallet notification. Pure Kotlin so
   it can be unit-tested without a device.
   ═══════════════════════════════════════════ */

/** What the parser found in one notification. */
data class ParsedPayment(val amount: Double, val note: String, val transfer: Boolean = false)

/** Any of [w] as a whole word, in any case. Built once, so each check is a single regex pass. */
private fun words(vararg w: String) =
    Regex("""(?<![A-Za-z])(?:${w.joinToString("|") { Regex.escape(it) }})(?![A-Za-z])""", RegexOption.IGNORE_CASE)

/* Money sent to a person or account rather than paid to a shop. A transfer is often not spending
   (moving money to your own bank, paying a friend back), so it is flagged. */
private val TRANSFER = words("transfer", "transferred", "sent to", "you sent", "pindahan", "pemindahan", "dipindahkan")
private val PAYMENT = words("payment", "paid", "purchase", "spent", "pembayaran", "bayaran")

/** True when an alert reads as a transfer, not a payment ("Payment To:" stays a payment). */
fun isTransferAlert(text: String): Boolean = TRANSFER.containsMatchIn(text) && !PAYMENT.containsMatchIn(text)

/* Money went out. */
private val SPEND = words(
    "paid", "payment", "spent", "purchase", "purchased", "deducted", "debited", "charged",
    "transferred to", "transfer to", "sent to", "you sent", "duitnow to", "pay to",
    "transaction of", "transaction at", "card ending", "pembayaran", "bayaran", "dibayar", "ditolak", "belanja",
)

/* Never spending: it didn't go through, was given back, is a code, or is a reload of the wallet. */
private val NOT_SPENDING = words(
    "refund", "refunded", "reversed", "reversal", "failed", "unsuccessful", "declined", "cancelled", "canceled",
    "otp", "tac", "verification code", "request", "reload", "reloaded", "top up", "top-up", "topup",
)

/* Money came in — unless the alert also says money clearly went out ("You paid RM8. You will
   receive 8 points", "Paid RM50 for deposit"). "Payment received" is income. */
private val INCOMING = words("received", "receive", "credited", "incoming", "deposit", "you got", "you've got", "diterima")
private val MONEY_OUT = words("paid", "spent", "deducted", "debited", "charged", "purchased", "dibayar", "ditolak")

/* Words of an offer ("Get RM5 cashback when you pay…"). They skip the alert only when nothing
   says a payment actually happened, so "Paid RM10. You earned 5 points" is still captured. */
private val PROMO = words("voucher", "promo", "cashback", "cash back", "reward", "earn", "win", "offer", "get")
private val DONE = words("paid", "spent", "deducted", "debited", "charged", "successful", "successfully", "berjaya", "ditolak")

/* An amount in the same clause right after one of these is a balance, limit or reward, not the payment. */
private val NOT_THE_PAYMENT = Regex(
    """(?:balance|baki|limit|bal|cashback|cash back|reward|rebate)(?![A-Za-z])[^.!\n]{0,12}$""",
    RegexOption.IGNORE_CASE,
)

/* A money figure: whole, with thousands commas, or with 1–2 decimals — never part of a longer
   number or a date like 11.12.2026. */
private const val NUMBER = """([0-9]{1,3}(?:,[0-9]{3})+(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)(?![0-9]|\.[0-9])"""

/* Text after "at" / "to" / "@" (or "To:", as Touch 'n Go writes it) that names where the money went, up to the next clause. */
private val MERCHANT = Regex(
    """(?:\b(?:at|to|kepada|di)|@)\s*:?\s+([^.,;:!\n]+?)(?=\s+(?:on|via|using|with|for|from|is|was|has|ref|reference|dated|at|successful|successfully|berjaya|completed)\b|[.,;:!\n]|$)""",
    RegexOption.IGNORE_CASE,
)

/* "Sdn. Bhd." would end the merchant at its dot, so it is dropped before looking for one. */
private val COMPANY_SUFFIX = Regex("""\b(?:sdn\.?\s?bhd\.?|bhd\.?|plt|enterprise)(?![A-Za-z])""", RegexOption.IGNORE_CASE)

/**
 * Reads [title] and [text] of a notification. Returns null unless it looks like money leaving
 * the account in [currency] (RM and MYR always count). [fallbackNote] names the payment when no
 * merchant is found, e.g. the app's name.
 */
fun parsePayment(title: String, text: String, currency: String = "MYR", fallbackNote: String = ""): ParsedPayment? {
    val all = "$title. $text".replace('\u00A0', ' ')
    if (NOT_SPENDING.containsMatchIn(all)) return null
    if (INCOMING.containsMatchIn(all) && !MONEY_OUT.containsMatchIn(all)) return null
    if (PROMO.containsMatchIn(all) && !DONE.containsMatchIn(all)) return null
    if (!SPEND.containsMatchIn(all)) return null

    val tokens = buildList {
        add("RM"); add("MYR")
        add(currency)
        CURRENCIES[currency]?.symbol?.let { add(it) }
    }.distinct().sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    val amountRe = Regex("""(?<![A-Za-z])(?:$tokens)\s?$NUMBER""", RegexOption.IGNORE_CASE)

    val amount = amountRe.findAll(all).firstOrNull { m ->
        !NOT_THE_PAYMENT.containsMatchIn(all.substring(maxOf(0, m.range.first - 30), m.range.first))
    }?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() ?: return null
    if (amount <= 0) return null

    val merchant = MERCHANT.findAll(COMPANY_SUFFIX.replace(all, ""))
        .map { it.groupValues[1].trim() }
        .firstOrNull { m -> m.isNotEmpty() && !amountRe.containsMatchIn(m) && m.any { it.isLetter() } }
        ?.let { cleanMerchant(it) }
        ?.takeIf { it.isNotEmpty() }
    return ParsedPayment(amount, merchant ?: fallbackNote, transfer = isTransferAlert(all))
}

private val SMALL_WORDS = setOf("the", "and", "of", "at", "by", "for", "dan")

/* "STARBUCKS KLCC SDN BHD" → "Starbucks Klcc"; trims trailing ids and keeps it short. */
internal fun cleanMerchant(raw: String): String {
    var m = COMPANY_SUFFIX.replace(raw, "").replace(Regex("""\s+"""), " ").trim()
    m = m.replace(Regex("""[\s\-#*]*\d{4,}$"""), "").trim()
    if (m.length > 40) m = m.take(40).trim()
    /* All-caps bank text reads better in title case; mixed case is kept as written. */
    if (m == m.uppercase()) {
        /* In a short shop name, short words are usually initials or brands (XM FOOD, ZUS COFFEE)
           and stay in capitals. Longer names are mostly people (AHMAD BIN ALI): all title case. */
        val words = m.split(' ')
        m = words.joinToString(" ") { w ->
            if (words.size <= 2 && w.length <= 3 && w.lowercase() !in SMALL_WORDS) w
            else w.lowercase().let { lw ->
                /* The first letter, not the first character: 7-ELEVEN → 7-Eleven. */
                val i = lw.indexOfFirst { it.isLetter() }
                if (i < 0) lw else lw.substring(0, i) + lw[i].uppercaseChar() + lw.substring(i + 1)
            }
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

private val ANY_NUMBER = Regex(
    """(?<![0-9.,])(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\.[0-9]{1,2})?(?![0-9]|\.[0-9]|\s?[AaPp][Mm](?![A-Za-z]))"""
)
private val CURRENCY_BEFORE = Regex("""(RM|MYR|\$|€|£|¥|₩|฿)\s?$""", RegexOption.IGNORE_CASE)

/** The figures in [text] a user can pick as the amount — decimals or ones after a currency. Times
    (12.41pm) and dates (11.12.2026) are left out. */
fun amountChoices(text: String): List<AmountChoice> =
    ANY_NUMBER.findAll(text).mapNotNull { m ->
        val v = m.value.replace(",", "").toDoubleOrNull() ?: return@mapNotNull null
        val money = '.' in m.value || CURRENCY_BEFORE.containsMatchIn(text.substring(maxOf(0, m.range.first - 4), m.range.first))
        if (v <= 0 || !money) null else AmountChoice(v, m.value, m.range)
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
                p.split(' ').any { !isCode(it) } &&
                p.uppercase() !in CURRENCIES && !p.equals("RM", ignoreCase = true)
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

private val NUMBERED_NAME = Regex("""[0-9]{1,2}-[A-Za-z]{3,}""") // 7-ELEVEN

private fun isCode(w: String): Boolean {
    val t = w.trim('.', ',', ':', ';', '(', ')')
    return (t.any { it.isDigit() } && !NUMBERED_NAME.matches(t)) || t.lowercase() in DATE_WORDS ||
        (t.length >= 6 && t.drop(1).any { it.isUpperCase() } && t.drop(1).any { it.isLowerCase() })
}

/* The word after one of these is a reference that changes every time, even in plain capitals (Ref ABCDEFGH). */
private val REF_LABELS = setOf("ref", "reference", "no", "id", "code", "txn", "approval", "trx", "rujukan")

private fun literalRegex(segment: String): String = buildString {
    var afterLabel = false
    Regex("""\s+|\S+""").findAll(segment).forEach { t ->
        val w = t.value
        when {
            w.isBlank() -> append("""\s+""")
            isCode(w) || afterLabel && w.trim('.', ',', ':', ';').length >= 4 -> append("""\S+?""")
            else -> append(Regex.escape(w))
        }
        if (w.isNotBlank()) afterLabel = w.trim('.', ',', ':', ';', '#').lowercase() in REF_LABELS
    }
}

/**
 * Builds a pattern from one alert's [text] (from [alertText]): [amount] is the figure the user
 * picked, [payee] the phrase naming who was paid (null to use the app's name). Every place the
 * payee appears as a whole word is left open (later places must repeat the first), so a title
 * like "Payment To: X" matches whoever is paid next. Returns null if the result wouldn't read
 * back the alert it came from.
 */
fun buildPattern(text: String, amount: AmountChoice, payee: String?): String? {
    val open = mutableListOf(amount.range to """(?<amt>[0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
    if (!payee.isNullOrBlank()) {
        val found = Regex("""(?<![A-Za-z0-9])${Regex.escape(payee)}(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
            .findAll(text).map { it.range }
            .filter { it.first > amount.range.last || it.last < amount.range.first }.toList()
        if (found.isEmpty()) return null
        open += found.mapIndexed { i, r -> r to if (i == 0) "(?<who>.+?)" else """\k<who>""" }
    }
    open.sortBy { it.first.first }
    val sb = StringBuilder("^")
    var at = 0
    for ((range, group) in open) {
        sb.append(literalRegex(text.substring(at, range.first))).append(group)
        at = range.last + 1
    }
    val pattern = sb.append(literalRegex(text.substring(at))).append("$").toString()
    val back = matchPattern(pattern, text, "") ?: return null
    val ok = kotlin.math.abs(back.amount - amount.value) < 0.005 &&
        back.note == (payee?.let { cleanMerchant(it) } ?: "")
    return if (ok) pattern else null
}

/** Reads an alert with a taught pattern; null when it doesn't fit, or says the payment didn't go through. */
fun matchPattern(pattern: String, text: String, fallbackNote: String, transfer: Boolean = false): ParsedPayment? =
    runCatching {
        if (NOT_SPENDING.containsMatchIn(text)) return null
        val m = Regex(pattern, RegexOption.IGNORE_CASE).find(text) ?: return null
        val amount = m.groups["amt"]?.value?.replace(",", "")?.toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        val who = if ("(?<who>" in pattern) m.groups["who"]?.value?.let { cleanMerchant(it) } else null
        ParsedPayment(amount, who?.takeIf { it.isNotEmpty() } ?: fallbackNote, transfer)
    }.getOrNull()

/** Package names of payment apps common in Malaysia, suggested first in the app picker. */
val KNOWN_PAYMENT_APPS = setOf(
    TNG_PKG,                       // Touch 'n Go eWallet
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
