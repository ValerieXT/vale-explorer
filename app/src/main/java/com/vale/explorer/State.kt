package com.vale.explorer

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class Listing(val items: List<FItem>, val viaRoot: Boolean, val error: String?)
class Clip(val items: List<FItem>, val move: Boolean)

sealed interface Dlg {
    class Input(val title: String, val initial: String, val action: String, val selectBase: Boolean = false, val onOk: (String) -> Unit) : Dlg
    class Confirm(val title: String, val text: String, val action: String, val onOk: () -> Unit) : Dlg
    class Props(val item: FItem) : Dlg
}

sealed interface Upd {
    data object Idle : Upd
    data object Checking : Upd
    data object Latest : Upd
    data object Available : Upd
    data class Downloading(val got: Long, val total: Long) : Upd
    data object Installing : Upd
    data object Perm : Upd
    data object Done : Upd
    data class Error(val message: String, val retryDownload: Boolean) : Upd
}

/** Satu tab: punya lokasi, riwayat, pilihan, dan posisi gulir sendiri per folder. */
class Tab(start: String?) {
    val id = seq++
    var path by mutableStateOf(start)
    var forward by mutableStateOf(true)
    val history = ArrayDeque<String?>()
    val listings = mutableStateMapOf<String, Listing>()
    var refreshing by mutableStateOf(false)
    val selected = mutableStateMapOf<String, FItem>()
    var query by mutableStateOf<String?>(null)
    var results by mutableStateOf<List<FItem>?>(null)
    var searching by mutableStateOf(false)
    private val scroll = HashMap<String?, LazyListState>()
    fun listState(p: String?) = scroll.getOrPut(p) { LazyListState() }
    val title: String get() = path?.let { Fs.label(it) } ?: "Beranda"

    companion object { private var seq = 0 }
}

fun Fs.label(p: String) = when (p) {
    "/" -> "Root"
    home -> "Internal"
    // Akar kartu SD bernama UUID volume (mis. 0000-0000), tidak bermakna bagi pengguna.
    else -> if (Regex("^/storage/[^/]+$").matches(p) && p != "/storage/emulated") "Kartu SD" else p.substringAfterLast('/')
}

class AppState(private val act: ComponentActivity, private val scope: CoroutineScope, startPath: String?) {
    private val prefs = act.getSharedPreferences("vale", Context.MODE_PRIVATE)

    val tabs = mutableStateListOf(Tab(startPath))
    var cur by mutableIntStateOf(0)
    val tab: Tab get() = tabs[cur.coerceIn(0, tabs.lastIndex)]

    var showHidden by mutableStateOf(prefs.getBoolean("hidden", false)); private set
    var sortBy by mutableStateOf(runCatching { SortBy.valueOf(prefs.getString("sort", "NAME")!!) }.getOrDefault(SortBy.NAME)); private set
    var sortAsc by mutableStateOf(prefs.getBoolean("asc", true)); private set
    var rootMode by mutableStateOf(false); private set
    val rootPresent = Root.present()

    var hasAccess by mutableStateOf(hasAllFiles()); private set
    var clip by mutableStateOf<Clip?>(null)
    var busy by mutableStateOf<String?>(null)
    var dialog by mutableStateOf<Dlg?>(null)
    var viewer by mutableStateOf<FItem?>(null)
    var aboutOpen by mutableStateOf(false)

    var vols by mutableStateOf<List<Vol>>(emptyList()); private set
    var media by mutableStateOf<LongArray?>(null); private set

    var upd by mutableStateOf<Upd>(Upd.Idle)
    var release by mutableStateOf<Updater.Release?>(null)
    var autoUpd by mutableStateOf(prefs.getBoolean("upd_auto", true)); private set
    val versionName: String = BuildConfig.VERSION_NAME

    private var searchJob: Job? = null

