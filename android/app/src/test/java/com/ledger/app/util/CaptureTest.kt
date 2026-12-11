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
}
