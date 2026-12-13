package com.vale.explorer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.vale.explorer.Root.q
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class FItem(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long,
    val perms: String = "",
) {
    val ext: String get() = if (isDir) "" else name.substringAfterLast('.', "").lowercase()
    val hidden: Boolean get() = name.startsWith(".")
    val kind: Kind get() = if (isDir) Kind.DIR else Fs.kindOf(ext)
}

enum class Kind { DIR, IMAGE, VIDEO, AUDIO, ARCHIVE, APK, PDF, TEXT, CODE, OTHER }
enum class SortBy(val label: String) { NAME("Nama"), SIZE("Ukuran"), DATE("Tanggal"), TYPE("Jenis") }

data class Vol(val name: String, val short: String, val path: String, val total: Long, val free: Long)

class FsException(msg: String) : Exception(msg)

object Fs {
    /** Mode akses lanjutan. Saat aktif dan izinnya ada, semua operasi lewat shell (root atau ADB). */
    @Volatile var priv = Priv.NONE
    val viaRoot get() = when (priv) {
        Priv.ROOT -> Root.grant()
        Priv.ADB -> Adb.granted()
        Priv.NONE -> false
    }

    /**
     * Apakah operasi tulis untuk path ini lewat shell. User shell ADB tidak boleh menulis ke kartu SD/USB
     * (Permission denied), jadi di volume lepasan ADB memakai akses file biasa aplikasi.
     */
    private fun viaShell(vararg paths: String) = viaRoot && !(priv == Priv.ADB && paths.any { removable(it) })
    private fun removable(p: String) = p.startsWith("/storage/") && !p.startsWith("/storage/emulated/") && !p.startsWith("/storage/self/")

    /** Folder sementara yang bisa ditulis shell aktif: user shell (ADB) tidak bisa menulis ke /data/data aplikasi. */
    private fun scratch(ctx: Context): File =
        (if (priv == Priv.ADB) ctx.externalCacheDir ?: ctx.cacheDir else ctx.cacheDir)

    val home: String = Environment.getExternalStorageDirectory().path

    fun join(dir: String, name: String) = if (dir == "/") "/$name" else "$dir/$name"
    fun parent(path: String): String? = if (path == "/") null else path.substringBeforeLast('/').ifEmpty { "/" }

    // ---------- membaca ----------

    /** Isi folder, plus apakah dibaca lewat root. Java dulu; root kalau Java ditolak atau kosong (Android/data di 11+). */
    fun list(path: String): Pair<List<FItem>, Boolean> {
        val f = File(path)
        val arr = f.listFiles()
        if (arr != null && (arr.isNotEmpty() || priv == Priv.NONE)) return arr.map { it.toItem() } to false
        if (viaRoot) return rootList(path) to true
        if (arr != null) return emptyList<FItem>() to false
        if (!f.exists()) {
            if (path == trash) return emptyList<FItem>() to false // Sampah dibuat saat pertama dipakai
            throw FsException("Folder tidak ditemukan")
        }
        throw FsException(
            when (priv) {
                Priv.ROOT -> "Izin root ditolak. Buka Magisk/KernelSU dan izinkan Vale Explorer"
                Priv.ADB -> "Mode ADB belum tersambung. Nyalakan Wireless debugging, lalu buka Mode ADB di Beranda"
                Priv.NONE -> "Folder ini terkunci oleh Android. Aktifkan Mode ADB (Shizuku) atau Mode root di Beranda"
            }
        )
    }

    private const val STAT = "stat -L -c '%F|%s|%Y|%A|%n'"

    private fun rootList(path: String): List<FItem> {
        val r = Root.exec("cd ${q(path)} && find . -mindepth 1 -maxdepth 1 -exec $STAT {} + 2>/dev/null")
        if (!r.ok && r.out.isBlank() && r.err.isNotBlank()) throw FsException(r.err)
        return parseStat(r.out) { n -> join(path, n.removePrefix("./")) }
    }

