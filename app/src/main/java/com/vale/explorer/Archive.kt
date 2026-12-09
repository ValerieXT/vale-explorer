package com.vale.explorer

import net.sf.sevenzipjbinding.ArchiveFormat
import net.sf.sevenzipjbinding.ExtractAskMode
import net.sf.sevenzipjbinding.ExtractOperationResult
import net.sf.sevenzipjbinding.IArchiveExtractCallback
import net.sf.sevenzipjbinding.IArchiveOpenCallback
import net.sf.sevenzipjbinding.ICryptoGetTextPassword
import net.sf.sevenzipjbinding.IInArchive
import net.sf.sevenzipjbinding.IOutCreateCallback
import net.sf.sevenzipjbinding.IOutFeatureSetLevel
import net.sf.sevenzipjbinding.IOutFeatureSetMultithreading
import net.sf.sevenzipjbinding.IOutFeatureSetSolid
import net.sf.sevenzipjbinding.IOutItemAllFormats
import net.sf.sevenzipjbinding.ISequentialInStream
import net.sf.sevenzipjbinding.ISequentialOutStream
import net.sf.sevenzipjbinding.PropID
import net.sf.sevenzipjbinding.SevenZip
import net.sf.sevenzipjbinding.SevenZipException
import net.sf.sevenzipjbinding.impl.OutItemFactory
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream
import net.sf.sevenzipjbinding.impl.RandomAccessFileOutStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Date

/** Format arsip yang bisa dibuat. Semua lossless: isi file kembali persis sama saat diekstrak. */
enum class ArcFormat(val ext: String, val label: String, val note: String) {
    SEVEN_ZIP("7z", "7Z", "Paling kecil"),
    ZIP("zip", "ZIP", "Kompatibel"),
    TAR_GZ("tar.gz", "TAR.GZ", "Untuk Linux"),
    TAR_BZ2("tar.bz2", "TAR.BZ2", "Lebih kecil"),
    TAR("tar", "TAR", "Tanpa kompres"),
}

enum class ArcLevel(val label: String, val value: Int) { FAST("Cepat", 1), NORMAL("Normal", 5), MAX("Maksimal", 9) }

class ArcEntry(val index: Int, val path: String, val isDir: Boolean, val size: Long, val packed: Long, val modified: Long, val encrypted: Boolean) {
    val name get() = path.substringAfterLast('/')
}

class ArcPasswordException : Exception("Arsip ini dikunci kata sandi")

/** Mesin 7-Zip (16.02) lewat 7-Zip-JBinding: membuka hampir semua format arsip, membuat 7z/ZIP/TAR/GZ/BZ2. */
object Arc {
    private val openable = setOf(
        "zip", "rar", "7z", "iso", "tar", "gz", "tgz", "bz2", "tbz", "tbz2", "xz", "txz", "lzma", "z", "cab", "arj",
        "lzh", "lha", "jar", "wim", "cpio", "rpm", "deb", "a", "chm", "udf", "xar", "img", "vhd", "001",
    )

    fun canOpen(f: FItem) = !f.isDir && (f.ext in openable || f.name.lowercase().let { it.endsWith(".tar.gz") || it.endsWith(".tar.bz2") || it.endsWith(".tar.xz") })

    @Volatile private var ready = false

    private fun init() {
        if (ready) return
        synchronized(this) {
            if (!ready) {
                runCatching { SevenZip.initSevenZipFromPlatformJAR() }
                    .onFailure { if (!SevenZip.isInitializedSuccessfully()) throw FsException("Mesin 7-Zip tidak bisa dimuat di perangkat ini") }
                ready = true
            }
        }
    }

    private class Pw(val password: String?) : IArchiveOpenCallback, ICryptoGetTextPassword {
        var asked = false
        override fun setTotal(files: Long?, bytes: Long?) {}
        override fun setCompleted(files: Long?, bytes: Long?) {}
        override fun cryptoGetTextPassword(): String {
            asked = true
            return password ?: throw SevenZipException("password")
        }
    }

    /** Arsip yang sedang terbuka. Tutup setelah selesai dipakai. */
    class Handle(private val file: File, password: String?) : Closeable {
        private val raf = RandomAccessFile(file, "r")
        val archive: IInArchive
        val format: String

        init {
            init()
            val pw = Pw(password)
            archive = try {
                SevenZip.openInArchive(null, RandomAccessFileInStream(raf), pw)
            } catch (e: Exception) {
                raf.close()
                throw if (pw.asked && password == null) ArcPasswordException()
                else if (pw.asked) FsException("Kata sandi salah") else FsException("Bukan arsip yang didukung, atau file rusak")
            }
            format = archive.archiveFormat?.methodName ?: file.extension.uppercase()
        }

