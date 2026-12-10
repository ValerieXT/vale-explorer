package com.vale.explorer

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RawTest {
    /** TIFF little-endian minimal: IFD0 berisi pratinjau kecil, SubIFD berisi pratinjau besar. */
    @Test fun findsLargestEmbeddedJpeg() {
        val b = ByteBuffer.allocate(400).order(ByteOrder.LITTLE_ENDIAN)
        b.put('I'.code.toByte()).put('I'.code.toByte()).putShort(42).putInt(8)
        // IFD0 @8: 3 entri (JPEG offset, panjang, SubIFD)
        b.position(8); b.putShort(3)
        b.putShort(0x0201).putShort(4).putInt(1).putInt(200)
        b.putShort(0x0202).putShort(4).putInt(1).putInt(20)
        b.putShort(0x014A).putShort(4).putInt(1).putInt(60)
        b.putInt(0)
        // SubIFD @60: pratinjau besar via strip ber-kompresi JPEG
        b.position(60); b.putShort(3)
        b.putShort(0x0103).putShort(3).putInt(1).putShort(6).putShort(0)
        b.putShort(0x0111).putShort(4).putInt(1).putInt(240)
        b.putShort(0x0117).putShort(4).putInt(1).putInt(150)
        b.putInt(0)
        val f = File.createTempFile("raw", ".arw").apply { writeBytes(b.array()); deleteOnExit() }
        assertEquals(listOf(240L to 150, 200L to 20), Raw.candidates(f.path))
    }

    @Test fun readsFujiHeader() {
        val b = ByteBuffer.allocate(300).order(ByteOrder.BIG_ENDIAN)
        b.put("FUJIFILMCCD-RAW ".toByteArray())
        b.position(84); b.putInt(100).putInt(50)
        val f = File.createTempFile("raw", ".raf").apply { writeBytes(b.array()); deleteOnExit() }
        assertEquals(listOf(100L to 50), Raw.candidates(f.path))
    }
}