    private fun parseStat(out: String, toPath: (String) -> String): List<FItem> =
        out.lineSequence().mapNotNull { line ->
            val p = line.split('|', limit = 5)
            if (p.size < 5) return@mapNotNull null
            val full = toPath(p[4])
            FItem(
                name = full.substringAfterLast('/'),
                path = full,
                isDir = p[0] == "directory",
                size = p[1].toLongOrNull() ?: 0,
                modified = (p[2].toLongOrNull() ?: 0) * 1000,
                perms = p[3],
            )
        }.toList()

    /**
     * Satu panggilan stat per file. Di /sdcard (FUSE) tiap isDirectory/length/lastModified/canRead adalah
     * panggilan terpisah yang lambat; ini memangkasnya dari enam menjadi satu.
     */
    fun File.toItem(): FItem = try {
        val st = android.system.Os.stat(path)
        val m = st.st_mode
        val dir = android.system.OsConstants.S_ISDIR(m)
        FItem(
            name = name, path = absolutePath, isDir = dir, size = if (dir) 0 else st.st_size, modified = st.st_mtime * 1000,
            perms = (if (dir) "d" else "-") + (if (m and 0x100 != 0) "r" else "-") + (if (m and 0x80 != 0) "w" else "-") + (if (m and 0x40 != 0) "x" else "-"),
        )
    } catch (e: android.system.ErrnoException) { toItemSlow() }

    private fun File.toItemSlow() = FItem(
        name = name,
        path = absolutePath,
        isDir = isDirectory,
        size = if (isDirectory) 0 else length(),
        modified = lastModified(),
        perms = (if (isDirectory) "d" else "-") + (if (canRead()) "r" else "-") + (if (canWrite()) "w" else "-") +
            (if (canExecute()) "x" else "-"),
    )

    fun search(dir: String, query: String, limit: Int = 500): List<FItem> {
        if (viaRoot) {
            val r = Root.exec("find ${q(dir)} -iname ${q("*$query*")} -exec $STAT {} + 2>/dev/null | head -n $limit")
            return parseStat(r.out) { it }.filter { it.path != dir }
        }
        return File(dir).walkTopDown().maxDepth(16).onFail { _, _ -> }
            .filter { it.path != dir && it.name.contains(query, ignoreCase = true) }
            .take(limit).map { it.toItem() }.toList()
    }

    /** Ringkasan isi folder untuk Beranda: "100 Foto, 40 Video", "36 Lagu", "500 Item", atau "Kosong". */
    fun summary(path: String): String {
        val root = File(path)
        if (!root.isDirectory) return "Kosong"
        var img = 0; var vid = 0; var aud = 0; var all = 0
        if (path == trash) all = root.listFiles()?.size ?: 0 // Sampah: hitung item teratas saja
        else root.walkTopDown().maxDepth(8).onEnter { it == root || !it.name.startsWith(".") }.onFail { _, _ -> }
            .filter { it.isFile && !it.name.startsWith(".") }
            .forEach {
                all++
                when (kindOf(it.extension.lowercase())) { Kind.IMAGE -> img++; Kind.VIDEO -> vid++; Kind.AUDIO -> aud++; else -> Unit }
            }
        val n = { v: Int -> String.format(I18n.locale, "%,d", v) }
        return when {
            all == 0 -> "Kosong"
            img + vid > 0 && (img + vid) * 2 >= all -> listOfNotNull(
                if (img > 0) "${n(img)} Foto" else null, if (vid > 0) "${n(vid)} Video" else null,
            ).joinToString(", ")
            aud * 2 >= all && aud > 0 -> "${n(aud)} Lagu"
            else -> "${n(all)} Item"
        }
    }

    fun sizeOf(path: String): Long {
        if (viaRoot) return (Root.exec("du -sk ${q(path)}").out.substringBefore('\t').trim().toLongOrNull() ?: 0) * 1024
        return File(path).walkTopDown().onFail { _, _ -> }.filter { it.isFile }.sumOf { it.length() }
    }

    const val TEXT_LIMIT = 512 * 1024

