package com.zulfakar.kidshome

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RegencyNameTest {
    private val bandung = listOf("1201" to "KAB. BANDUNG", "1202" to "KAB. BANDUNG BARAT", "1219" to "KOTA BANDUNG")

    @Test fun parsesIndonesianAndEnglishForms() {
        assertEquals(RegencyName.Query("Lombok Timur", false), RegencyName.parse("Kabupaten Lombok Timur"))
        assertEquals(RegencyName.Query("Lombok Timur", false), RegencyName.parse("Lombok Timur Regency"))
        assertEquals(RegencyName.Query("Bandung", true), RegencyName.parse("Kota Bandung"))
        assertEquals(RegencyName.Query("Bandung", true), RegencyName.parse("Bandung City"))
        assertEquals(RegencyName.Query("Mataram", null), RegencyName.parse("Mataram"))
        assertEquals(RegencyName.Query("Mataram", true), RegencyName.parse("Kotamadya Mataram"))
    }

    @Test fun picksCityOrRegencyAndNeverAPartialMatch() {
        assertEquals("1219", RegencyName.pick(RegencyName.parse("Kota Bandung"), bandung)?.first)
        assertEquals("1201", RegencyName.pick(RegencyName.parse("Kabupaten Bandung"), bandung)?.first)
        assertEquals("1202", RegencyName.pick(RegencyName.parse("Kabupaten Bandung Barat"), bandung)?.first)
        assertEquals("1201", RegencyName.pick(RegencyName.parse("Bandung"), bandung)?.first)
        assertNull(RegencyName.pick(RegencyName.parse("Kabupaten Garut"), bandung))
    }

    @Test fun prettyLabel() {
        assertEquals("Kab. Lombok Timur", RegencyName.pretty("KAB. LOMBOK TIMUR"))
    }
}