    init {
        if (prefs.getBoolean("root", false) && rootPresent) setRoot(true, quiet = true)
        scope.launch {
            Updater.events.collect { e ->
                upd = when (e) {
                    is Updater.Ev.Progress -> Upd.Downloading(e.got, if (e.total > 0) e.total else release?.size ?: 0)
                    Updater.Ev.Downloaded -> { if (Updater.canInstall(act)) { install(); return@collect } else Upd.Perm }
                    Updater.Ev.Installing -> Upd.Installing
                    Updater.Ev.Installed -> Upd.Done
                    is Updater.Ev.Error -> Upd.Error(e.message, e.download)
                }
            }
        }
        loadHome()
        startPath?.let { load(tab, it) }
        if (autoUpd) checkUpdate(silent = true)
    }

    // ---------- izin ----------

    private fun hasAllFiles(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(act, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            runCatching {
                act.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${act.packageName}")))
            }.onFailure { act.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        } else ActivityCompat.requestPermissions(
            act, arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 1
        )
    }

    fun onResume() {
        val had = hasAccess
        hasAccess = hasAllFiles()
        if (!had && hasAccess) loadHome()
        tabs.forEach { t -> t.path?.let { load(t, it, quiet = true) } }
        if (upd == Upd.Perm && Updater.canInstall(act)) install()
    }

    // ---------- pengaturan ----------

    fun toggleHidden() { showHidden = !showHidden; prefs.edit().putBoolean("hidden", showHidden).apply() }
    fun setSort(by: SortBy) {
        if (sortBy == by) sortAsc = !sortAsc else { sortBy = by; sortAsc = by == SortBy.NAME || by == SortBy.TYPE }
        prefs.edit().putString("sort", sortBy.name).putBoolean("asc", sortAsc).apply()
    }
    fun setAutoUpdate(on: Boolean) { autoUpd = on; prefs.edit().putBoolean("upd_auto", on).apply() }

    fun setRoot(on: Boolean, quiet: Boolean = false) {
        if (!on) {
            Fs.rootMode = false; rootMode = false
            prefs.edit().putBoolean("root", false).apply()
            return
        }
        scope.launch {
            busy = if (quiet) null else "Meminta izin root"
            val ok = withContext(Dispatchers.IO) { Root.grant() }
            busy = null
            Fs.rootMode = ok; rootMode = ok
            prefs.edit().putBoolean("root", ok).apply()
            if (!ok && !quiet) toast("Izin root ditolak atau perangkat belum di-root")
            if (ok) tabs.forEach { t -> t.path?.let { load(t, it, quiet = true) } }
        }
    }

    // ---------- tab ----------

    fun newTab(path: String?) {
        tabs.add(Tab(path)); cur = tabs.lastIndex
        path?.let { load(tab, it) }
    }

    fun closeTab(i: Int) {
        if (tabs.size == 1) return
        tabs.removeAt(i)
        if (cur >= i && cur > 0) cur--
    }

    /** Jendela baru: task terpisah, di samping jendela ini kalau layar dibagi. */
    fun newWindow(path: String?) {
        act.startActivity(
            Intent(act, MainActivity::class.java).putExtra(MainActivity.EXTRA_PATH, path).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                    Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
            )
        )
    }

    // ---------- navigasi ----------

    fun go(t: Tab, p: String?, forward: Boolean = true) {
        if (p == t.path) return
        t.history.addLast(t.path)
        t.forward = forward
        t.selected.clear(); t.query = null; t.results = null
        t.path = p
        if (p != null) load(t, p) else loadHome()
    }

    /** Tombol kembali di header: naik satu folder; dari akar penyimpanan kembali ke Beranda. */
    fun goParent(t: Tab) {
        val p = t.path ?: return
        val atRoot = p == "/" || vols.any { it.path == p }
        go(t, if (atRoot) null else Fs.parent(p), forward = false)
    }

    fun canBack(t: Tab) = t.selected.isNotEmpty() || t.query != null || t.history.isNotEmpty()

    fun back(t: Tab) {
        when {
            t.selected.isNotEmpty() -> t.selected.clear()
            t.query != null -> closeSearch(t)
            t.history.isNotEmpty() -> {
                val p = t.history.removeLast()
                t.forward = false
                t.selected.clear()
                t.path = p
                if (p != null) load(t, p) else loadHome()
            }
        }
    }

