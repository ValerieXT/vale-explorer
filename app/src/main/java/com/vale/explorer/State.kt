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
import androidx.compose.foundation.lazy.grid.LazyGridState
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

class Listing(val items: List<FItem>, val via: Priv, val error: String?)
enum class Theme(val label: String) { AUTO("Otomatis"), LIGHT("Terang"), DARK("Gelap") }
class Clip(val items: List<FItem>, val move: Boolean)
/** Foto, video atau audio yang dibuka di penampil bawaan, bersama file sejenis di folder yang sama. */
class MediaOpen(val kind: Kind, val items: List<FItem>, val start: Int)

sealed interface Dlg {
    class Input(val title: String, val initial: String, val action: String, val selectBase: Boolean = false, val onOk: (String) -> Unit) : Dlg
    class Confirm(val title: String, val text: String, val action: String, val onOk: () -> Unit) : Dlg
    class Choice(val title: String, val options: List<Opt>) : Dlg
    class Opt(val label: String, val sub: String, val danger: Boolean = false, val run: () -> Unit)
    class Props(val item: FItem) : Dlg
    class Compress(val items: List<FItem>, val dir: String, val name: String) : Dlg
    class Password(val title: String, val onOk: (String) -> Unit) : Dlg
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
    /** Mode pilih dibuka dari tombol Pilih, aktif walau belum ada yang dipilih. */
    var picking by mutableStateOf(false)
    val selMode get() = picking || selected.isNotEmpty()
    var query by mutableStateOf<String?>(null)
    var results by mutableStateOf<List<FItem>?>(null)
    var searching by mutableStateOf(false)
    private val scroll = HashMap<String?, LazyListState>()
    private val gridScroll = HashMap<String?, LazyGridState>()
    fun listState(p: String?) = scroll.getOrPut(p) { LazyListState() }
    fun gridState(p: String?) = gridScroll.getOrPut(p) { LazyGridState() }
    /** Masuk ke folder selalu mulai dari atas; posisi hanya diingat saat kembali. */
    fun resetScroll(p: String?) { scroll.remove(p); gridScroll.remove(p) }
    val title: String get() = path?.let { Fs.label(it) } ?: "Beranda"

    companion object { private var seq = 0 }
}

fun Fs.label(p: String) = when {
    Catalog.isCat(p) -> Catalog.dir(p)?.let { labelOf(it) } ?: Catalog.cat(p)?.label ?: "Kategori"
    else -> labelOf(p)
}

private fun Fs.labelOf(p: String) = when (p) {
    "/" -> "Root"
    home -> "Internal"
    trash -> "Sampah"
    // Akar kartu SD bernama UUID volume (mis. 0000-0000), tidak bermakna bagi pengguna.
    else -> knownVols.firstOrNull { it.path == p }?.name
        ?: if (Regex("^/storage/[^/]+$").matches(p) && p != "/storage/emulated") "Kartu SD" else p.substringAfterLast('/')
}

private const val TRASH_DAYS = 30
private const val REQ_SETTINGS = 4120
private const val REQ_FIRST = 4121

class AppState(private val act: ComponentActivity, private val scope: CoroutineScope, startPath: String?) {
    private val prefs = act.getSharedPreferences("vale", Context.MODE_PRIVATE)

    val tabs = mutableStateListOf(Tab(startPath))
    var cur by mutableIntStateOf(0)
    val tab: Tab get() = tabs[cur.coerceIn(0, tabs.lastIndex)]

    var showHidden by mutableStateOf(prefs.getBoolean("hidden", false)); private set
    // Urutan disimpan per lokasi: mengubahnya di satu folder tidak memengaruhi subfolder atau folder lain.
    private val sortPrefs = act.getSharedPreferences("sort", Context.MODE_PRIVATE)
    private val sorts = mutableStateMapOf<String, Pair<SortBy, Boolean>>()
    private val viewPrefs = act.getSharedPreferences("view", Context.MODE_PRIVATE)
    private val views = mutableStateMapOf<String, ViewMode>()
    /** Tampilan per folder/halaman; yang belum diatur memakai tampilan bawaan dari Pengaturan. */
    fun viewOf(path: String?): ViewMode {
        val k = path ?: "~"
        return views[k] ?: viewPrefs.getString(k, null)?.let { runCatching { ViewMode.valueOf(it) }.getOrNull() } ?: viewMode
    }
    fun setView(path: String?, v: ViewMode) {
        val k = path ?: "~"
        views[k] = v
        viewPrefs.edit().putString(k, v.name).apply()
    }
    fun sortOf(path: String?): Pair<SortBy, Boolean> {
        val k = path ?: "~"
        return sorts[k] ?: sortPrefs.getString(k, null)?.split(':')?.let { v ->
            runCatching { SortBy.valueOf(v[0]) to (v.getOrNull(1) == "1") }.getOrNull()
        } ?: (SortBy.NAME to true)
    }
    var priv by mutableStateOf(Priv.NONE); private set
    val rootMode get() = priv == Priv.ROOT
    val adbMode get() = priv == Priv.ADB
    val rootPresent = Root.present()
    var theme by mutableStateOf(runCatching { Theme.valueOf(prefs.getString("theme", "AUTO")!!) }.getOrDefault(Theme.AUTO)); private set
    var fabOpen by mutableStateOf(false)
    var sortOpen by mutableStateOf(false)
    val ctx: Context get() = act
    var adbSetupOpen by mutableStateOf(false)
    /** Pengguna sedang memasangkan; begitu tersambung, Mode ADB langsung aktif. */
    private var pairing = false
    private val trashIndex = act.getSharedPreferences("trash", Context.MODE_PRIVATE)
    private val trashTime = act.getSharedPreferences("trash_time", Context.MODE_PRIVATE)

