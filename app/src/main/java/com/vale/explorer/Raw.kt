package com.vale.explorer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.RandomAccessFile

/**
 * Foto RAW kamera (Sony ARW, Canon CR2, Nikon NEF, DNG, dll.) tidak bisa didekode Android, tapi hampir semuanya
 * menyimpan pratinjau JPEG di dalam file. Objek ini menelusuri struktur TIFF/IFD untuk menemukan JPEG itu.
 */
object Raw {
    val exts = setOf("arw", "srf", "sr2", "cr2", "nef", "nrw", "dng", "orf", "pef", "srw", "raf", "rw2", "rwl", "3fr", "erf", "kdc")

    /** Letak JPEG yang tertanam (offset, panjang), terbesar dulu. */
    fun candidates(path: String): List<Pair<Long, Int>> = RandomAccessFile(path, "r").use { r ->
        val size = r.length()
        if (size < 16) return emptyList()
        val head = ByteArray(16).also { r.seek(0); r.readFully(it) }
        val out = ArrayList<Pair<Long, Int>>()
        if (String(head, 0, 8, Charsets.US_ASCII) == "FUJIFILM") {
            // RAF: header sendiri, offset dan panjang JPEG di byte 84 (big-endian).
            r.seek(84)
            out += r.readInt().toLong() to r.readInt()
        } else {
            val le = head[0] == 'I'.code.toByte()
            fun u16(p: Long): Int { r.seek(p); val a = r.read(); val b = r.read(); return if (le) a or (b shl 8) else (a shl 8) or b }
            fun u32(p: Long): Long {
                r.seek(p); val b = ByteArray(4); r.readFully(b)
                val v = if (le) (b[0].toLong() and 0xff) or ((b[1].toLong() and 0xff) shl 8) or ((b[2].toLong() and 0xff) shl 16) or ((b[3].toLong() and 0xff) shl 24)
                        else ((b[0].toLong() and 0xff) shl 24) or ((b[1].toLong() and 0xff) shl 16) or ((b[2].toLong() and 0xff) shl 8) or (b[3].toLong() and 0xff)
                return v
            }
            val queue = ArrayDeque(listOf(u32(4)))
            val seen = HashSet<Long>()
            while (queue.isNotEmpty() && seen.size < 64) {
                val ifd = queue.removeFirst()
                if (ifd < 8 || ifd + 2 > size || !seen.add(ifd)) continue
                val n = u16(ifd)
                if (n <= 0 || n > 1000 || ifd + 2 + n * 12L > size) continue
                var jOff = -1L; var jLen = -1L; var sOff = -1L; var sLen = -1L; var comp = 0
                for (i in 0 until n) {
                    val e = ifd + 2 + i * 12L
                    val tag = u16(e); val type = u16(e + 2); val count = u32(e + 4); val v = e + 8
                    val value = if (type == 3 && count == 1L) u16(v).toLong() else u32(v)
                    when (tag) {
                        0x0201 -> jOff = value
                        0x0202 -> jLen = value
                        0x0111 -> if (count == 1L) sOff = value
                        0x0117 -> if (count == 1L) sLen = value
                        0x0103 -> comp = value.toInt()
                        0x8769 -> queue += value // IFD Exif
                        0x014A -> if (count == 1L) queue += value else (0 until count.coerceAtMost(16).toInt()).forEach { k -> queue += u32(value + 4L * k) }
                        0x002E -> if (type == 7) out += value to count.toInt() // Panasonic RW2: JpgFromRaw
                    }
                }
                if (jOff > 0 && jLen > 0) out += jOff to jLen.toInt()
                if (sOff > 0 && sLen > 0 && (comp == 6 || comp == 7)) out += sOff to sLen.toInt()
                queue += u32(ifd + 2 + n * 12L)
            }
        }
        out.filter { (o, l) -> o > 0 && l > 2 && o + l <= size }.distinct().sortedByDescending { it.second }
    }

    /** Putar sesuai orientasi EXIF file RAW (ExifInterface Android memahami format RAW umum). */
    fun rotate(bmp: Bitmap, path: String): Bitmap {
        val deg = runCatching {
            when (android.media.ExifInterface(path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        return if (deg == 0f) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(deg) }, true)
    }

    /** Pratinjau terbesar yang bisa didekode, diperkecil sampai sisi terpanjang ≤ [maxSide]. */
    fun decode(path: String, maxSide: Int): Bitmap? = runCatching {
        RandomAccessFile(path, "r").use { r ->
            // Thumbnail: mulai dari JPEG terkecil yang cukup besar (lebih cepat); penampil: langsung yang terbesar.
            val all = candidates(path)
            val order = if (maxSide <= 512) all.sortedBy { it.second } else all
            for ((off, len) in order) {
                if (len > 64 shl 20) continue
                val buf = ByteArray(len).also { r.seek(off); r.readFully(it) }
                if (buf[0] != 0xFF.toByte() || buf[1] != 0xD8.toByte()) continue
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(buf, 0, len, o)
                if (o.outWidth <= 0) continue // mis. data RAW lossless JPEG yang tidak didukung Android
                if (maxSide <= 512 && maxOf(o.outWidth, o.outHeight) < maxSide / 2 && (off to len) != order.last()) continue
                var s = 1
                while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= maxSide) s *= 2
                BitmapFactory.decodeByteArray(buf, 0, len, BitmapFactory.Options().apply { inSampleSize = s })?.let { return@runCatching it }
            }
            null
        }
    }.getOrNull()
}