    fun load(t: Tab, p: String, quiet: Boolean = false) {
        if (!quiet) t.refreshing = true
        scope.launch {
            val l = withContext(Dispatchers.IO) {
                try { Fs.list(p).let { (items, root) -> Listing(items, root, null) } }
                catch (e: Exception) { Listing(emptyList(), false, e.message ?: "Gagal membuka folder") }
            }
            t.listings[p] = l
            t.refreshing = false
        }
    }

    fun loadHome() {
        scope.launch {
            vols = withContext(Dispatchers.IO) { Fs.volumes(act) }
            media = withContext(Dispatchers.IO) { Fs.mediaSizes(act) }
        }
    }

    fun arrange(items: List<FItem>): List<FItem> {
        val v = if (showHidden) items else items.filterNot { it.hidden }
        val by: Comparator<FItem> = when (sortBy) {
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.SIZE -> compareBy { it.size }
            SortBy.DATE -> compareBy { it.modified }
            SortBy.TYPE -> compareBy<FItem> { it.ext }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        return v.sortedWith(compareByDescending<FItem> { it.isDir }.then(if (sortAsc) by else by.reversed()))
    }

    // ---------- cari ----------

    fun openSearch(t: Tab) { t.query = ""; t.results = null; t.selected.clear() }
    fun closeSearch(t: Tab) { searchJob?.cancel(); t.query = null; t.results = null; t.searching = false }

    fun search(t: Tab, q: String) {
        t.query = q
        searchJob?.cancel()
        if (q.isBlank()) { t.results = null; t.searching = false; return }
        val base = t.path ?: Fs.home
        searchJob = scope.launch {
            delay(250)
            t.searching = true
            t.results = withContext(Dispatchers.IO) { runCatching { Fs.search(base, q.trim()) }.getOrDefault(emptyList()) }
            t.searching = false
        }
    }

    // ---------- pilih & buka ----------

    fun toggle(t: Tab, f: FItem) { if (t.selected.remove(f.path) == null) t.selected[f.path] = f }

    fun selectAll(t: Tab) {
        val items = t.results ?: t.path?.let { t.listings[it] }?.items?.let(::arrange) ?: return
        if (t.selected.size == items.size) t.selected.clear() else items.forEach { t.selected[it.path] = it }
    }

    fun open(t: Tab, f: FItem) {
        when {
            f.isDir -> go(t, f.path)
            Fs.isTextLike(f) -> viewer = f
            else -> openExternal(f, chooser = false)
        }
    }

    fun openExternal(f: FItem, chooser: Boolean) = scope.launch {
        try {
            val file = withContext(Dispatchers.IO) { Fs.readable(act, f) }
            val uri = FileProvider.getUriForFile(act, "${act.packageName}.files", file)
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.ext) ?: "*/*"
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            act.startActivity(if (chooser) Intent.createChooser(i, "Buka dengan") else i)
        } catch (e: android.content.ActivityNotFoundException) {
            if (Fs.isTextLike(f) || f.size < 2 * 1024 * 1024) viewer = f else toast("Tidak ada aplikasi untuk membuka file ini")
        } catch (e: Exception) {
            toast(e.message ?: "Gagal membuka file")
        }
    }

    fun share(items: List<FItem>) = scope.launch {
        try {
            val uris = withContext(Dispatchers.IO) {
                items.filterNot { it.isDir }.map { FileProvider.getUriForFile(act, "${act.packageName}.files", Fs.readable(act, it)) }
            }
            if (uris.isEmpty()) return@launch toast("Folder tidak bisa dibagikan. Kompres ke ZIP dulu")
            val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            i.type = "*/*"
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            act.startActivity(Intent.createChooser(i, "Bagikan"))
        } catch (e: Exception) { toast(e.message ?: "Gagal membagikan") }
    }

    fun copyPath(f: FItem) {
        (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("path", f.path))
        if (Build.VERSION.SDK_INT < 33) toast("Path tersalin")
    }

    // ---------- operasi file ----------