    /** Teks file (maks 512 KB) dan apakah terpotong. */
    fun readText(path: String): Pair<String, Boolean> {
        val f = File(path)
        if (f.canRead()) {
            val len = f.length()
            val bytes = f.inputStream().use { it.readNBytesCompat(TEXT_LIMIT) }
            return String(bytes) to (len > TEXT_LIMIT)
        }
        if (!viaRoot) throw FsException("File ini butuh Mode ADB atau Mode root")
        val r = Root.exec("head -c $TEXT_LIMIT ${q(path)}")
        if (!r.ok) throw FsException(r.err.ifBlank { "Gagal membaca file" })
        val total = Root.exec("stat -c %s ${q(path)}").out.trim().toLongOrNull() ?: 0
        return r.out to (total > TEXT_LIMIT)
    }

    fun writeText(ctx: Context, path: String, text: String) {
        if (viaShell(path)) {
            // cat > target mempertahankan pemilik dan izin file aslinya.
            val tmp = File(scratch(ctx), "edit.tmp").apply { writeText(text) }
            sh("cat ${q(tmp.path)} > ${q(path)}")
            tmp.delete()
        } else File(path).writeText(text)
    }

    private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
        val buf = ByteArray(n)
        var got = 0
        while (got < n) {
            val r = read(buf, got, n - got)
            if (r < 0) break
            got += r
        }
        return buf.copyOf(got)
    }

    // ---------- mengubah ----------

    private fun sh(cmd: String) {
        val r = Root.exec(cmd)
        if (!r.ok) throw FsException(r.err.ifBlank { "Perintah root gagal" })
    }

    fun mkdir(dir: String, name: String) {
        val t = File(dir, name)
        if (viaShell(t.path)) return sh("mkdir -p ${q(t.path)}")
        if (t.exists()) throw FsException("Nama sudah dipakai")
        if (!t.mkdirs()) throw FsException("Tidak bisa membuat folder di sini")
    }

    fun newFile(dir: String, name: String) {
        val t = File(dir, name)
        if (viaShell(t.path)) return sh("touch ${q(t.path)}")
        if (t.exists()) throw FsException("Nama sudah dipakai")
        if (!runCatching { t.createNewFile() }.getOrDefault(false)) throw FsException("Tidak bisa membuat file di sini")
    }

    fun rename(path: String, newName: String) {
        val f = File(path)
        val t = File(f.parentFile, newName)
        if (t.exists()) throw FsException("Nama sudah dipakai")
        if (viaShell(f.path)) return sh("mv -n ${q(f.path)} ${q(t.path)}")
        if (!f.renameTo(t)) throw FsException("Gagal mengganti nama")
    }

    /** Laporan progres dari operasi panjang. check() melempar CancellationException kalau tugas dibatalkan. */
    interface Ticker {
        fun file(name: String)
        fun bytes(n: Long)
        fun item()
        fun check()
    }

    /** Total byte untuk progres; 0 kalau tidak bisa dihitung (jalur shell), progres jadi per item. */
    fun totalBytes(paths: List<String>): Long =
        if (viaShell(*paths.toTypedArray())) 0 else paths.sumOf { p -> File(p).walkTopDown().onFail { _, _ -> }.filter { it.isFile }.sumOf { it.length() } }

    fun delete(path: String, tk: Ticker? = null) {
        val f = File(path)
        tk?.file(f.name)
        if (viaShell(path)) sh("rm -rf ${q(path)}")
        else {
            // Hapus dari dalam ke luar supaya bisa dibatalkan di tengah folder besar.
            f.walkBottomUp().forEach { tk?.check(); it.delete() }
            if (f.exists()) throw FsException("Gagal menghapus ${f.name}")
        }
        tk?.item()
    }

    /** Salin atau pindah ke folder tujuan. Nama bentrok jadi "nama (1).ext". Mengembalikan path hasil. */
    fun transfer(src: String, dstDir: String, move: Boolean, tk: Ticker? = null): String {
        val s = File(src)
        if (dstDir == s.path || dstDir.startsWith(s.path + "/"))
            throw FsException("Tidak bisa memasukkan folder ke dalam dirinya sendiri")
        tk?.file(s.name)
        if (move && s.parent == dstDir) return s.path.also { tk?.item() }
        val t = unique(File(dstDir, s.name))
        if (viaShell(s.path, t.path)) { sh("${if (move) "mv" else "cp -a"} ${q(s.path)} ${q(t.path)}"); tk?.item(); return t.path }
        if (move && s.renameTo(t)) {
            // Pindah di volume yang sama: instan, hitung byte-nya sebagai selesai.
            tk?.bytes(s.walkTopDown().filter { it.isFile }.sumOf { it.length() }.coerceAtLeast(0))
            tk?.item(); return t.path
        }
        try { copyTree(s, t, tk) }
        catch (e: Throwable) { t.deleteRecursively(); throw e } // jangan tinggalkan salinan setengah jadi
        if (move && !s.deleteRecursively()) throw FsException("${s.name} tersalin, tapi file asal gagal dihapus")
        tk?.item()
        return t.path
    }

    private fun copyTree(s: File, t: File, tk: Ticker?) {
        tk?.check()
        if (s.isDirectory) {
            if (!t.mkdirs() && !t.isDirectory) throw FsException("Tidak bisa membuat folder ${t.name}")
            s.listFiles()?.forEach { copyTree(it, File(t, it.name), tk) }
            return
        }
        tk?.file(s.name)
        s.inputStream().use { inp ->
            t.outputStream().use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    tk?.check()
                    val n = inp.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    tk?.bytes(n.toLong())
                }
            }
        }
        t.setLastModified(s.lastModified())
    }

    /** Sampah: folder tersembunyi di penyimpanan internal. Dipindah, bukan disalin, jadi cepat untuk file besar. */
    val trash: String get() = "$home/.ValeTrash"

    fun toTrash(path: String, tk: Ticker? = null): String {
        if (!File(trash).exists()) { if (viaRoot) sh("mkdir -p ${q(trash)}") else File(trash).mkdirs() }
        return transfer(path, trash, move = true, tk = tk)
    }

    fun unique(f: File): File {
        if (!f.exists()) return f
        val base = if (f.isDirectory) f.name else f.nameWithoutExtension
        val ext = if (f.isDirectory || f.extension.isEmpty()) "" else "." + f.extension
        var i = 1
        while (true) {
            val c = File(f.parentFile, "$base ($i)$ext")
            if (!c.exists()) return c
            i++
        }
    }

    fun zip(paths: List<String>, out: File, tk: Ticker? = null) {
        try {
            ZipOutputStream(out.outputStream().buffered()).use { zos ->
                for (p in paths) {
                    val base = File(p)
                    base.walkTopDown().forEach { f ->
                        tk?.check()
                        val rel = base.name + f.path.removePrefix(base.path)
                        if (f.isDirectory) {
                            zos.putNextEntry(ZipEntry("$rel/")); zos.closeEntry()
                        } else {
                            tk?.file(f.name)
                            zos.putNextEntry(ZipEntry(rel).apply { time = f.lastModified() })
                            f.inputStream().use { inp ->
                                val buf = ByteArray(128 * 1024)
                                while (true) { tk?.check(); val n = inp.read(buf); if (n < 0) break; zos.write(buf, 0, n); tk?.bytes(n.toLong()) }
                            }
                            zos.closeEntry()
                        }
                    }
                    tk?.item()
                }
            }
        } catch (e: Throwable) { out.delete(); throw e }
    }

    /** Progres ekstrak dihitung dari byte arsip yang sudah dibaca (ukuran isi asli tidak selalu diketahui). */
    fun unzip(zip: File, dest: File, tk: Ticker? = null) {
        dest.mkdirs()
        val root = dest.canonicalPath + File.separator
        val counting = object : java.io.FilterInputStream(zip.inputStream()) {
            override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) tk?.bytes(it.toLong()) }
        }
        try {
            ZipInputStream(counting.buffered()).use { zis ->
                while (true) {
                    tk?.check()
                    val e = zis.nextEntry ?: break
                    val t = File(dest, e.name)
                    // Lindungi dari "zip slip": entri ../../ tidak boleh keluar dari folder tujuan.
                    if (!t.canonicalPath.startsWith(root)) throw FsException("Arsip berisi path berbahaya, dibatalkan")
                    if (e.isDirectory) t.mkdirs() else {
                        tk?.file(t.name)
                        t.parentFile?.mkdirs()
                        t.outputStream().use { out ->
                            val buf = ByteArray(128 * 1024)
                            while (true) { tk?.check(); val n = zis.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                        }
                    }
                }
            }
            tk?.item()
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) dest.deleteRecursively()
            throw e
        }
    }

    /** File yang tidak bisa dibaca aplikasi lain (milik root) disalin dulu ke cache agar bisa dibuka/dibagikan. */
    fun readable(ctx: Context, item: FItem): File {
        val f = File(item.path)
        if (f.canRead()) return f
        if (!viaRoot) throw FsException("File ini butuh Mode ADB atau Mode root")
        val dir = File(scratch(ctx), "open").apply { mkdirs() }
        val t = File(dir, item.name)
        // Di penyimpanan bersama (mode ADB) pemilik file diatur sistem; chmod/chown hanya untuk cache internal (root).
        sh(if (priv == Priv.ADB) "cp ${q(item.path)} ${q(t.path)}"
           else "cp ${q(item.path)} ${q(t.path)} && chmod 644 ${q(t.path)} && chown ${android.os.Process.myUid()} ${q(t.path)}")
        return t
    }

    // ---------- penyimpanan ----------

    /** Volume terakhir yang terbaca, untuk memberi nama akar kartu SD/USB di judul folder. */
    @Volatile var knownVols: List<Vol> = emptyList(); private set

    /**
     * Semua penyimpanan yang terpasang: internal, kartu SD, flashdisk dan HDD USB (OTG).
     * StorageManager memuat volume USB yang tidak selalu muncul di getExternalFilesDirs.
     */
    fun volumes(ctx: Context): List<Vol> {
        val sm = ctx.getSystemService(StorageManager::class.java)
        val found = LinkedHashMap<String, Pair<String?, Boolean>>() // jalur -> (deskripsi, USB?)
        runCatching {
            sm.storageVolumes.filter { it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY }
                .forEach { v ->
                    val dir = if (Build.VERSION.SDK_INT >= 30) v.directory?.path
                    else runCatching { v.javaClass.getMethod("getPath").invoke(v) as String }.getOrNull()
                    val desc = v.getDescription(ctx)
                    if (dir != null) found[dir] = desc to desc.contains("USB", ignoreCase = true)
                }
        }
        ctx.getExternalFilesDirs(null).filterNotNull().forEach { found.putIfAbsent(it.path.substringBefore("/Android/data"), null to false) }
        // Cadangan bila StorageManager tidak memberi jalur: akar volume di /storage selain emulated/self.
        File("/storage").listFiles()?.filter { it.isDirectory && it.name != "emulated" && it.name != "self" && it.canRead() }
            ?.forEach { found.putIfAbsent(it.path, null to false) }
        found.remove("/storage/emulated")

        var sd = 0; var usb = 0
        return found.entries.sortedBy { if (it.key == home) 0 else 1 }.map { (p, info) ->
            val (desc, isUsb) = info
            val st = runCatching { StatFs(p) }.getOrNull()
            // Internal: kapasitas penuh perangkat (termasuk sistem) seperti Pengaturan Samsung.
            val ss = if (p == home) runCatching { ctx.getSystemService(android.app.usage.StorageStatsManager::class.java) }.getOrNull() else null
            val total = ss?.let { runCatching { it.getTotalBytes(android.os.storage.StorageManager.UUID_DEFAULT) }.getOrNull() } ?: st?.totalBytes ?: 0L
            val free = ss?.let { runCatching { it.getFreeBytes(android.os.storage.StorageManager.UUID_DEFAULT) }.getOrNull() } ?: st?.availableBytes ?: 0L
            when {
                p == home -> Vol("Penyimpanan internal", "Internal", p, total, free)
                isUsb -> { usb++; Vol(desc?.takeIf { it.isNotBlank() } ?: "USB ${usb}", "USB", p, total, free) }
                else -> { sd++; Vol(desc?.takeIf { it.isNotBlank() } ?: if (sd == 1) "Kartu SD" else "Penyimpanan ${sd + 1}", "SD", p, total, free) }
            }
        }.also { knownVols = it }
    }

    /** Total ukuran foto, video, audio dari MediaStore: cepat, tanpa memindai seluruh penyimpanan. */
    fun mediaSizes(ctx: Context): LongArray {
        val out = LongArray(3)
        runCatching {
            ctx.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                arrayOf(MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.SIZE),
                "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1,2,3)", null, null,
            )?.use { c ->
                while (c.moveToNext()) when (c.getInt(0)) {
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> out[0] += c.getLong(1)
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> out[1] += c.getLong(1)
                    MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO -> out[2] += c.getLong(1)
                }
            }
        }
        return out
    }

    // ---------- format ----------

    private val textExt = setOf("txt", "log", "md", "csv", "ini", "conf", "cfg", "prop", "rc", "properties", "srt", "nfo", "list")
    private val codeExt = setOf("xml", "json", "sh", "kt", "java", "js", "ts", "html", "htm", "css", "py", "c", "cpp", "h", "yml", "yaml", "gradle", "sql", "toml", "smali")

    fun kindOf(ext: String): Kind = when (ext) {
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "avif" -> Kind.IMAGE
        in Raw.exts -> Kind.IMAGE
        "mp4", "mkv", "webm", "avi", "mov", "3gp", "3g2", "m4v", "ts", "flv", "f4v", "mpg", "mpeg", "m2v", "vob", "m2ts", "mts", "ogv" -> Kind.VIDEO
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "amr" -> Kind.AUDIO
        "zip", "rar", "7z", "tar", "gz", "xz", "bz2", "obb" -> Kind.ARCHIVE
        "apk", "apks", "xapk", "apkm" -> Kind.APK
        "pdf" -> Kind.PDF
        in textExt -> Kind.TEXT
        in codeExt -> Kind.CODE
        else -> Kind.OTHER
    }

    fun isTextLike(f: FItem) = f.kind == Kind.TEXT || f.kind == Kind.CODE || (f.ext.isEmpty() && f.size < 256 * 1024)

    fun size(b: Long): String {
        // Satuan desimal (1 GB = 1000³ byte), sama dengan Pengaturan dan My Files Samsung.
        if (b < 1000) return "$b B"
        val u = arrayOf("KB", "MB", "GB", "TB")
        var v = b / 1000.0
        var i = 0
        while (v >= 1000 && i < u.lastIndex) { v /= 1000; i++ }
        return String.format(I18n.locale, if (v >= 100) "%.0f %s" else "%.1f %s", v, u[i])
    }

    fun date(ms: Long): String = if (ms <= 0) "-"
        else SimpleDateFormat(if (I18n.active == Lang.ID) "d MMM yyyy HH.mm" else "d MMM yyyy HH:mm", I18n.locale).format(Date(ms))
}

