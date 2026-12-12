package com.ledger.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptureTest {
    private fun p(title: String, text: String) = parsePayment(title, text, "MYR", "Wallet")

    @Test
    fun paymentToMerchant() {
        val r = p("Payment successful", "Payment of RM12.50 to Starbucks KLCC successful.")!!
        assertEquals(12.50, r.amount, 0.0)
        assertEquals("Starbucks KLCC", r.note)
    }

    @Test
    fun cardSpendWithThousandsAndCaps() {
        val r = p("Card transaction", "You have spent MYR 1,234.00 at ZUS COFFEE SDN BHD on 10/12 using card ending 1234.")!!
        assertEquals(1234.0, r.amount, 0.0)
        assertEquals("ZUS Coffee", r.note)
    }

    @Test
    fun skipsBalanceAmount() {
        val r = p("eWallet", "Balance: RM 80.00. You paid RM 5.20 at 7-Eleven.")!!
        assertEquals(5.20, r.amount, 0.0)
        assertEquals("7-Eleven", r.note)
    }

    @Test
    fun ignoresIncomingMoney() {
        assertNull(p("Money in", "You have received RM50.00 from Ali."))
        assertNull(p("Reload", "Reload of RM100.00 successful."))
        assertNull(p("Refund", "Refund of RM9.90 credited to your wallet."))
    }

    @Test
    fun ignoresPromos() {
        assertNull(p("Deal!", "Get RM5 cashback when you make a payment with eWallet today!"))
    }

    @Test
    fun keepsPaymentWithRewardLine() {
        val r = p("Paid", "You paid RM8.00 to Kedai Ali. You earned 8 points!")!!
        assertEquals(8.0, r.amount, 0.0)
        assertEquals("Kedai Ali", r.note)
    }

    @Test
    fun fallsBackToAppName() {
        val r = p("Payment", "RM3.00 has been deducted from your account.")!!
        assertEquals(3.0, r.amount, 0.0)
        assertEquals("Wallet", r.note)
    }

    @Test
    fun ignoresNonPayments() {
        assertNull(p("Hello", "Your statement is ready."))
        assertNull(p("Security", "Your OTP for payment of RM10.00 is 123456."))
    }

    /* A real Touch 'n Go eWallet alert, word for word. */
    @Test
    fun touchNGoPayment() {
        val r = parsePayment(
            "Payment To: XM FOOD ENTERPRISE",
            "XM FOOD ENTERPRISE: RM5.00 has been deducted from your TNG e-wallet. Merchant Reference No. kH2BLuUZ",
            "MYR", "Touch 'n Go eWallet",
        )!!
        assertEquals(5.0, r.amount, 0.0)
        assertEquals("XM Food", r.note)
    }

    /* Teaching: one real alert becomes a pattern that reads the next one from the same app. */
    @Test
    fun taughtPatternReadsTheNextAlert() {
        val first = alertText(
            "Payment To: XM FOOD ENTERPRISE",
            "XM FOOD ENTERPRISE: RM5.00 has been deducted from your TNG e-wallet. Merchant Reference No. kH2BLuUZ",
        )
        val amount = amountChoices(first).single()
        assertEquals(5.0, amount.value, 0.0)
        assert("XM FOOD ENTERPRISE" in payeeChoices(first))
        val pattern = buildPattern(first, amount, "XM FOOD ENTERPRISE")!!

        val next = alertText(
            "Payment To: KEDAI MAMAK HAMID",
            "KEDAI MAMAK HAMID: RM1,250.50 has been deducted from your TNG e-wallet. Merchant Reference No. Zq9TT",
        )
        val r = matchPattern(pattern, next, "TNG")!!
        assertEquals(1250.50, r.amount, 0.0)
        assertEquals("Kedai Mamak Hamid", r.note)

        /* Same app, different kind of alert: not read. */
        assertNull(matchPattern(pattern, alertText("Money In", "RM50.00 has been credited to your TNG e-wallet."), "TNG"))
    }

    @Test
    fun taughtPatternWithoutPayeeUsesAppName() {
        val text = alertText("MAE", "You've spent RM 23.90 on your debit card on 11 Dec 2026, 12:41 PM.")
        val amount = amountChoices(text).first()
        val pattern = buildPattern(text, amount, null)!!
        val r = matchPattern(pattern, alertText("MAE", "You've spent RM 8.00 on your debit card on 2 Jan 2027, 9:05 AM."), "MAE")!!
        assertEquals(8.0, r.amount, 0.0)
        assertEquals("MAE", r.note)
    }

    @Test
    fun payeeChoicesFindNameInsideASentence() {
        val text = alertText("MAE", "You have made a DuitNow QR payment of RM 23.90 to NASI KANDAR PELITA on 11 Dec 2026, 12:41 PM.")
        val choices = payeeChoices(text)
        assertEquals("NASI KANDAR PELITA", choices.first())
        assert(choices.none { "12:41" in it })
        val pattern = buildPattern(text, amountChoices(text).single(), "NASI KANDAR PELITA")!!
        val r = matchPattern(
            pattern,
            alertText("MAE", "You have made a DuitNow QR payment of RM 6.50 to KEDAI RUNCIT AH SENG on 3 Jan 2027, 8:02 AM."),
            "MAE",
        )!!
        assertEquals(6.5, r.amount, 0.0)
        assertEquals("Kedai Runcit Ah Seng", r.note)
    }

    @Test
    fun transfersAreMarkedApartFromPayments() {
        val tf = parsePayment("Transfer To: AHMAD BIN ALI", "RM20.00 has been transferred to AHMAD BIN ALI from your TNG e-wallet.", "MYR", "TNG")!!
        assertEquals(20.0, tf.amount, 0.0)
        assertEquals(true, tf.transfer)
        assertEquals("Ahmad Bin Ali", tf.note)
        val pay = parsePayment(
            "Payment To: XM FOOD ENTERPRISE",
            "XM FOOD ENTERPRISE: RM5.00 has been deducted from your TNG e-wallet. Merchant Reference No. kH2BLuUZ",
            "MYR", "TNG",
        )!!
        assertEquals(false, pay.transfer)
    }

    /* ── Cases from the round-2 review ── */

    private fun teach(title: String, body: String, payee: String?): String {
        val f = alertText(title, body)
        return buildPattern(f, amountChoices(f).first { it.value > 1 }, payee)!!
    }

    @Test
    fun taughtPayeeIsMatchedAsAWholeWord() {
        val pat = teach("Bank", "Instant Transfer of RM 50.00 to TAN successful.", "TAN")
        val r = matchPattern(pat, alertText("Bank", "Instant Transfer of RM 20.00 to LIM KOK WAI successful."), "Bank")!!
        assertEquals(20.0, r.amount, 0.0)
        assertEquals("Lim Kok Wai", r.note)
    }

    @Test
    fun taughtPatternSkipsRefunds() {
        val pat = teach("Bank", "RM 12.00 paid to KFC", "KFC")
        assertEquals(12.0, matchPattern(pat, alertText("Bank", "RM 12.00 paid to McD"), "Bank")!!.amount, 0.0)
        assertNull(matchPattern(pat, alertText("Bank", "RM 12.00 paid to KFC refunded"), "Bank"))
    }

    @Test
    fun repeatedPayeeStaysFast() {
        val body = "Paid RM5.00 to KFC. KFC thanks you. KFC KFC KFC KFC rewards."
        val pat = teach("Bank", body, "KFC")
        val junk = alertText("Bank", "Paid RM5.00 to " + "ABC ".repeat(200) + " thanks you.")
        val t0 = System.nanoTime()
        matchPattern(pat, junk, "Bank")
        assert((System.nanoTime() - t0) / 1_000_000 < 200) { "matching took too long" }
    }

    @Test
    fun balanceInAnEarlierSentenceDoesNotHideThePayment() {
        assertEquals(5.20, p("eWallet", "Balance RM80.00. Paid RM5.20 at KK Mart.")!!.amount, 0.0)
        assertEquals(5.00, p("Payment", "Wallet balance low. Paid RM5.00 at KFC.")!!.amount, 0.0)
    }

    @Test
    fun rewardLinesDoNotDropAPayment() {
        assertEquals(8.0, p("Paid", "You paid RM8.00 to Kedai Ali. You will receive 8 points!")!!.amount, 0.0)
        assertEquals(50.0, p("Payment", "You paid RM 50.00 to Sunway Hotel for deposit.")!!.amount, 0.0)
        assertNull(p("Payment received", "You received RM20.00 from Ali."))
    }

    @Test
    fun cashbackAndReferenceNumbersAreNotTheAmount() {
        assertEquals(10.0, p("Payment successful", "Cashback RM0.50 earned! You paid RM 10.00 at KFC.")!!.amount, 0.0)
        assertEquals(5.0, p("Payment", "Ref TRM123456. You paid RM5.00 to KFC")!!.amount, 0.0)
    }

    @Test
    fun merchantNamesWithDigitsAndDots() {
        assertEquals("7-Eleven", p("Payment", "You paid RM5.00 to 7-ELEVEN on 11 Dec.")!!.note)
        assert("7-ELEVEN" in payeeChoices(alertText("MAE", "You paid RM 5.00 to 7-ELEVEN on 11 Dec 2026.")))
        assertEquals("A+B (M)", p("Payment", "You paid RM5.00 to A+B (M) Sdn. Bhd. successfully")!!.note)
        assertEquals("A+B (M)", cleanMerchant("A+B (M) SDN. BHD."))
        assertEquals("KFC", p("Card", "Spent RM5.00 @ KFC")!!.note)
    }

    @Test
    fun emptyCleanedNameFallsBackToTheApp() {
        assertEquals("Wallet", p("Payment", "Paid RM5.00 to ENTERPRISE.")!!.note)
    }

    @Test
    fun malayWording() {
        assert(isTransferAlert("Pemindahan DuitNow RM20.00 kepada AHMAD BIN ALI berjaya"))
        assertEquals(15.0, p("Bayaran", "RM15.00 telah ditolak daripada e-dompet anda.")!!.amount, 0.0)
    }

    @Test
    fun datesTimesAndCurrencyAreNotChoices() {
        val f = alertText("Bank", "Paid MYR 5.00 to Kedai Ali on 11.12.2026 at 12.41pm")
        assertEquals(listOf(5.0), amountChoices(f).map { it.value })
        assert(payeeChoices(f).none { it.equals("MYR", ignoreCase = true) })
    }
}