    private fun op(label: String, after: () -> Unit = {}, block: () -> Unit) {
        scope.launch {
            busy = label
            try { withContext(Dispatchers.IO) { block() }; after() }
            catch (e: Exception) { toast(e.message ?: "Gagal") }
            finally {
                busy = null
                tabs.forEach { t -> t.path?.let { load(t, it, quiet = true) } }
            }
        }
    }

    fun cut(t: Tab, move: Boolean) {
        clip = Clip(t.selected.values.toList(), move)
        t.selected.clear()
    }

    fun paste(t: Tab) {
        val c = clip ?: return
        val dst = t.path ?: return
        op(if (c.move) "Memindahkan ${c.items.size} item" else "Menyalin ${c.items.size} item", after = { clip = null }) {
            c.items.forEach { Fs.transfer(it.path, dst, c.move) }
        }
    }

    fun askDelete(t: Tab) {
        val items = t.selected.values.toList()
        val what = if (items.size == 1) "“${items[0].name}”" else "${items.size} item"
        dialog = Dlg.Confirm("Hapus $what?", "Tindakan ini tidak bisa dibatalkan. File tidak masuk ke tempat sampah.", "Hapus") {
            t.selected.clear()
            op("Menghapus $what") { items.forEach { Fs.delete(it.path) } }
        }
    }

    fun askRename(t: Tab) {
        val f = t.selected.values.singleOrNull() ?: return
        dialog = Dlg.Input("Ganti nama", f.name, "Simpan", selectBase = !f.isDir) { n ->
            t.selected.clear()
            if (n != f.name) op("Mengganti nama") { Fs.rename(f.path, n) }
        }
    }

    fun askNew(t: Tab, folder: Boolean) {
        val dir = t.path ?: return
        dialog = Dlg.Input(if (folder) "Folder baru" else "File baru", if (folder) "Folder baru" else "catatan.txt", "Buat", selectBase = !folder) { n ->
            op("Membuat $n") { if (folder) Fs.mkdir(dir, n) else Fs.newFile(dir, n) }
        }
    }

    fun zip(t: Tab) {
        val items = t.selected.values.toList()
        val dir = t.path ?: items.firstOrNull()?.path?.let(Fs::parent) ?: return
        val name = if (items.size == 1) items[0].name.substringBeforeLast('.').ifEmpty { items[0].name } else "Arsip"
        t.selected.clear()
        op("Mengompres ${items.size} item") { Fs.zip(items.map { it.path }, Fs.unique(File(dir, "$name.zip"))) }
    }

    fun unzip(t: Tab) {
        val f = t.selected.values.singleOrNull() ?: return
        t.selected.clear()
        op("Mengekstrak ${f.name}") { Fs.unzip(File(f.path), Fs.unique(File(File(f.path).parentFile, f.name.substringBeforeLast('.')))) }
    }

    fun saveText(f: FItem, text: String, done: () -> Unit) = op("Menyimpan", after = done) { Fs.writeText(act, f.path, text) }

    // ---------- update aplikasi ----------

    fun checkUpdate(silent: Boolean = false) {
        if (!silent) upd = Upd.Checking
        scope.launch {
            try {
                val r = Updater.latest()
                release = r
                upd = when {
                    r != null && r.code > BuildConfig.VERSION_CODE -> Upd.Available
                    silent -> upd
                    else -> Upd.Latest
                }
            } catch (e: Exception) {
                if (!silent) upd = Upd.Error(Updater.friendly(e), false)
            }
        }
    }

    fun download() {
        val r = release ?: return
        upd = Upd.Downloading(0, r.size)
        scope.launch { Updater.download(act, r) }
    }

    private var installAt = 0L
    fun install() {
        if (!Updater.canInstall(act)) { upd = Upd.Perm; return }
        if (System.currentTimeMillis() - installAt < 4000) return
        installAt = System.currentTimeMillis()
        upd = Upd.Installing
        scope.launch { Updater.install(act) }
    }

    fun openInstallSettings() = Updater.openInstallSettings(act)

    fun openUrl(url: String) = runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    fun toast(m: String) = Toast.makeText(act, m, Toast.LENGTH_SHORT).show()
}