/** Thumbnail foto/video, disimpan di memori (maks 160 gambar kecil). */
object Thumbs {
    // Dibatasi per byte: thumbnail cukup tajam untuk mode kisi tanpa menghabiskan memori.
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtMost(64 shl 20)) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    fun peek(path: String): Bitmap? = cache.get(path)

    fun load(f: FItem): Bitmap? = cache.get(f.path) ?: runCatching {
        val file = File(f.path)
        if (!file.canRead()) return null
        val sz = Size(320, 320)
        if (f.ext in Raw.exts) return Raw.decode(file.path, 320)?.let { Raw.rotate(it, file.path) }?.also { cache.put(f.path, it) }
        val b = if (Build.VERSION.SDK_INT >= 29) {
            if (f.kind == Kind.VIDEO) ThumbnailUtils.createVideoThumbnail(file, sz, null)
            else ThumbnailUtils.createImageThumbnail(file, sz, null)
        } else if (f.kind == Kind.VIDEO) {
            @Suppress("DEPRECATION")
            ThumbnailUtils.createVideoThumbnail(file.path, MediaStore.Video.Thumbnails.MINI_KIND)
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, o)
            var s = 1
            while (o.outWidth / (s * 2) >= 320 && o.outHeight / (s * 2) >= 320) s *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s })
        }
        b?.also { cache.put(f.path, it) }
    }.getOrNull()
}
