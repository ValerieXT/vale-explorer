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
}
