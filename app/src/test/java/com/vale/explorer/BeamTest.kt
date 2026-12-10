package com.vale.explorer

import org.junit.Assert.assertEquals
import org.junit.Test

class BeamTest {
    @Test fun splitsFilesIntoBlocksCoveringEveryByte() {
        val sizes = listOf(10L, 0L, 25L)
        val blocks = Beam.plan(sizes, block = 8)
        assertEquals(listOf(Block(0, 0, 8), Block(0, 8, 2), Block(2, 0, 8), Block(2, 8, 8), Block(2, 16, 8), Block(2, 24, 1)), blocks)
        sizes.forEachIndexed { i, s -> assertEquals(s, blocks.filter { it.file == i }.sumOf { it.len.toLong() }) }
    }

    @Test fun bleCredentialsRoundTripAndFitAdvertisement() {
        val creds = Beam.bleCreds("DIRECT-ab-Vale", "k3m9p2qrstuv", band5 = true)!!
        assert(creds.size <= 24)
        val p = Beam.peerFromBle(creds, "Galaxy A16")!!
        assertEquals("DIRECT-ab-Vale", p.ssid); assertEquals("k3m9p2qrstuv", p.pass); assertEquals(true, p.band5); assertEquals("Galaxy A16", p.name)
        assertEquals(null, Beam.bleCreds("DIRECT-xY-Android_1234", "pass", false)) // grup bawaan sistem tidak disiarkan
    }
}