    var hasAccess by mutableStateOf(hasAllFiles()); private set
    var clip by mutableStateOf<Clip?>(null)
    var busy by mutableStateOf<String?>(null)
    var dialog by mutableStateOf<Dlg?>(null)
    var viewer by mutableStateOf<FItem?>(null)
    var preview by mutableStateOf<SelPreview?>(null)
    var openMedia by mutableStateOf<MediaOpen?>(null)
    var pdf by mutableStateOf<FItem?>(null)
    var archive by mutableStateOf<FItem?>(null)
    var aboutOpen by mutableStateOf(false)

    var vols by mutableStateOf<List<Vol>>(emptyList()); private set
    var media by mutableStateOf<LongArray?>(null); private set

    var upd by mutableStateOf<Upd>(Upd.Idle)
    var release by mutableStateOf<Updater.Release?>(null)
    var autoUpd by mutableStateOf(prefs.getBoolean("upd_auto", true)); private set
    val versionName: String = BuildConfig.VERSION_NAME

    private var searchJob: Job? = null

    init {
        purgeTrash()
        when (prefs.getString("priv", null) ?: if (prefs.getBoolean("root", false)) "ROOT" else "NONE") {
            "ROOT" -> if (rootPresent) setRoot(true, quiet = true)
            "ADB" -> { Fs.priv = Priv.ADB; priv = Priv.ADB }
        }
        // Layanan Shizuku bisa tersambung belakangan (mis. baru dinyalakan): muat ulang tab saat itu terjadi.
        runCatching {
            rikka.shizuku.Shizuku.addBinderReceivedListenerSticky {
                if (adbMode) act.runOnUiThread { tabs.forEach { t -> t.path?.let { load(t, it, quiet = true) } } }
            }
            rikka.shizuku.Shizuku.addRequestPermissionResultListener { code, result ->
                if (code == Adb.REQ) act.runOnUiThread {
                    if (result == PackageManager.PERMISSION_GRANTED) enableAdb() else toast("Izin Shizuku ditolak")
                }
            }
        }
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
        // Pemasangan selesai (dari notifikasi): aktifkan Mode ADB dan tutup layar pemasangan.
        scope.launch { LocalAdb.state.collect { if (it == LocalAdb.St.Connected && LocalAdb.connected && pairing) { pairing = false; enableAdb() } } }
        reconnectAdb()
        askAllOnce()
        loadHome()
        startPath?.let { load(tab, it) }
        if (autoUpd) checkUpdate(silent = true)
    }

    // ---------- izin ----------