        val entries: List<ArcEntry> by lazy {
            (0 until archive.numberOfItems).map { i ->
                val p = (archive.getStringProperty(i, PropID.PATH) ?: "").replace('\\', '/').trim('/')
                ArcEntry(
                    index = i,
                    path = p.ifEmpty { file.nameWithoutExtension },
                    isDir = archive.getProperty(i, PropID.IS_FOLDER) as? Boolean ?: false,
                    size = (archive.getProperty(i, PropID.SIZE) as? Number)?.toLong() ?: 0L,
                    packed = (archive.getProperty(i, PropID.PACKED_SIZE) as? Number)?.toLong() ?: 0L,
                    modified = (archive.getProperty(i, PropID.LAST_MODIFICATION_TIME) as? Date)?.time ?: 0L,
                    encrypted = archive.getProperty(i, PropID.ENCRYPTED) as? Boolean ?: false,
                )
            }
        }

        override fun close() { runCatching { archive.close() }; runCatching { raf.close() } }

        /**
         * Ekstrak item (null = semua) ke [dest]. Struktur folder di dalam arsip dipertahankan.
         * [flatten] = path dasar yang dibuang (untuk mengekstrak isi satu subfolder).
         */
        fun extract(dest: File, indices: IntArray?, password: String?, tk: Fs.Ticker?, flatten: String = "") {
            dest.mkdirs()
            val root = dest.canonicalPath + File.separator
            val byIndex = entries.associateBy { it.index }
            var out: FileOutputStream? = null
            var current: ArcEntry? = null
            var lastDone = 0L
            var failure: ExtractOperationResult? = null
            val cb = object : IArchiveExtractCallback, ICryptoGetTextPassword {
                override fun setTotal(total: Long) {}
                override fun setCompleted(done: Long) { tk?.bytes(done - lastDone); lastDone = done; tk?.check() }
                override fun cryptoGetTextPassword(): String = password ?: throw SevenZipException("password")
                override fun prepareOperation(mode: ExtractAskMode) {}
                override fun getStream(index: Int, mode: ExtractAskMode): ISequentialOutStream? {
                    if (mode != ExtractAskMode.EXTRACT) return null
                    val e = byIndex[index] ?: return null
                    current = e
                    val rel = e.path.removePrefix(flatten).trim('/')
                    if (rel.isEmpty()) return null
                    val t = File(dest, rel)
                    // Lindungi dari "zip slip": entri ../../ tidak boleh keluar dari folder tujuan.
                    if (!t.canonicalPath.startsWith(root)) throw SevenZipException("Arsip berisi path berbahaya, dibatalkan")
                    if (e.isDir) { t.mkdirs(); return null }
                    t.parentFile?.mkdirs()
                    tk?.file(e.name)
                    val o = FileOutputStream(t).also { out = it }
                    return ISequentialOutStream { data -> o.write(data); data.size }
                }

                override fun setOperationResult(result: ExtractOperationResult) {
                    runCatching { out?.close() }; out = null
                    val e = current
                    if (e != null && !e.isDir) {
                        if (result == ExtractOperationResult.OK) {
                            if (e.modified > 0) File(dest, e.path.removePrefix(flatten).trim('/')).setLastModified(e.modified)
                            tk?.item()
                        } else if (failure == null) failure = result
                    }
                }
            }
            try {
                archive.extract(indices ?: IntArray(archive.numberOfItems) { it }, false, cb)
            } catch (e: Exception) {
                rethrowCancel(e)
                if (password == null && entries.any { it.encrypted }) throw ArcPasswordException()
                throw if (e is FsException) e else FsException(e.message ?: "Gagal mengekstrak")
            } finally { runCatching { out?.close() } }
            when (failure) {
                null -> Unit
                ExtractOperationResult.WRONG_PASSWORD -> throw if (password == null) ArcPasswordException() else FsException("Kata sandi salah")
                ExtractOperationResult.CRCERROR, ExtractOperationResult.DATAERROR ->
                    throw FsException(if (entries.any { it.encrypted } && password != null) "Kata sandi salah" else "Arsip rusak (CRC tidak cocok)")
                else -> throw FsException("Gagal mengekstrak: ${failure.toString().lowercase()}")
            }
        }

        /** Uji integritas: baca semua isi dan cocokkan CRC tanpa menulis apa pun. */
        fun test(password: String?, tk: Fs.Ticker?) {
            var bad: ExtractOperationResult? = null
            var last = 0L
            try { archive.extract(IntArray(archive.numberOfItems) { it }, true, object : IArchiveExtractCallback, ICryptoGetTextPassword {
                override fun setTotal(total: Long) {}
                override fun setCompleted(done: Long) { tk?.bytes(done - last); last = done; tk?.check() }
                override fun cryptoGetTextPassword(): String = password ?: throw SevenZipException("password")
                override fun prepareOperation(mode: ExtractAskMode) {}
                override fun getStream(index: Int, mode: ExtractAskMode): ISequentialOutStream? = null
                override fun setOperationResult(result: ExtractOperationResult) { if (result != ExtractOperationResult.OK && bad == null) bad = result }
            }) } catch (e: Exception) { rethrowCancel(e); throw FsException("Uji arsip gagal: ${e.message}") }
            bad?.let { throw FsException("Uji arsip gagal: ${it.toString().lowercase()}. Arsip tidak dipakai.") }
        }
    }

