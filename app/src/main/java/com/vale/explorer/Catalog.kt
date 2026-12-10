package com.vale.explorer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Kategori file seluruh perangkat di Beranda. */
enum class Cat(val label: String, val unit: String) {
    IMAGE("Gambar", "gambar"), VIDEO("Video", "video"), AUDIO("Musik", "audio"), DOC("Dokumen", "dokumen"),
    APK("File Apk", "apk"), ARCHIVE("File Kompresi", "arsip"), LARGE("File Besar", "file"),
}

/**
 * Indeks seluruh penyimpanan internal, dibaca langsung dari sistem file (bukan MediaStore yang sering tertinggal).
 * Dipakai kategori Beranda, Analisis penyimpanan, dan Pembersih. Folder tersembunyi, Android/data, Android/obb,
 * dan Sampah tidak ikut.
 */
object Catalog {
    const val PREFIX = "cat:"
    const val LARGE_MIN = 50L shl 20

    class Index(val files: List<FItem>, val emptyDirs: List<FItem>, val at: Long)

    @Volatile var last: Index? = null; private set
    private val lock = Mutex()

    private val docExt = setOf(
        "pdf", "txt", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "csv", "tsv", "epub",
        "md", "pages", "numbers", "key", "hwp", "wps", "xps", "djvu", "mobi", "azw3", "fb2",
    )
    private val arcExt = setOf(
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz", "lz", "lzma", "zst", "iso", "cab", "arj",
        "lzh", "wim", "z", "cpio", "001",
    )

    fun isCat(p: String?) = p?.startsWith(PREFIX) == true
    fun cat(p: String): Cat? = runCatching { Cat.valueOf(p.removePrefix(PREFIX).substringBefore('|')) }.getOrNull()
    fun dir(p: String): String? = p.substringAfter('|', "").ifEmpty { null }
    fun path(c: Cat, dir: String? = null) = PREFIX + c.name + (dir?.let { "|$it" } ?: "")

    fun catOf(f: FItem): Cat? = when (f.kind) {
        Kind.IMAGE -> Cat.IMAGE
        Kind.VIDEO -> Cat.VIDEO
        Kind.AUDIO -> Cat.AUDIO
        Kind.APK -> Cat.APK
        Kind.PDF -> Cat.DOC
        else -> when (f.ext) {
            in arcExt -> Cat.ARCHIVE
            in docExt -> Cat.DOC
            else -> null
        }
    }

    /** File di satu kategori; File Besar = file ≥ 50 MB, terbesar dulu. */
    fun items(ix: Index, c: Cat, dir: String? = null): List<FItem> {
        val all = if (c == Cat.LARGE) ix.files.filter { it.size >= LARGE_MIN }.sortedByDescending { it.size }
                  else ix.files.filter { catOf(it) == c }
        return if (dir == null) all else all.filter { Fs.parent(it.path) == dir }
    }

    fun counts(ix: Index): Map<Cat, Int> {
        val m = HashMap<Cat, Int>()
        ix.files.forEach { f ->
            catOf(f)?.let { m[it] = (m[it] ?: 0) + 1 }
            if (f.size >= LARGE_MIN) m[Cat.LARGE] = (m[Cat.LARGE] ?: 0) + 1
        }
        return m
    }

    /** Indeks terakhir kalau masih segar, selain itu pindai ulang. Satu pemindaian berjalan pada satu waktu. */
    suspend fun get(maxAgeMs: Long = 30_000, force: Boolean = false): Index = lock.withLock {
        last?.takeIf { !force && System.currentTimeMillis() - it.at < maxAgeMs }
            ?: withContext(Dispatchers.IO) { scan() }.also { last = it }
    }

    private fun scan(): Index {
        val files = ArrayList<FItem>(8192)
        val empty = ArrayList<FItem>()
        val skip = setOf("${Fs.home}/Android/data", "${Fs.home}/Android/obb", Fs.trash)
        // true kalau folder berisi sesuatu (termasuk isi tersembunyi atau yang tidak terbaca).
        fun walk(d: File): Boolean {
            val list = d.listFiles() ?: return true
            if (list.isEmpty()) return false
            for (f in list) {
                if (f.name.startsWith('.')) continue
                if (f.isDirectory) {
                    if (f.path in skip) continue
                    if (!walk(f)) empty.add(FItem(f.name, f.path, true, 0, f.lastModified()))
                } else files.add(FItem(f.name, f.path, false, f.length(), f.lastModified()))
            }
            return true
        }
        walk(File(Fs.home))
        // Folder bawaan Android (Music, DCIM, Ringtones, …) tetap dibiarkan walau kosong.
        val std = setOf("Alarms", "Audiobooks", "DCIM", "Documents", "Download", "Movies", "Music", "Notifications",
            "Pictures", "Podcasts", "Recordings", "Ringtones", "Android").map { "${Fs.home}/$it" }.toSet()
        return Index(files, empty.filter { it.path !in std }, System.currentTimeMillis())
    }
}
