package com.ledger.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitTest {
    private val people = listOf("me", "ali", "mei")
    private fun item(name: String, price: Double, vararg who: String, qty: Int = 1) =
        SplitItem(name, name, price, qty, who.toSet())

    @Test
    fun itemsOnlyGoToTheirPeople() {
        val r = computeSplit(people, listOf(item("nasi", 10.0, "me"), item("mee", 8.0, "ali")), SplitCharges())
        assertEquals(18.0, r.total, 0.0)
        assertEquals(10.0, r.shares["me"]!!, 0.0)
        assertEquals(8.0, r.shares["ali"]!!, 0.0)
        assertEquals(0.0, r.shares["mei"]!!, 0.0)
    }

    @Test
    fun unassignedItemIsSharedByEveryone() {
        val r = computeSplit(people, listOf(item("pizza", 30.0)), SplitCharges())
        people.forEach { assertEquals(10.0, r.shares[it]!!, 0.0) }
    }

    @Test
    fun sstIsChargedOnSubtotalPlusService() {
        // 100 + 10% service = 110; 6% SST on 110 = 6.60; total 116.60
        val r = computeSplit(people, listOf(item("set", 100.0, "me")), SplitCharges(servicePct = 10.0, sstPct = 6.0))
        assertEquals(10.0, r.service, 0.0)
        assertEquals(6.6, r.sst, 1e-9)
        assertEquals(116.6, r.total, 1e-9)
        assertEquals(116.6, r.shares["me"]!!, 1e-9)
    }

    @Test
    fun chargesFollowWhatEachPersonOrdered() {
        // me 30, ali 10 → 75% / 25% of 40 + 10% + 6% = 46.64
        val r = computeSplit(
            people,
            listOf(item("a", 30.0, "me"), item("b", 10.0, "ali")),
            SplitCharges(servicePct = 10.0, sstPct = 6.0),
        )
        assertEquals(46.64, r.total, 1e-9)
        assertEquals(34.98, r.shares["me"]!!, 1e-9)
        assertEquals(11.66, r.shares["ali"]!!, 1e-9)
        assertTrue(r.balanced())
    }

    @Test
    fun sharesAlwaysAddUpToTheCent() {
        // 10.00 three ways can't split evenly: one person carries the extra sen.
        val r = computeSplit(people, listOf(item("x", 10.0)), SplitCharges())
        assertEquals(10.0, r.shares.values.sum(), 1e-9)
        assertEquals(listOf(3.33, 3.33, 3.34).sorted(), r.shares.values.sorted())
        assertTrue(r.balanced())
    }

    @Test
    fun quantityMultipliesThePrice() {
        val r = computeSplit(people, listOf(item("teh", 2.5, "me", "ali", qty = 4)), SplitCharges())
        assertEquals(10.0, r.subtotal, 0.0)
        assertEquals(5.0, r.shares["me"]!!, 0.0)
        assertEquals(5.0, r.shares["ali"]!!, 0.0)
    }

    @Test
    fun discountComesOffInProportion() {
        val r = computeSplit(
            people,
            listOf(item("a", 60.0, "me"), item("b", 40.0, "ali")),
            SplitCharges(discount = 10.0),
        )
        assertEquals(90.0, r.total, 0.0)
        assertEquals(54.0, r.shares["me"]!!, 1e-9)
        assertEquals(36.0, r.shares["ali"]!!, 1e-9)
    }

    @Test
    fun discountCannotGoBelowZero() {
        val r = computeSplit(people, listOf(item("a", 5.0, "me")), SplitCharges(discount = 50.0))
        assertEquals(0.0, r.total, 0.0)
        assertEquals(5.0, r.discount, 0.0)
    }

    @Test
    fun fiveSenRounding() {
        assertEquals(10.05, roundTo5Sen(10.03), 1e-9)
        assertEquals(10.00, roundTo5Sen(10.02), 1e-9)
        assertEquals(10.10, roundTo5Sen(10.08), 1e-9)
        assertEquals(10.05, roundTo5Sen(10.07), 1e-9)
        val r = computeSplit(people, listOf(item("a", 10.03, "me")), SplitCharges(roundTo5Sen = true))
        assertEquals(10.05, r.total, 1e-9)
        assertEquals(0.02, r.rounding, 1e-9)
        assertTrue(r.balanced())
    }

    @Test
    fun emptyBillIsAllZero() {
        val r = computeSplit(people, emptyList(), SplitCharges(servicePct = 10.0))
        assertEquals(0.0, r.total, 0.0)
        people.forEach { assertEquals(0.0, r.shares[it]!!, 0.0) }
    }
}
