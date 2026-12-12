package com.ledger.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/* Many generated alerts, to check the parser never crashes, stays fast, and that a taught pattern
   reads every later alert of the same kind. Seeded, so a failure always repeats. */
class CaptureFuzzTest {
    private val rnd = Random(20261213)

    private val shops = listOf(
        "KFC", "ZUS COFFEE", "XM FOOD ENTERPRISE", "7-ELEVEN", "Kedai Runcit Ali", "TEALIVE",
        "A+B (M) SDN. BHD.", "Starbucks KLCC", "MR DIY", "Family Mart", "AHMAD BIN ALI", "Nasi Kandar Pelita",
    )
    private val junk = "abcXYZ019 .,:;!?@#\$%^&*()[]{}<>/\\|+-=_~`'\"\n\t éü中文🙂RMMYR"

    private fun amount(): String {
        val v = rnd.nextInt(1, 500_000) / 100.0
        return if (v >= 1000) "%,.2f".format(java.util.Locale.US, v) else "%.2f".format(java.util.Locale.US, v)
    }

    private fun code() = (1..8).map { "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ"[rnd.nextInt(47)] }.joinToString("")

    @Test
    fun randomTextNeverCrashesAndStaysFast() {
        val t0 = System.nanoTime()
        repeat(3000) {
            val s = (0 until rnd.nextInt(0, 400)).map { junk[rnd.nextInt(junk.length)] }.joinToString("")
            parsePayment(s.take(40), s, "MYR", "App")
            isTransferAlert(s)
            val f = alertText(s.take(30), s)
            val amounts = amountChoices(f)
            val payees = payeeChoices(f)
            amounts.firstOrNull()?.let { a -> buildPattern(f, a, payees.firstOrNull())?.let { matchPattern(it, f, "App") } }
            matchPattern(s, f, "App") // the text itself as a (usually broken) pattern
        }
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("3000 random alerts took $ms ms", ms < 15_000)
    }

    @Test
    fun touchNGoAlertsAlwaysRead() {
        repeat(500) {
            val shop = shops[rnd.nextInt(shops.size)]
            val amt = amount()
            val r = parsePayment(
                "Payment To: $shop",
                "$shop: RM$amt has been deducted from your TNG e-wallet. Merchant Reference No. ${code()}",
                "MYR", "Touch 'n Go",
            )
            assertNotNull("not read: $shop RM$amt", r)
            assertEquals(amt.replace(",", "").toDouble(), r!!.amount, 0.001)
            assertTrue("empty note for $shop", r.note.isNotBlank())
        }
    }

    @Test
    fun taughtPatternReadsLaterAlertsOfTheSameKind() {
        val formats = listOf(
            { s: String, a: String, c: String -> "You've paid RM $a to $s on 12 Dec 2026 12:41 PM. Ref $c" },
            { s: String, a: String, c: String -> "Payment of MYR$a at $s was successful.\nTransaction ID: $c" },
            { s: String, a: String, c: String -> "DuitNow QR: RM$a paid to $s. Balance RM 1,000.00" },
        )
        for (fmt in formats) {
            val shop = shops[rnd.nextInt(shops.size)]
            val first = alertText("My Bank", fmt(shop, amount(), code()))
            val amountChoice = amountChoices(first).first()
            val pattern = buildPattern(first, amountChoice, shop)
            assertNotNull("couldn't teach: $first", pattern)
            repeat(100) {
                val s = shops[rnd.nextInt(shops.size)]
                val a = amount()
                val next = alertText("My Bank", fmt(s, a, code()))
                val r = matchPattern(pattern!!, next, "My Bank")
                assertNotNull("taught on [$first] but missed [$next]", r)
                assertEquals(next, a.replace(",", "").toDouble(), r!!.amount, 0.001)
                assertEquals(next, cleanMerchant(s), r.note)
            }
        }
    }

    @Test
    fun longAlertsStayFast() {
        val long = "Paid RM5.00 to KFC. " + "KFC promo text to win and earn at KFC. ".repeat(60)
        val f = alertText("Bank", long)
        val pattern = buildPattern(f, amountChoices(f).first(), "KFC")
        val other = alertText("Bank", "Paid RM5.00 to KFC. " + "something else entirely to read. ".repeat(80))
        val t0 = System.nanoTime()
        repeat(20) {
            parsePayment("Bank", long)
            payeeChoices(f)
            pattern?.let { matchPattern(it, other, "Bank") }
        }
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("long alerts took $ms ms", ms < 3_000)
    }

    @Test
    fun referenceCodesInCapitalsChangeFromAlertToAlert() {
        val first = alertText("My Bank", "Paid RM5.00 to KFC. Ref ABCDEFGH. Approval code QWERTY")
        val pattern = buildPattern(first, amountChoices(first).first(), "KFC")!!
        val next = alertText("My Bank", "Paid RM9.90 to MR DIY. Ref ZXCVBNMK. Approval code POIUYT")
        assertNotNull(matchPattern(pattern, next, "My Bank"))
    }
}