    private fun hasAllFiles(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(act, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private var permWatch: kotlinx.coroutines.Job? = null

    /**
     * Buka halaman izin di Pengaturan lalu pantau; begitu izinnya aktif, halaman itu ditutup dan
     * Vale Explorer kembali ke depan sendiri, tanpa pengguna menekan tombol kembali.
     */
    @Suppress("DEPRECATION")
    private fun settingsFor(intents: List<Intent>, granted: () -> Boolean) {
        val opened = intents.any { i -> runCatching { act.startActivityForResult(i, REQ_SETTINGS) }.isSuccess }
        if (!opened) return
        permWatch?.cancel()
        permWatch = scope.launch {
            val end = System.currentTimeMillis() + 180_000
            while (System.currentTimeMillis() < end) {
                delay(300)
                if (!granted()) continue
                act.finishActivity(REQ_SETTINGS)
                delay(400)
                // Cadangan kalau Pengaturan terbuka di task lain sehingga tidak bisa ditutup dari sini.
                if (!act.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) runCatching {
                    act.startActivity(Intent(act, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
                break
            }
        }
    }

    /** Sekali saat pertama dibuka: semua izin runtime dalam satu rangkaian dialog, lalu akses semua file. */
    private fun askAllOnce() {
        if (prefs.getBoolean("permsAsked", false)) return
        prefs.edit().putBoolean("permsAsked", true).apply()
        val want = buildList {
            if (Build.VERSION.SDK_INT >= 33) { add(Manifest.permission.POST_NOTIFICATIONS); add(Manifest.permission.NEARBY_WIFI_DEVICES) }
            else add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 31) { add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_ADVERTISE); add(Manifest.permission.BLUETOOTH_CONNECT) }
            if (Build.VERSION.SDK_INT < 30) { add(Manifest.permission.READ_EXTERNAL_STORAGE); add(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
        }.filter { ContextCompat.checkSelfPermission(act, it) != PackageManager.PERMISSION_GRANTED }
        if (want.isEmpty()) onPerms(REQ_FIRST) else ActivityCompat.requestPermissions(act, want.toTypedArray(), REQ_FIRST)
    }

    /** Setelah dialog izin runtime pertama: lanjut ke halaman akses semua file bila belum diberi. */
    fun onPerms(code: Int) {
        if (code == REQ_FIRST && Build.VERSION.SDK_INT >= 30 && !hasAllFiles()) requestAccess()
    }

    fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            settingsFor(
                listOf(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${act.packageName}")),
                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                ),
            ) { hasAllFiles() }
        } else ActivityCompat.requestPermissions(
            act, arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 1
        )
    }

    fun onResume() {
        val had = hasAccess
        hasAccess = hasAllFiles()
        if (!had && hasAccess) loadHome() else loadVols()
        tabs.forEach { t -> t.path?.let { load(t, it, quiet = true) } }
        if (upd == Upd.Perm && Updater.canInstall(act)) install()
        reconnectAdb()
    }

    // ---------- pengaturan ----------

    var lang by mutableStateOf(runCatching { Lang.valueOf(prefs.getString("lang", "AUTO")!!) }.getOrDefault(Lang.AUTO)); private set
    fun chooseLang(l: Lang) { lang = l; I18n.active = I18n.resolve(l); prefs.edit().putString("lang", l.name).apply() }
    private val langInit = run { I18n.active = I18n.resolve(lang) }
    var viewMode by mutableStateOf(runCatching { ViewMode.valueOf(prefs.getString("view", "LIST")!!) }.getOrDefault(ViewMode.LIST)); private set
    fun chooseView(v: ViewMode) { viewMode = v; prefs.edit().putString("view", v.name).apply() }
    fun toggleHidden() { showHidden = !showHidden; prefs.edit().putBoolean("hidden", showHidden).apply() }
    fun setSort(path: String?, by: SortBy) {
        val (cur, asc) = sortOf(path)
        val next = if (cur == by) by to !asc else by to (by == SortBy.NAME || by == SortBy.TYPE)
        val k = path ?: "~"
        sorts[k] = next
        sortPrefs.edit().putString(k, "${next.first.name}:${if (next.second) 1 else 0}").apply()
    }
    fun setAutoUpdate(on: Boolean) { autoUpd = on; prefs.edit().putBoolean("upd_auto", on).apply() }

    fun chooseTheme(v: Theme) { theme = v; prefs.edit().putString("theme", v.name).apply() }

    private fun applyPriv(p: Priv) {
        Fs.priv = p; priv = p
        prefs.edit().putString("priv", p.name).apply()
        tabs.forEach { t -> t.listings.clear(); t.path?.let { load(t, it, quiet = true) } }
    }

    fun setRoot(on: Boolean, quiet: Boolean = false) {
        if (!on) { if (rootMode) applyPriv(Priv.NONE); return }
        scope.launch {
            busy = if (quiet) null else "Meminta izin root"
            val ok = withContext(Dispatchers.IO) { Root.grant() }
            busy = null
            if (ok) applyPriv(Priv.ROOT)
            else if (!quiet) toast("Izin root ditolak atau perangkat belum di-root")
        }
    }


    /** Mode ADB: ADB bawaan dulu (tanpa aplikasi lain); kalau belum dipasangkan, buka layar pemasangan. */
    fun setAdb(on: Boolean) {
        if (!on) { if (adbMode) applyPriv(Priv.NONE); return }
        scope.launch {
            if (LocalAdb.supported && LocalAdb.paired(act)) {
                busy = "Menyambung ADB"
                val ok = LocalAdb.connect(act)
                busy = null
                if (ok) return@launch enableAdb()
            }
            if (Adb.shizukuGranted()) enableAdb() else adbSetupOpen = true
        }
    }

    /** Mulai pemasangan: izin notifikasi (kode diketik di notifikasi), layanan pencari, lalu buka Opsi pengembang. */
    fun startPairing() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(act, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(act, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
            toast("Izinkan notifikasi, lalu tekan Mulai pemasangan lagi")
            return
        }
        pairing = true
        PairService.start(act)
        openDevOptions()
    }

    fun openDevOptions() {
        runCatching { act.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
            .onFailure {
                toast("Aktifkan Opsi pengembang: ketuk Nomor versi 7 kali")
                runCatching { act.startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }
            }
    }

    /** Untuk layar terbagi: port dan kode diketik langsung di aplikasi. */
    fun manualPair(port: Int, code: String) = scope.launch { pairing = true; LocalAdb.pair(act, "127.0.0.1", port, code) }

    fun forgetAdb() { LocalAdb.forget(act); if (adbMode && !Adb.shizukuGranted()) applyPriv(Priv.NONE) }

    /** Cadangan: Shizuku, untuk yang sudah memakainya. */
    fun useShizuku() {
        when {
            !Adb.shizukuRunning() -> dialog = Dlg.Confirm(
                "Shizuku belum berjalan",
                "Mode ADB memakai aplikasi Shizuku. Pasang Shizuku, buka, lalu tekan Mulai lewat Wireless debugging. Setelah itu aktifkan lagi Mode ADB di sini.",
                "Buka Shizuku",
            ) {
                val launch = act.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                if (launch != null) act.startActivity(launch)
                else openUrl("https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api")
            }
            Adb.shizukuGranted() -> enableAdb()
            else -> runCatching { rikka.shizuku.Shizuku.requestPermission(Adb.REQ) }.onFailure { toast("Versi Shizuku terlalu lama") }
        }
    }

    private fun enableAdb() { adbSetupOpen = false; if (!adbMode) { applyPriv(Priv.ADB); toast("Mode ADB aktif") } }

    /** Wireless debugging mati sendiri setelah HP restart; sambung ulang diam-diam kalau sudah pernah dipasangkan. */
    private fun reconnectAdb() {
        if (!adbMode || LocalAdb.connected || !LocalAdb.supported || !LocalAdb.paired(act)) return
        scope.launch { if (LocalAdb.connect(act)) tabs.forEach { t -> t.listings.clear(); t.path?.let { load(t, it, quiet = true) } } }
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
        if (forward) t.resetScroll(p)
        t.selected.clear(); t.picking = false; t.query = null; t.results = null
        t.path = p
        if (p != null) load(t, p) else loadHome()
    }

    /** Tombol kembali di header: naik satu folder; dari akar penyimpanan kembali ke Beranda. */
    fun goParent(t: Tab) { val p = t.path ?: return; go(t, upOf(p), forward = false) }

    /** Satu tingkat di atas: folder kategori ke kategorinya, akar penyimpanan atau kategori ke Beranda. */
    private fun upOf(p: String): String? {
        if (Catalog.isCat(p)) return Catalog.dir(p)?.let { Catalog.path(Catalog.cat(p)!!) }
        return if (p == "/" || vols.any { it.path == p }) null else Fs.parent(p)
    }

    // Tanpa riwayat (tab baru atau tab yang dipulihkan) kembali tetap naik ke atas sampai Beranda, tidak langsung keluar.
    fun canBack(t: Tab) = t.selMode || t.query != null || t.history.isNotEmpty() || t.path != null

    fun back(t: Tab) {
        when {
            t.selMode -> { t.selected.clear(); t.picking = false }
            t.query != null -> closeSearch(t)
            t.history.isNotEmpty() || t.path != null -> {
                val p = if (t.history.isNotEmpty()) t.history.removeLast() else upOf(t.path!!)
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
            val l = if (Catalog.isCat(p)) {
                // Setelah operasi file: buang dulu yang sudah tidak ada (instan), baru pindai ulang penuh di belakang.
                val old = t.listings[p]
                if (old != null) {
                    t.listings[p] = Listing(withContext(Dispatchers.IO) { old.items.filter { java.io.File(it.path).exists() } }, old.via, null)
                    t.refreshing = false
                }
                val ix = Catalog.get(force = old != null)
                catCounts = Catalog.counts(ix)
                Listing(Catalog.items(ix, Catalog.cat(p) ?: Cat.IMAGE, Catalog.dir(p)), Priv.NONE, null)
            } else withContext(Dispatchers.IO) {
                try { Fs.list(p).let { (items, shell) -> Listing(items, if (shell) Fs.priv else Priv.NONE, null) } }
                catch (e: Exception) { Listing(emptyList(), Priv.NONE, e.message ?: "Gagal membuka folder") }
            }
            t.listings[p] = l
            t.refreshing = false
        }
    }

    /** Dipanggil juga saat flashdisk/HDD/kartu SD dicolok atau dicabut. */
    fun loadVols() {
        scope.launch {
            // Volume yang baru terpasang kadang belum bisa dibaca ukurannya; coba lagi sebentar kemudian.
            repeat(4) { i ->
                vols = withContext(Dispatchers.IO) { Fs.volumes(act) }
                if (vols.all { it.total > 0 }) return@launch
                delay(800L * (i + 1))
            }
        }
    }

    fun loadHome() {
        scope.launch {
            vols = withContext(Dispatchers.IO) { Fs.volumes(act) }
            media = withContext(Dispatchers.IO) { Fs.mediaSizes(act) }
            // Ringkasan Download dan Sampah, lalu jumlah per kategori dari indeks seluruh penyimpanan.
            val paths = listOf("${Fs.home}/${Environment.DIRECTORY_DOWNLOADS}", Fs.trash)
            folderStats = withContext(Dispatchers.IO) { paths.associateWith { Fs.summary(it) } }
            if (hasAccess) catCounts = Catalog.counts(Catalog.get(maxAgeMs = 300_000))
        }
    }

    var folderStats by mutableStateOf<Map<String, String>>(emptyMap()); private set
    var catCounts by mutableStateOf<Map<Cat, Int>?>(null); private set
    var homeGrid by mutableStateOf(prefs.getBoolean("home_grid", false)); private set
    fun chooseHomeGrid(on: Boolean) { homeGrid = on; prefs.edit().putBoolean("home_grid", on).apply() }
    var catByFolder by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var cleanerOpen by mutableStateOf(false)
    var analysisOpen by mutableStateOf(false)
    var dupImagesOpen by mutableStateOf(false)

    fun arrange(items: List<FItem>, path: String?): List<FItem> {
        val (sortBy, sortAsc) = sortOf(path)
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
        val base = t.path?.takeUnless { Catalog.isCat(it) } ?: Fs.home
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
        val items = t.results ?: t.path?.let { p -> t.listings[p]?.items?.let { arrange(it, p) } } ?: return
        if (t.selected.size == items.size) t.selected.clear() else items.forEach { t.selected[it.path] = it }
    }

    fun open(t: Tab, f: FItem) {
        if (f.isDir) return go(t, f.path)
        val siblings = t.results ?: t.path?.let { p -> t.listings[p]?.items?.let { arrange(it, p) } } ?: listOf(f)
        openFile(f, siblings)
    }

    /** Pilih penampil bawaan sesuai jenis file; yang tidak dikenal dibuka aplikasi lain. */
    fun openFile(f: FItem, siblings: List<FItem> = listOf(f)) {
        when {
            f.kind == Kind.IMAGE || f.kind == Kind.VIDEO || f.kind == Kind.AUDIO -> {
                val all = siblings.filter { it.kind == f.kind }.ifEmpty { listOf(f) }
                openMedia = MediaOpen(f.kind, all, all.indexOfFirst { it.path == f.path }.coerceAtLeast(0))
            }
            f.kind == Kind.PDF -> pdf = f
            f.ext == "apks" || f.ext == "xapk" || f.ext == "apkm" -> installSplit(f)
            f.kind != Kind.APK && Arc.canOpen(f) -> archive = f
            Fs.isTextLike(f) -> viewer = f
            else -> openExternal(f, chooser = false)
        }
    }

    /** Buka satu file di dalam arsip: diekstrak ke cache dulu, lalu dibuka dengan penampil bawaan. */
    fun openArchiveEntry(arc: FItem, e: ArcEntry, password: String?) {
        scope.launch {
            busy = "Membuka ${e.name}"
            try {
                val out = withContext(Dispatchers.IO) {
                    val dir = File(act.cacheDir, "arsip/${System.nanoTime()}")
                    Arc.open(Fs.readable(act, arc), password).use { it.extract(dir, intArrayOf(e.index), password, null) }
                    File(dir, e.path)
                }
                with(Fs) { openFile(out.toItem()) }
            } catch (x: ArcPasswordException) {
                dialog = Dlg.Password("Kata sandi arsip") { pw -> openArchiveEntry(arc, e, pw) }
            } catch (x: Exception) { toast(x.message ?: "Gagal membuka") } finally { busy = null }
        }
    }

    /** Ekstrak arsip (seluruhnya atau satu subfolder) ke folder baru di sebelahnya, atau di tempat. */
    fun extractArchive(f: FItem, newFolder: Boolean, password: String? = null, sub: String = "") {
        val parent = File(f.path).parentFile ?: return
        val base = f.name.replace(Regex("""\.(tar\.(gz|bz2|xz)|[^.]+)$""", RegexOption.IGNORE_CASE), "")
        val dest = if (newFolder) Fs.unique(File(parent, (if (sub.isNotEmpty()) sub.substringAfterLast('/') else base).ifEmpty { "Ekstrak" })) else parent
        Tasks.start(act, TaskKind.UNZIP, 1, dest.name, { File(f.path).length() }, { tk ->
            Arc.open(Fs.readable(act, f), password).use { h ->
                val idx = if (sub.isEmpty()) null else h.entries.filter { it.path == sub || it.path.startsWith("$sub/") }.map { it.index }.toIntArray()
                h.extract(dest, idx, password, tk, flatten = if (sub.isEmpty()) "" else sub.substringBeforeLast('/', ""))
            }
        }) { tk ->
            tabs.forEach { t -> t.path?.let { load(t, it, quiet = true) } }
            if (tk.status == TaskStatus.FAILED) {
                if (tk.error == ArcPasswordException().message) {
                    Tasks.dismiss(tk)
                    dialog = Dlg.Password("Kata sandi arsip") { pw -> extractArchive(f, newFolder, pw, sub) }
                } else toast(tk.error ?: "Gagal")
            }
        }
    }

    fun compress(items: List<FItem>, dir: String, name: String, fmt: ArcFormat, level: ArcLevel, verify: Boolean) {
        val paths = items.map { it.path }
        val out = Fs.unique(File(dir, "$name.${fmt.ext}"))
        task(TaskKind.ZIP, paths, out.name, measure = { Arc.inputBytes(paths) }) { tk -> Arc.create(paths, out, fmt, level, verify, tk) }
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
            val files = withContext(Dispatchers.IO) { items.filterNot { it.isDir }.map { Fs.readable(act, it) } }
            if (files.isEmpty()) return@launch toast("Folder tidak bisa dibagikan. Kompres ke ZIP dulu")
            shareSheet(files)
        } catch (e: Exception) { toast(e.message ?: "Gagal membagikan") }
    }

    /** Dari Kirim File: lewat WhatsApp, Telegram, email, dll., tanpa Vale Explorer di HP penerima. */
    fun shareOut(files: List<Outgoing>) {
        try { shareSheet(files.map { File(it.src) }) } catch (e: Exception) { toast("Gagal membagikan") }
    }

    private fun shareSheet(files: List<File>) {
        val uris = files.map { FileProvider.getUriForFile(act, "${act.packageName}.files", it) }
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        // Jenis yang tepat membuat WhatsApp mengirim foto/video sebagai media, bukan dokumen.
        val types = files.map { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.extension.lowercase()) ?: "*/*" }.distinct()
        val groups = types.map { it.substringBefore('/') }.distinct()
        i.type = types.singleOrNull() ?: groups.singleOrNull()?.let { "$it/*" } ?: "*/*"
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        act.startActivity(Intent.createChooser(i, tr("Bagikan")))
    }

    // ---------- aplikasi terpasang ----------

    var appsOpen by mutableStateOf(false)

    // ---------- Kirim File / Terima File ----------

    var beam by mutableStateOf<BeamReq?>(null)
    var pickOpen by mutableStateOf(false)

    /** Dari layar Pilih File: file/folder diperluas, aplikasi diekspor jadi APK/APKS, lalu radar Kirim File dibuka. */
    fun sendSelection(items: List<FItem>, apps: List<AppInfo>) = scope.launch {
        busy = "Menyiapkan"
        val files = withContext(Dispatchers.IO) {
            val dir = apkDir()
            Beam.expand(items) + apps.map { Apps.export(it, dir) }.map { Outgoing(it.path, it.name, it.length()) }
        }
        busy = null
        deliver(files)
    }

    fun receiveFiles() { beam = BeamReq(send = false) }

    /** Dalam sesi Kirim/Terima yang tersambung, file langsung dikirim lewat chat; selain itu radar Kirim File dibuka. */
    private fun deliver(files: List<Outgoing>) { when {
        files.isEmpty() -> toast("Tidak ada file yang bisa dikirim")
        Beam.state.value is BeamSt.Linked -> Beam.sendMore(act, files)
        else -> beam = BeamReq(true, files)
    } }

    /** APK hasil ekspor: folder baru tiap kiriman, karena kiriman sebelumnya mungkin masih berjalan dalam sesi. */
    private fun apkDir(): java.io.File {
        val root = java.io.File(act.cacheDir, "apk-beam")
        if (Beam.state.value !is BeamSt.Linked) root.deleteRecursively()
        return java.io.File(root, System.currentTimeMillis().toString()).apply { mkdirs() }
    }

    fun sendFiles(items: List<FItem>) = scope.launch {
        busy = "Menyiapkan"
        val files = withContext(Dispatchers.IO) { Beam.expand(items) }
        busy = null
        deliver(files)
    }

    fun sendApps(apps: List<AppInfo>) = scope.launch {
        busy = "Menyiapkan APK"
        val files = withContext(Dispatchers.IO) {
            val dir = apkDir()
            apps.map { Apps.export(it, dir) }.map { Outgoing(it.path, it.name, it.length()) }
        }
        busy = null
        deliver(files)
    }

    /** Kirim APK aplikasi terpasang lewat lembar Bagikan (Quick Share, Bluetooth, dll.). */
    fun shareApps(apps: List<AppInfo>) = scope.launch {
        busy = "Menyiapkan APK"
        try {
            val dir = java.io.File(act.cacheDir, "apk-share")
            val files = withContext(Dispatchers.IO) { dir.deleteRecursively(); apps.map { Apps.export(it, dir) } }
            val uris = files.map { FileProvider.getUriForFile(act, "${act.packageName}.files", it) }
            val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            i.type = if (apps.none { it.split }) "application/vnd.android.package-archive" else "*/*"
            i.clipData = android.content.ClipData.newUri(act.contentResolver, "APK", uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            act.startActivity(Intent.createChooser(i, tr("Kirim aplikasi")))
        } catch (e: Exception) { toast(e.message ?: "Gagal membagikan") }
        finally { busy = null }
    }

    /** Simpan APK ke Download/Vale Explorer/APK. */
    fun saveApps(apps: List<AppInfo>) = op("Menyimpan APK", after = { toast("Tersimpan di Download/Vale Explorer/APK") }) {
        val dir = java.io.File(Fs.home, "Download/Vale Explorer/APK")
        apps.forEach { Apps.export(it, dir) }
    }

    /** Pasang paket .apks/.xapk/.apkm (aplikasi split) yang diterima dari HP lain. */
    fun installSplit(f: FItem) {
        if (!Updater.canInstall(act)) { toast("Izinkan pemasangan dari Vale Explorer dulu"); openInstallSettings(); return }
        op("Memasang ${f.name}") { Apps.installSplits(act, Fs.readable(act, f)) }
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

    /** Operasi panjang: jalan di mesin tugas (bisa dikecilkan, dibatalkan, tetap jalan saat aplikasi ditinggal). */
    private fun task(
        kind: TaskKind, paths: List<String>, target: String?,
        measure: () -> Long = { Fs.totalBytes(paths) }, onDone: () -> Unit = {}, work: (FileTask) -> Unit,
    ) {
        Tasks.start(act, kind, paths.size, target, measure, work) { tk ->
            tabs.forEach { t -> t.path?.let { load(t, it, quiet = true) } }
            when (tk.status) {
                TaskStatus.DONE -> onDone()
                TaskStatus.FAILED -> toast(tk.error ?: "Gagal")
                else -> Unit
            }
        }
    }

    /** Pindah di volume yang sama cukup ganti nama (instan), jadi tidak perlu menghitung ukuran dulu. */
    private fun sameVolume(a: String, b: String): Boolean {
        val root = { p: String -> vols.map { it.path }.firstOrNull { p == it || p.startsWith("$it/") } ?: "/" }
        return root(a) == root(b)
    }

    fun paste(t: Tab) {
        val c = clip ?: return
        val dst = t.path?.takeUnless { Catalog.isCat(it) } ?: return
        val paths = c.items.map { it.path }
        clip = null
        val instant = c.move && paths.all { sameVolume(it, dst) }
        task(if (c.move) TaskKind.MOVE else TaskKind.COPY, paths, Fs.label(dst), measure = { if (instant) 0 else Fs.totalBytes(paths) }) { tk ->
            paths.forEach { Fs.transfer(it, dst, c.move, tk) }
        }
    }

    fun askDelete(t: Tab) {
        val items = t.selected.values.toList()
        if (items.isEmpty()) return
        val what = if (items.size == 1) "“${items[0].name}”" else "${items.size} item"
        dialog = Dlg.Confirm("Hapus permanen $what?", "Tindakan ini tidak bisa dibatalkan. File tidak masuk ke Sampah.", "Hapus") {
            t.selected.clear()
            deleteNow(items)
        }
    }

    private fun deleteNow(items: List<FItem>, after: () -> Unit = {}) {
        task(TaskKind.DELETE, items.map { it.path }, null, measure = { 0 }, onDone = after) { tk ->
            items.forEach { Fs.delete(it.path, tk); trashIndex.edit().remove(it.path).apply(); trashTime.edit().remove(it.path).apply() }
        }
    }

    /** Tombol hapus: pilih masuk Sampah (terhapus otomatis setelah 30 hari) atau hapus permanen. */
    fun askRemove(t: Tab) {
        if (inTrash(t)) return askDelete(t)
        val items = t.selected.values.toList()
        if (items.isEmpty()) return
        askRemoveItems(items, before = { t.selected.clear() })
    }

    /** Pilihan hapus untuk daftar file mana pun (dipakai juga oleh Analisis penyimpanan). */
    fun askRemoveItems(items: List<FItem>, before: () -> Unit = {}, after: () -> Unit = {}) {
        val what = if (items.size == 1) "“${items[0].name}”" else "${items.size} item"
        dialog = Dlg.Choice("Hapus $what?", listOf(
            Dlg.Opt("Pindahkan ke Sampah", "Masih bisa dipulihkan. Terhapus permanen otomatis setelah 30 hari") { before(); trashItems(items, after) },
            Dlg.Opt("Hapus permanen", "Langsung dihapus, tidak bisa dibatalkan", danger = true) { before(); deleteNow(items, after) },
        ))
    }

    /** Catatan Sampah ikut dibuang setelah isinya dihapus di luar alur biasa (mis. oleh Pembersih). */
    fun forgetTrash(paths: List<String>) {
        paths.forEach { trashIndex.edit().remove(it).apply(); trashTime.edit().remove(it).apply() }
    }

    /** Isi Sampah yang sudah lebih dari 30 hari dihapus permanen saat aplikasi dibuka. */
    private fun purgeTrash() = scope.launch(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val items = runCatching { Fs.list(Fs.trash).first }.getOrDefault(emptyList())
        items.forEach { f ->
            val at = trashTime.getLong(f.path, 0L)
            // Item lama tanpa catatan waktu mulai dihitung sekarang.
            if (at == 0L) trashTime.edit().putLong(f.path, now).apply()
            else if (now - at > TRASH_DAYS * 86_400_000L) {
                runCatching { Fs.delete(f.path) }
                trashIndex.edit().remove(f.path).apply(); trashTime.edit().remove(f.path).apply()
            }
        }
    }

    fun inTrash(t: Tab) = t.path == Fs.trash

    /** Pindah ke Sampah; lokasi asal dicatat supaya bisa dipulihkan. Di dalam Sampah, hapus berarti permanen. */
    fun trash(t: Tab) {
        if (inTrash(t)) return askDelete(t)
        val items = t.selected.values.toList()
        if (items.isEmpty()) return
        t.selected.clear()
        trashItems(items)
    }

    private fun trashItems(items: List<FItem>, after: () -> Unit = {}) {
        val paths = items.map { it.path }
        task(TaskKind.TRASH, paths, "Sampah", measure = { if (paths.all { sameVolume(it, Fs.trash) }) 0 else Fs.totalBytes(paths) }, onDone = after) { tk ->
            items.forEach { f ->
                val at = Fs.toTrash(f.path, tk)
                trashIndex.edit().putString(at, Fs.parent(f.path)).apply()
                trashTime.edit().putLong(at, System.currentTimeMillis()).apply()
            }
        }
    }

    fun restore(t: Tab) {
        val items = t.selected.values.toList()
        t.selected.clear()
        task(TaskKind.RESTORE, items.map { it.path }, "lokasi asal", measure = { 0 }) { tk ->
            items.forEach { f ->
                Fs.transfer(f.path, trashIndex.getString(f.path, null) ?: Fs.home, move = true, tk = tk)
                trashIndex.edit().remove(f.path).apply(); trashTime.edit().remove(f.path).apply()
            }
        }
    }

    fun askEmptyTrash() {
        dialog = Dlg.Confirm("Kosongkan Sampah?", "Semua isi Sampah dihapus permanen.", "Kosongkan") {
            task(TaskKind.DELETE, listOf(Fs.trash), null, measure = { 0 }) { tk -> Fs.delete(Fs.trash, tk); trashIndex.edit().clear().apply(); trashTime.edit().clear().apply() }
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
        val dir = t.path?.takeUnless { Catalog.isCat(it) } ?: return
        dialog = Dlg.Input(if (folder) "Folder baru" else "File baru", if (folder) "Folder baru" else "catatan.txt", "Buat", selectBase = !folder) { n ->
            op("Membuat $n") { if (folder) Fs.mkdir(dir, n) else Fs.newFile(dir, n) }
        }
    }

    fun zip(t: Tab) {
        val items = t.selected.values.toList()
        val dir = t.path?.takeUnless { Catalog.isCat(it) } ?: items.firstOrNull()?.path?.let(Fs::parent) ?: return
        val name = if (items.size == 1) items[0].name.substringBeforeLast('.').ifEmpty { items[0].name } else "Arsip"
        t.selected.clear()
        dialog = Dlg.Compress(items, dir, name)
    }

    fun unzip(t: Tab) {
        val f = t.selected.values.singleOrNull() ?: return
        t.selected.clear()
        extractArchive(f, newFolder = true)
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

    fun openInstallSettings() = settingsFor(
        listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${act.packageName}")),
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
        ),
    ) { Updater.canInstall(act) }

    fun openUrl(url: String) = runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }

    fun toast(m: String) = Toast.makeText(act, tr(m), Toast.LENGTH_SHORT).show()
}