    fun open(file: File, password: String? = null) = Handle(file, password)

    /** 7-Zip membungkus pengecualian dari callback; pembatalan tugas harus tetap terbaca sebagai batal. */
    private fun rethrowCancel(e: Throwable) {
        var c: Throwable? = e
        while (c != null) { if (c is kotlinx.coroutines.CancellationException) throw c; c = c.cause }
    }

    /** Jumlah byte yang akan dibaca saat membuat arsip, untuk progres. */
    fun inputBytes(paths: List<String>) = paths.sumOf { p -> File(p).walkTopDown().filter { it.isFile }.sumOf { it.length() } }

    /**
     * Buat arsip [out] dari [paths]. 7Z memakai LZMA2 solid multi-thread (hasil terkecil).
     * Kalau [verify], arsip diuji ulang setelah jadi; kalau gagal, arsip dihapus.
     */
    fun create(paths: List<String>, out: File, fmt: ArcFormat, level: ArcLevel, verify: Boolean, tk: Fs.Ticker?) {
        init()
        try {
            when (fmt) {
                ArcFormat.SEVEN_ZIP -> write(ArchiveFormat.SEVEN_ZIP, collect(paths), out, level, tk)
                ArcFormat.ZIP -> write(ArchiveFormat.ZIP, collect(paths), out, level, tk)
                ArcFormat.TAR -> write(ArchiveFormat.TAR, collect(paths), out, level, tk)
                ArcFormat.TAR_GZ, ArcFormat.TAR_BZ2 -> {
                    // Dua tahap: TAR dulu (satu file), lalu dikompres GZ/BZ2.
                    val tar = File(out.parentFile, out.name.removeSuffix(".gz").removeSuffix(".bz2") + ".part")
                    try {
                        write(ArchiveFormat.TAR, collect(paths), tar, level, tk)
                        write(
                            if (fmt == ArcFormat.TAR_GZ) ArchiveFormat.GZIP else ArchiveFormat.BZIP2,
                            listOf(Item(out.name.removeSuffix(".gz").removeSuffix(".bz2"), tar, false)), out, level, null,
                        )
                    } finally { tar.delete() }
                }
            }
            if (verify) open(out).use { it.test(null, null) }
        } catch (e: Throwable) { out.delete(); rethrowCancel(e); throw if (e is FsException) e else FsException(e.message ?: "Gagal membuat arsip") }
    }

    private class Item(val path: String, val file: File, val isDir: Boolean)

    private fun collect(paths: List<String>): List<Item> = paths.flatMap { p ->
        val base = File(p)
        base.walkTopDown().map { f -> Item(base.name + f.path.removePrefix(base.path).replace('\\', '/'), f, f.isDirectory) }.toList()
    }

    private fun write(format: ArchiveFormat, items: List<Item>, out: File, level: ArcLevel, tk: Fs.Ticker?) {
        out.delete()
        RandomAccessFile(out, "rw").use { raf ->
            SevenZip.openOutArchive(format).use { arc ->
                (arc as? IOutFeatureSetLevel)?.setLevel(level.value)
                (arc as? IOutFeatureSetSolid)?.setSolid(true)
                (arc as? IOutFeatureSetMultithreading)?.setThreadCount(Runtime.getRuntime().availableProcessors())
                var last = 0L
                arc.createArchive(RandomAccessFileOutStream(raf), items.size, object : IOutCreateCallback<IOutItemAllFormats> {
                    override fun setTotal(total: Long) {}
                    override fun setCompleted(done: Long) { tk?.bytes(done - last); last = done; tk?.check() }
                    override fun setOperationResult(ok: Boolean) { if (ok) tk?.item() }
                    override fun getItemInformation(index: Int, factory: OutItemFactory<IOutItemAllFormats>): IOutItemAllFormats {
                        val it = items[index]
                        return factory.createOutItem().apply {
                            propertyPath = it.path
                            propertyIsDir = it.isDir
                            propertyLastModificationTime = Date(it.file.lastModified())
                            if (!it.isDir) dataSize = it.file.length()
                        }
                    }
                    override fun getStream(index: Int): ISequentialInStream? {
                        val it = items[index]
                        if (it.isDir) return null
                        tk?.file(it.file.name)
                        val inp = FileInputStream(it.file)
                        return object : ISequentialInStream {
                            override fun read(data: ByteArray): Int { val n = inp.read(data); return if (n < 0) 0 else n }
                            override fun close() = inp.close()
                        }
                    }
                })
            }
        }
    }
}
