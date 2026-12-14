package com.vale.explorer

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.os.Build
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume

/** Satu file yang akan dikirim: [src] path atau content:// URI, [rel] jalur relatif di sisi penerima. */
data class Outgoing(val src: String, val rel: String, val size: Long)

/** Penerima yang terlihat di radar (sedang membuka Terima File). */
data class Peer(val addr: String, val name: String, val ssid: String, val pass: String, val band5: Boolean, val seen: Long)

sealed interface BeamSt {
    data object Idle : BeamSt
    data class Ready(val name: String, val band5: Boolean, val qr: String = "") : BeamSt
    data class Ask(val from: String, val count: Int, val bytes: Long) : BeamSt
    data class Connecting(val to: String) : BeamSt
    /** Tersambung: layar chat. [alive] false bila lawan sudah menutup sesi. */
    data class Linked(val peer: String, val host: String, val alive: Boolean = true) : BeamSt
    data class Failed(val msg: String) : BeamSt
}

/** File dalam gelembung chat: [path] sumber (kiriman sendiri) atau tujuan (diterima). */
data class ChatFile(val name: String, val size: Long, val path: String, val done: Long)

sealed interface ChatItem { val id: Long; val mine: Boolean }
data class ChatText(override val id: Long, override val mine: Boolean, val text: String) : ChatItem
data class ChatBatch(override val id: Long, override val mine: Boolean, val files: List<ChatFile>, val st: Int = RUNNING, val msg: String = "") : ChatItem {
    companion object { const val RUNNING = 0; const val DONE = 1; const val FAILED = 2; const val CANCELLED = 3 }
}

/** Kecepatan dan sisa kiriman yang sedang berjalan, untuk kartu di atas chat. */
data class Live(val done: Long, val total: Long, val speed: Double, val turbo: Boolean, val sending: Boolean)

/** Satu blok data: file ke-[file], mulai [off], sepanjang [len]. */
data class Block(val file: Int, val off: Long, val len: Int)

/**
 * Kirim File / Terima File lewat Wi-Fi Direct, tanpa internet dan tanpa router.
 * Penerima membuat grup Wi-Fi Direct (5 GHz bila didukung) dan mengumumkannya lewat penemuan layanan;
 * pengirim cukup mengetuk penerima di radar. Turbo: beberapa sambungan TCP paralel, blok 4 MB.
 */
@SuppressLint("MissingPermission", "NewApi") // izin diminta layar Kirim/Terima; API 29+ hanya dipakai setelah dicek
object Beam {
    const val PORT = 8988
    const val BLOCK = 4 shl 20
    private const val SVC = "_valeshare._tcp"
    private const val MAGIC = 0x56414C45 // "VALE"

    val state = MutableStateFlow<BeamSt>(BeamSt.Idle)
    val peers = MutableStateFlow<List<Peer>>(emptyList())
    val chat = MutableStateFlow<List<ChatItem>>(emptyList())
    val live = MutableStateFlow<Live?>(null)

    private var scope: CoroutineScope? = null
    private var mgr: WifiP2pManager? = null
    private var ch: WifiP2pManager.Channel? = null
    private var server: java.nio.channels.ServerSocketChannel? = null
    private var accept: CompletableDeferred<Boolean>? = null
    /** Saat transfer berjalan, penemuan dihentikan supaya Wi-Fi tidak berpindah kanal dan melambat. */
    @Volatile private var busy = false

    // ---------- kemampuan ----------

    fun hasWifiDirect(ctx: Context) = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)

    /** Turbo butuh Wi-Fi Direct 5 GHz yang bisa diatur aplikasi (Android 10+). */
    fun turboSupported(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 29 && hasWifiDirect(ctx) &&
            runCatching { ctx.applicationContext.getSystemService(WifiManager::class.java).is5GHzBandSupported }.getOrDefault(false)

    fun wifiOn(ctx: Context) = runCatching { ctx.applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled }.getOrDefault(false)

    /** Nama yang tampil di radar; nama perangkat tanpa huruf/angka (mis. ".......") diganti nama model. */
    fun deviceName(ctx: Context): String =
        runCatching { Settings.Global.getString(ctx.contentResolver, "device_name") }.getOrNull()
            ?.trim()?.takeIf { n -> n.any { it.isLetterOrDigit() } } ?: "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

    /** Isi kode QR penerima: cukup untuk langsung bergabung ke grup Wi-Fi Direct-nya tanpa penemuan otomatis. */
    fun qrText(name: String, ssid: String, pass: String, band5: Boolean): String =
        Uri.Builder().scheme("vale").authority("beam").appendQueryParameter("n", name).appendQueryParameter("s", ssid)
            .appendQueryParameter("p", pass).appendQueryParameter("b", if (band5) "5" else "2").build().toString()

    fun peerFromQr(text: String): Peer? = runCatching {
        val u = Uri.parse(text)
        if (u.scheme != "vale" || u.host != "beam") return null
        Peer("", u.getQueryParameter("n") ?: "Penerima", u.getQueryParameter("s")!!, u.getQueryParameter("p")!!, u.getQueryParameter("b") == "5", System.currentTimeMillis())
    }.getOrNull()

    /** Pecah semua file menjadi blok; file kosong tetap ikut lewat manifest. */
    fun plan(sizes: List<Long>, block: Int = BLOCK): List<Block> = sizes.flatMapIndexed { i, size ->
        (0L until size step block.toLong()).map { off -> Block(i, off, minOf(block.toLong(), size - off).toInt()) }
    }

    /** File dan isi folder (rekursif) menjadi daftar kiriman. */
    fun expand(items: List<FItem>): List<Outgoing> = items.flatMap { f ->
        val root = File(f.path)
        if (!root.isDirectory) listOfNotNull(Outgoing(f.path, f.name, root.length()).takeIf { root.canRead() })
        else root.walkTopDown().onFail { _, _ -> }.filter { it.isFile && it.canRead() }
            .map { Outgoing(it.path, f.name + "/" + it.relativeTo(root).invariantSeparatorsPath, it.length()) }.toList()
    }

    // ---------- Bluetooth LE (penemuan) ----------
    // Penerima menyiarkan kredensial grupnya lewat BLE; pengirim memindai terus sehingga radar berubah seketika.
    // Kata sandi grup juga sudah tersiar di TXT layanan Wi-Fi Direct, dan penerima tetap harus menekan Terima.

    private const val BLE_ID = 0xFFFF // ID pabrikan untuk pengujian/internal
    private val BLE_NAME by lazy { android.os.ParcelUuid.fromString("0000fe11-0000-1000-8000-00805f9b34fb") }
    private var adCb: android.bluetooth.le.AdvertiseCallback? = null
    private var scanCb: android.bluetooth.le.ScanCallback? = null
    private var heard = 0

    /** Keadaan Bluetooth yang tampil di layar, supaya jelas kenapa radar kosong. */
    val bleStatus = MutableStateFlow("")

    private fun blePermsOk(ctx: Context) = Build.VERSION.SDK_INT < 31 ||
        listOf(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_ADVERTISE)
            .all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun bt(ctx: Context): android.bluetooth.BluetoothAdapter? {
        val a = ctx.applicationContext.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
        return a?.takeIf { blePermsOk(ctx) && it.isEnabled }
    }

    fun bluetoothOn(ctx: Context) = runCatching { ctx.applicationContext.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.isEnabled == true }.getOrDefault(false)

    /** Masalah yang menghalangi BLE, atau null bila siap. Bluetooth yang dimatikan mengakhiri siaran/pemindaian, jadi keduanya dilupakan. */
    private fun bleProblem(ctx: Context): String? = when {
        !blePermsOk(ctx) -> "Izin Bluetooth belum diberi"
        !bluetoothOn(ctx) -> { adCb = null; scanCb = null; "Bluetooth mati" }
        else -> null
    }

    /** Isi siaran: "VL" + pita + 2 huruf kode SSID + kata sandi 12 huruf (muat dalam 31 bita). */
    fun bleCreds(ssid: String, pass: String, band5: Boolean): ByteArray? {
        val code = Regex("DIRECT-(..)-Vale").matchEntire(ssid)?.groupValues?.get(1) ?: return null
        return ("VL" + (if (band5) "5" else "2") + code + pass).toByteArray().takeIf { it.size <= 24 }
    }

    fun peerFromBle(creds: ByteArray, name: String?): Peer? {
        val s = String(creds)
        if (s.length < 6 || !s.startsWith("VL")) return null
        return Peer("", name?.takeIf { it.isNotBlank() } ?: "Penerima", "DIRECT-" + s.substring(3, 5) + "-Vale", s.substring(5), s[2] == '5', System.currentTimeMillis())
    }

    private fun advertise(ctx: Context, name: String, creds: ByteArray) {
        bleProblem(ctx)?.let { bleStatus.value = it; return }
        if (adCb != null) return
        val ad = runCatching { bt(ctx)?.bluetoothLeAdvertiser }.getOrNull()
            ?: run { bleStatus.value = "HP ini tidak bisa menyiarkan Bluetooth LE"; return }
        val set = android.bluetooth.le.AdvertiseSettings.Builder().setAdvertiseMode(android.bluetooth.le.AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(android.bluetooth.le.AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(false).build()
        val data = android.bluetooth.le.AdvertiseData.Builder().addManufacturerData(BLE_ID, creds).build()
        var nb = name.toByteArray(); var n = name.length
        while (nb.size > 25) { n--; nb = name.take(n).toByteArray() }
        val resp = android.bluetooth.le.AdvertiseData.Builder().addServiceData(BLE_NAME, nb).build()
        val cb = object : android.bluetooth.le.AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: android.bluetooth.le.AdvertiseSettings?) { bleStatus.value = "Siaran Bluetooth aktif" }
            override fun onStartFailure(errorCode: Int) {
                // Kode 3 = sudah berjalan; selain itu coba lagi di putaran berikutnya.
                if (errorCode == ADVERTISE_FAILED_ALREADY_STARTED) return
                if (adCb === this) adCb = null
                bleStatus.value = "Siaran Bluetooth gagal (kode $errorCode)"
            }
        }
        adCb = cb
        runCatching { ad.startAdvertising(set, data, resp, cb) }.onFailure { adCb = null; bleStatus.value = "Siaran Bluetooth gagal" }
    }

    private fun scanBle(ctx: Context) {
        if (Build.VERSION.SDK_INT < 29) { bleStatus.value = "Radar Bluetooth butuh Android 10 ke atas"; return } // sambung tanpa alamat
        bleProblem(ctx)?.let { bleStatus.value = it; return }
        if (scanCb != null) { bleStatus.value = if (heard == 0) "Memindai Bluetooth" else "Memindai Bluetooth · $heard sinyal Vale"; return }
        val sc = runCatching { bt(ctx)?.bluetoothLeScanner }.getOrNull() ?: run { bleStatus.value = "Pemindai Bluetooth tidak tersedia"; return }
        // Tanpa filter perangkat keras: sebagian chip salah menyaring data pabrikan, jadi penyaringan dilakukan di sini.
        val set = android.bluetooth.le.ScanSettings.Builder().setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        val cb = object : android.bluetooth.le.ScanCallback() {
            override fun onScanResult(callbackType: Int, r: android.bluetooth.le.ScanResult) {
                val rec = r.scanRecord ?: return
                val creds = rec.getManufacturerSpecificData(BLE_ID) ?: return
                val name = rec.getServiceData(BLE_NAME)?.let { String(it) }
                peerFromBle(creds, name)?.let { heard++; seen(it) }
            }
            override fun onScanFailed(errorCode: Int) {
                if (scanCb === this) scanCb = null
                bleStatus.value = "Pemindaian Bluetooth gagal (kode $errorCode)"
            }
        }
        scanCb = cb; heard = 0
        runCatching { sc.startScan(null, set, cb) }.onFailure { scanCb = null; bleStatus.value = "Pemindaian Bluetooth gagal" }
    }

    private fun stopBle(ctx: Context?) {
        val c = ctx ?: return
        adCb?.let { cb -> runCatching { bt(c)?.bluetoothLeAdvertiser?.stopAdvertising(cb) } }; adCb = null
        scanCb?.let { cb -> runCatching { bt(c)?.bluetoothLeScanner?.stopScan(cb) } }; scanCb = null
        bleStatus.value = ""
    }

    /** Folder tempat file yang diterima disimpan. */
    fun inbox() = File(Fs.home, "Download/Vale Explorer/Diterima").apply { mkdirs() }

    /** Catat penerima yang terlihat; daftar hanya diganti bila ada yang baru/berubah atau sudah >3 dtk, supaya tidak memicu gambar ulang terus. */
    private fun seen(p: Peer) {
        val old = peers.value.find { it.ssid == p.ssid }
        if (old != null && p.seen - old.seen < 3_000) return
        // Nama dari BLE bisa terpotong; simpan yang terpanjang dan alamat Wi-Fi Direct yang sudah diketahui.
        val merged = if (old == null) p else p.copy(addr = p.addr.ifEmpty { old.addr }, name = maxOf(p.name, old.name, compareBy { it.length }))
        peers.value = (peers.value.filter { it.ssid != p.ssid } + merged).sortedBy { it.name }
    }

    // ---------- Wi-Fi Direct ----------

    private var appCtx: Context? = null

    private fun init(ctx: Context): Boolean {
        appCtx = ctx.applicationContext
        if (mgr == null) {
            mgr = ctx.applicationContext.getSystemService(WifiP2pManager::class.java)
            ch = mgr?.initialize(ctx.applicationContext, Looper.getMainLooper(), null)
        }
        return mgr != null && ch != null
    }

    private suspend fun call(block: (WifiP2pManager.ActionListener) -> Unit): Boolean = suspendCancellableCoroutine { c ->
        block(object : WifiP2pManager.ActionListener {
            override fun onSuccess() { if (c.isActive) c.resume(true) }
            override fun onFailure(reason: Int) { if (c.isActive) c.resume(false) }
        })
    }

    private suspend fun groupInfo(): WifiP2pGroup? = suspendCancellableCoroutine { c -> mgr!!.requestGroupInfo(ch) { c.resume(it) } }
    private suspend fun connInfo(): WifiP2pInfo? = suspendCancellableCoroutine { c -> mgr!!.requestConnectionInfo(ch) { c.resume(it) } }

    private fun rand(n: Int) = (1..n).map { "abcdefghjkmnpqrstuvwxyz23456789".random() }.joinToString("")

    // ---------- penerima ----------

    fun startReceiving(ctx: Context) {
        stop()
        if (!init(ctx)) { state.value = BeamSt.Failed("Perangkat ini tidak mendukung Wi-Fi Direct"); return }
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { scope = it }
        sc.launch {
            val m = mgr!!; val c = ch!!
            call { m.removeGroup(c, it) }
            val name = deviceName(ctx)
            val net = "DIRECT-" + rand(2) + "-Vale"; val pass = rand(12)
            fun cfg(band: Int) = WifiP2pConfig.Builder().setNetworkName(net).setPassphrase(pass).setGroupOperatingBand(band).build()
            val band5 = turboSupported(ctx) && call { m.createGroup(c, cfg(WifiP2pConfig.GROUP_OWNER_BAND_5GHZ), it) }
            val ok = band5 || (Build.VERSION.SDK_INT >= 29 && call { m.createGroup(c, cfg(WifiP2pConfig.GROUP_OWNER_BAND_AUTO), it) }) || call { m.createGroup(c, it) }
            if (!ok) { state.value = BeamSt.Failed("Wi-Fi Direct tidak bisa dinyalakan. Pastikan Wi-Fi aktif."); return@launch }
            var g: WifiP2pGroup? = null
            repeat(20) { if (g == null) { delay(250); g = groupInfo() } }
            val grp = g ?: run { state.value = BeamSt.Failed("Wi-Fi Direct tidak bisa dinyalakan. Pastikan Wi-Fi aktif."); return@launch }
            val txt = mapOf("n" to name.take(40), "s" to grp.networkName, "p" to (grp.passphrase ?: ""), "b" to if (band5) "5" else "2")
            call { m.clearLocalServices(c, it) }
            call { m.addLocalService(c, WifiP2pDnsSdServiceInfo.newInstance("Vale", SVC, txt), it) }
            lastName = name; lastBand5 = band5
            lastQr = qrText(name, grp.networkName, grp.passphrase ?: "", band5)
            state.value = BeamSt.Ready(name, band5, lastQr)
            launch(Dispatchers.IO) { serve() }
            val creds = bleCreds(grp.networkName, grp.passphrase ?: "", band5)
            // Layanan hanya terlihat selama perangkat bisa ditemukan; penemuan berhenti sendiri setelah ~2 menit.
            // Siaran BLE dicoba ulang tiap putaran, jadi ikut menyala kalau Bluetooth baru dinyalakan.
            var tick = 0
            while (isActive) {
                if (busy) { delay(1_000); continue }
                if (tick % 10 == 0) call { m.discoverPeers(c, it) }
                if (creds != null) advertise(ctx, name, creds) else bleStatus.value = "Siaran Bluetooth tidak tersedia di HP ini"
                tick++; delay(2_000)
            }
        }
    }

    fun answer(ok: Boolean) { accept?.complete(ok) }

    // ---------- sesi (setelah tersambung) ----------

    /** Satu kiriman (beberapa file) yang sedang berjalan, di sisi mana pun. */
    private class Xfer(val id: Long, val mine: Boolean, val sizes: List<Long>) {
        val total = sizes.sum()
        val perFile = java.util.concurrent.atomic.AtomicLongArray(sizes.size)
        val done = AtomicLong()
        val sockets = ConcurrentLinkedQueue<java.io.Closeable>()
        val finished = CompletableDeferred<Unit>()
        @Volatile var cancelled = false
        var chans: List<FileChannel> = emptyList()
        var dests: List<File> = emptyList()
        fun add(file: Int, n: Long) { perFile.addAndGet(file, n); if (done.addAndGet(n) >= total) finished.complete(Unit) }
    }

    private val xfers = java.util.concurrent.ConcurrentHashMap<Long, Xfer>()
    private val sendLock = kotlinx.coroutines.sync.Mutex()
    private var linkTurbo = false
    private var wifiLock: WifiManager.WifiLock? = null

    private fun chatEdit(f: (List<ChatItem>) -> List<ChatItem>) = chat.update(f)
    private fun batchEdit(id: Long, f: (ChatBatch) -> ChatBatch) = chatEdit { l -> l.map { if (it is ChatBatch && it.id == id) f(it) else it } }

    /** Masuk ke layar chat: penemuan dihentikan (Wi-Fi tidak berpindah kanal) dan Wi-Fi dijaga tetap kencang. */
    private fun link(peer: String, host: String, turbo: Boolean) {
        busy = true; stopBle(appCtx); linkTurbo = turbo
        mgr?.let { m -> ch?.let { c -> m.stopPeerDiscovery(c, null) } }
        runCatching {
            val wm = appCtx!!.getSystemService(WifiManager::class.java)
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifiLock = wm.createWifiLock(mode, "vale:beam").apply { setReferenceCounted(false); acquire() }
        }
        state.value = BeamSt.Linked(peer, host)
        scope?.launch { watch() }
    }

    /** Statistik tiap 250 ms dan pemantau sambungan: dua kali berturut-turut tanpa grup berarti lawan sudah pergi. */
    private suspend fun watch() {
        var last = 0L; var t = System.currentTimeMillis(); var speed = 0.0; var miss = 0; var tick = 0
        while (true) {
            delay(250)
            val act = xfers.values.toList()
            var moved = false
            if (act.isEmpty()) { live.value = null; speed = 0.0; last = 0 }
            else {
                val now = System.currentTimeMillis(); val d = act.sumOf { it.done.get() }
                if (d > last) moved = true
                val inst = (d - last).coerceAtLeast(0) * 1000.0 / (now - t).coerceAtLeast(1)
                speed = if (speed == 0.0) inst else speed * 0.7 + inst * 0.3
                last = d; t = now
                live.value = Live(d, act.sumOf { it.total }, speed, linkTurbo, act.any { it.mine })
                act.forEach { x -> batchEdit(x.id) { b -> b.copy(files = b.files.mapIndexed { i, f -> f.copy(done = x.perFile.get(i)) }) } }
            }
            if (++tick % 12 == 0) {
                val alive = if (isOwner) groupInfo()?.clientList?.isNotEmpty() == true else connInfo()?.groupFormed == true
                // Data yang masih mengalir berarti sambungan hidup walau info grup sesaat kosong.
                miss = if (alive || moved) 0 else miss + 1
                if (miss >= 2) { (state.value as? BeamSt.Linked)?.let { l -> state.value = l.copy(alive = false) }; abortAll("Sambungan terputus"); return }
            }
        }
    }

    private var isOwner = false

    private fun abort(x: Xfer, why: String, cancelled: Boolean) {
        if (xfers.remove(x.id) == null) return
        x.cancelled = cancelled
        x.sockets.forEach { runCatching { it.close() } }
        x.finished.completeExceptionally(java.util.concurrent.CancellationException(why))
        batchEdit(x.id) { it.copy(st = if (cancelled) ChatBatch.CANCELLED else ChatBatch.FAILED, msg = why) }
    }

    private fun abortAll(why: String) = xfers.values.toList().forEach { abort(it, why, false) }

    /** Batalkan semua kiriman yang berjalan di kedua sisi; sesi tetap tersambung. */
    fun cancel() {
        val ids = xfers.values.map { it.id }
        xfers.values.toList().forEach { abort(it, "Dibatalkan", true) }
        val host = (state.value as? BeamSt.Linked)?.host ?: return
        scope?.launch(Dispatchers.IO) { ids.forEach { id -> runCatching { oneShot(host, 4, JSONObject().put("id", id)) } } }
    }

    fun say(text: String) {
        val l = state.value as? BeamSt.Linked ?: return
        chatEdit { it + ChatText(System.nanoTime(), true, text) }
        scope?.launch(Dispatchers.IO) { runCatching { oneShot(l.host, 3, JSONObject().put("text", text)) } }
    }

    private fun oneShot(host: String, type: Int, js: JSONObject) {
        java.nio.channels.SocketChannel.open().use { sc ->
            sc.socket().connect(InetSocketAddress(host, PORT), 4_000)
            val b = js.toString().toByteArray()
            val out = DataOutputStream(BufferedOutputStream(java.nio.channels.Channels.newOutputStream(sc)))
            out.writeInt(MAGIC); out.writeByte(type); out.writeInt(b.size); out.write(b); out.flush()
        }
    }

    // ---------- server (kedua sisi) ----------

    private fun serve() {
        if (server != null) return
        val ss = java.nio.channels.ServerSocketChannel.open().apply {
            socket().reuseAddress = true; socket().receiveBufferSize = 8 shl 20; bind(InetSocketAddress(PORT))
        }
        server = ss
        while (ss.isOpen) {
            val s = runCatching { ss.accept() }.getOrNull() ?: break
            scope?.launch(Dispatchers.IO) { runCatching { handle(s) }; runCatching { s.close() } } ?: s.close()
        }
    }

    private fun readFully(sc: java.nio.channels.ReadableByteChannel, b: ByteBuffer): ByteBuffer {
        while (b.hasRemaining()) if (sc.read(b) < 0) throw java.io.EOFException()
        return b.flip() as ByteBuffer
    }

    private suspend fun handle(s: java.nio.channels.SocketChannel) {
        s.socket().receiveBufferSize = 8 shl 20
        val h = readFully(s, ByteBuffer.allocate(5))
        if (h.getInt() != MAGIC) return
        val type = h.get().toInt()
        if (type == 2) return data(s)
        val inp = DataInputStream(java.nio.channels.Channels.newInputStream(s))
        val js = JSONObject(String(ByteArray(inp.readInt()).also { inp.readFully(it) }))
        when (type) {
            1 -> control(s, inp, js)
            3 -> if (state.value is BeamSt.Linked) chatEdit { it + ChatText(System.nanoTime(), false, js.optString("text")) }
            4 -> xfers[js.optLong("id")]?.let { abort(it, "Dibatalkan", true) }
        }
    }

    private suspend fun control(s: java.nio.channels.SocketChannel, inp: DataInputStream, js: JSONObject) {
        val out = DataOutputStream(java.nio.channels.Channels.newOutputStream(s))
        val from = js.optString("from", "Perangkat")
        val id = js.optLong("id", System.nanoTime())
        val arr = js.getJSONArray("files")
        val files = (0 until arr.length()).map { arr.getJSONObject(it).let { o -> o.getString("n") to o.getLong("s") } }
        val ip = (s.socket().inetAddress?.hostAddress ?: "")
        val linked = state.value as? BeamSt.Linked
        // Kiriman pertama perlu persetujuan; berikutnya dari HP yang sama langsung diterima, seperti chat.
        // HP lain yang mencoba masuk saat sesi berjalan ditolak tanpa mengganggu chat.
        val yes = if (linked != null) linked.alive && linked.host == ip else {
            val ok = CompletableDeferred<Boolean>().also { accept = it }
            state.value = BeamSt.Ask(from, files.size, files.sumOf { it.second })
            (withTimeoutOrNull(90_000) { ok.await() } ?: false).also { y ->
                if (y) { isOwner = true; withContext(Dispatchers.Main) { link(from, ip, js.optBoolean("turbo")) } }
                else state.value = BeamSt.Ready(lastName, lastBand5, lastQr)
            }
        }
        out.writeBoolean(yes); out.flush()
        if (!yes) return
        val x = Xfer(id, false, files.map { it.second })
        x.dests = files.map { (rel, _) -> unique(destFor(inbox(), rel)).also { it.parentFile?.mkdirs() } }
        x.chans = x.dests.zip(files).map { (f, p) -> RandomAccessFile(f, "rw").apply { setLength(p.second) }.channel }
        x.sockets += s
        xfers[id] = x
        chatEdit { it + ChatBatch(id, false, files.mapIndexed { i, (rel, size) -> ChatFile(rel.substringAfterLast('/'), size, x.dests[i].path, 0) }) }
        if (x.total == 0L) x.finished.complete(Unit)
        val ok = runCatching { x.finished.await() }.isSuccess
        x.chans.forEach { runCatching { if (ok) it.force(false); it.close() } }
        if (!ok) { x.dests.forEach { it.delete() }; return }
        xfers.remove(id)
        batchEdit(id) { b -> b.copy(st = ChatBatch.DONE, files = b.files.map { f -> f.copy(done = f.size) }) }
        runCatching { out.writeBoolean(true); out.flush() }
    }

    private var lastName = ""
    private var lastBand5 = false
    private var lastQr = ""

    /** Data mentah langsung dari soket ke file, potongan 4 MB (tulis besar jauh lebih cepat di penyimpanan Android). */
    private fun data(s: java.nio.channels.SocketChannel) {
        val x = xfers[readFully(s, ByteBuffer.allocate(8)).getLong()] ?: return
        x.sockets += s
        val buf = ByteBuffer.allocateDirect(4 shl 20)
        val head = ByteBuffer.allocate(16)
        try {
            while (true) {
                head.clear(); readFully(s, head)
                val idx = head.getInt()
                if (idx < 0) break
                var off = head.getLong(); var left = head.getInt()
                val chn = x.chans[idx]
                while (left > 0) {
                    buf.clear().limit(minOf(buf.capacity(), left))
                    readFully(s, buf)
                    val n = buf.remaining()
                    while (buf.hasRemaining()) off += chn.write(buf, off)
                    left -= n; x.add(idx, n.toLong())
                }
            }
        } catch (e: Exception) { if (!x.cancelled && xfers.containsKey(x.id)) abort(x, "Kiriman terputus", false) }
    }

    private fun safe(rel: String) = rel.split('/').filter { it.isNotBlank() && it != "." && it != ".." }.joinToString("/").ifEmpty { "file" }

    /** File tunggal masuk ke folder sesuai jenisnya; isi folder yang dikirim tetap utuh di "Folder". */
    fun destFor(base: File, rel: String): File {
        val clean = safe(rel)
        return if ('/' in clean) File(base, "Folder/$clean") else File(base, typeFolder(clean.substringAfterLast('.', "").lowercase()) + "/" + clean)
    }

    fun typeFolder(ext: String) = when (ext) {
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "avif", "dng", "raw", "cr2", "cr3", "nef", "arw", "raf", "orf", "rw2" -> "Foto"
        "mp4", "mkv", "webm", "avi", "mov", "3gp", "3g2", "m4v", "ts", "flv", "f4v", "mpg", "mpeg", "m2v", "vob", "m2ts", "mts", "ogv", "wmv" -> "Video"
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "amr", "wma", "mid", "midi" -> "Musik"
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "txt", "csv", "epub", "md" -> "Dokumen"
        "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "lz4" -> "Arsip"
        "apk", "apks", "xapk", "apkm" -> "Aplikasi"
        else -> "Lainnya"
    }

    private fun unique(f: File): File {
        if (!f.exists()) return f
        val base = f.nameWithoutExtension; val ext = f.extension.let { if (it.isEmpty()) "" else ".$it" }
        var i = 1
        while (true) { val c = File(f.parentFile, "$base ($i)$ext"); if (!c.exists()) return c; i++ }
    }

    // ---------- pengirim ----------

    fun startScanning(ctx: Context) {
        stop()
        if (!init(ctx)) { state.value = BeamSt.Failed("Perangkat ini tidak mendukung Wi-Fi Direct"); return }
        val m = mgr!!; val c = ch!!
        m.setDnsSdResponseListeners(c, { _, _, _ -> }) { domain, txt, dev ->
            if (!domain.contains(SVC)) return@setDnsSdResponseListeners
            val ssid = txt["s"] ?: return@setDnsSdResponseListeners
            seen(Peer(dev.deviceAddress, txt["n"] ?: dev.deviceName, ssid, txt["p"] ?: "", txt["b"] == "5", System.currentTimeMillis()))
        }
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { scope = it }
        sc.launch {
            call { m.clearServiceRequests(c, it) }
            call { m.addServiceRequest(c, WifiP2pDnsSdServiceRequest.newInstance(), it) }
            var tick = 0
            while (isActive) {
                if (busy) { delay(1_000); continue }
                scanBle(ctx)
                // Banyak HP hanya menjawab pencarian layanan selama pemindaian perangkat sedang berjalan.
                when (tick % 5) {
                    0 -> call { m.discoverPeers(c, it) }
                    1 -> call { m.discoverServices(c, it) }
                }
                tick++; delay(2_000)
                // BLE memperbarui tiap beberapa detik; penerima yang menutup Terima File cepat hilang dari radar.
                val now = System.currentTimeMillis()
                val keep = peers.value.filter { now - it.seen < (if (scanCb != null) 20_000 else 45_000) }
                if (keep.size != peers.value.size) peers.value = keep
            }
        }
    }

    fun send(ctx: Context, peer: Peer, files: List<Outgoing>, turbo: Boolean) {
        val sc = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main).also { scope = it }
        sc.launch {
            state.value = BeamSt.Connecting(peer.name)
            val m = mgr!!; val c = ch!!
            busy = true; stopBle(appCtx)
            call { m.stopPeerDiscovery(c, it) }
            val cfg = if (Build.VERSION.SDK_INT >= 29) WifiP2pConfig.Builder().setNetworkName(peer.ssid).setPassphrase(peer.pass)
                .setGroupOperatingBand(if (peer.band5) WifiP2pConfig.GROUP_OWNER_BAND_5GHZ else WifiP2pConfig.GROUP_OWNER_BAND_AUTO).build()
                else WifiP2pConfig().apply { deviceAddress = peer.addr }
            if (Build.VERSION.SDK_INT < 29 && peer.addr.isEmpty()) return@launch fail(IllegalStateException("Sambung lewat QR butuh Android 10 ke atas"))
            if (!call { m.connect(c, cfg, it) }) return@launch fail(IllegalStateException("Gagal menyambung ke ${peer.name}"))
            var host: String? = null
            repeat(60) { if (host == null) { delay(500); connInfo()?.takeIf { it.groupFormed }?.groupOwnerAddress?.hostAddress?.let { host = it } } }
            val h = host ?: return@launch fail(IllegalStateException("Penerima tidak menjawab. Dekatkan kedua HP lalu coba lagi."))
            // Kiriman pertama menunggu penerima menekan Terima; setelah itu layar berubah jadi chat.
            val first = runCatching { withContext(Dispatchers.IO) { offer(ctx, h, files, turbo) } }
            first.exceptionOrNull()?.let { return@launch fail(it) }
            isOwner = false
            link(peer.name, h, turbo)
            launch(Dispatchers.IO) { serve() }
            launch { sendBatch(ctx, files, first.getOrThrow()) }
        }
    }

    /** Kirim file lagi dalam sesi yang sudah tersambung (tombol di samping kolom chat). */
    fun sendMore(ctx: Context, files: List<Outgoing>) {
        val l = state.value as? BeamSt.Linked ?: return
        if (!l.alive || files.isEmpty()) return
        scope?.launch {
            val ctl = runCatching { withContext(Dispatchers.IO) { offer(ctx, l.host, files, linkTurbo) } }
            ctl.fold({ sendBatch(ctx, files, it) }, { e -> chatEdit { it + ChatBatch(System.nanoTime(), true, files.map { f -> ChatFile(f.rel.substringAfterLast('/'), f.size, f.src, 0) }, ChatBatch.FAILED, e.message ?: "Gagal") } })
        }
    }

    /** Kontrol yang sudah disetujui penerima: soket, id kiriman. */
    private class Offer(val ch: java.nio.channels.SocketChannel, val inp: DataInputStream, val id: Long, val host: String)

    private fun connect(h: String): java.nio.channels.SocketChannel {
        var last: Exception? = null
        repeat(20) {
            try {
                return java.nio.channels.SocketChannel.open().apply {
                    socket().sendBufferSize = 8 shl 20; socket().tcpNoDelay = true; socket().connect(InetSocketAddress(h, PORT), 5_000)
                }
            } catch (e: Exception) { last = e; Thread.sleep(400) }
        }
        throw last ?: IllegalStateException("Gagal menyambung")
    }

    private fun offer(ctx: Context, h: String, files: List<Outgoing>, turbo: Boolean): Offer {
        val ctl = connect(h)
        val id = System.nanoTime()
        val out = DataOutputStream(BufferedOutputStream(java.nio.channels.Channels.newOutputStream(ctl)))
        val inp = DataInputStream(java.nio.channels.Channels.newInputStream(ctl))
        val js = JSONObject().put("from", deviceName(ctx)).put("turbo", turbo).put("id", id)
            .put("files", JSONArray().apply { files.forEach { put(JSONObject().put("n", it.rel).put("s", it.size)) } })
            .toString().toByteArray()
        out.writeInt(MAGIC); out.writeByte(1); out.writeInt(js.size); out.write(js); out.flush()
        ctl.socket().soTimeout = 100_000
        if (!inp.readBoolean()) { ctl.close(); throw IllegalStateException("Penerima menolak kiriman") }
        return Offer(ctl, inp, id, h)
    }

    /** Satu kiriman: beberapa soket paralel, tiap blok dikirim langsung dari file ke soket (tanpa salin ke memori aplikasi). */
    private suspend fun sendBatch(ctx: Context, files: List<Outgoing>, o: Offer) = sendLock.withLock {
        val x = Xfer(o.id, true, files.map { it.size })
        x.sockets += o.ch
        xfers[x.id] = x
        chatEdit { it + ChatBatch(x.id, true, files.map { f -> ChatFile(f.rel.substringAfterLast('/'), f.size, f.src, 0) }) }
        val queue = ConcurrentLinkedQueue(plan(x.sizes))
        val streams = if (linkTurbo) 6 else 1
        try {
            coroutineScope {
                repeat(streams) {
                    launch(Dispatchers.IO) {
                        val s = connect(o.host).also { x.sockets += it }
                        s.socket().soTimeout = 0
                        writeAll(s, ByteBuffer.allocate(13).putInt(MAGIC).put(2).putLong(x.id).flip() as ByteBuffer)
                        val head = ByteBuffer.allocate(16)
                        var open: Pair<Int, java.io.FileInputStream>? = null
                        try {
                            while (true) {
                                val b = queue.poll() ?: break
                                if (x.cancelled || !xfers.containsKey(x.id)) break
                                head.clear(); head.putInt(b.file).putLong(b.off).putInt(b.len).flip(); writeAll(s, head)
                                // File tetap terbuka selama blok berikutnya dari file yang sama.
                                val src = open?.takeIf { it.first == b.file }?.second
                                    ?: source(ctx, files[b.file].src).also { open?.second?.close(); open = b.file to it }
                                val fc = src.channel
                                var pos = b.off; var left = b.len.toLong()
                                while (left > 0) {
                                    val n = fc.transferTo(pos, left, s)
                                    if (n <= 0) { if (pos >= fc.size()) throw java.io.EOFException(files[b.file].rel); continue }
                                    pos += n; left -= n; x.add(b.file, n)
                                }
                            }
                            writeAll(s, ByteBuffer.allocate(4).putInt(-1).flip() as ByteBuffer)
                        } finally { open?.second?.close() }
                        s.shutdownOutput()
                        runCatching { s.read(ByteBuffer.allocate(1)) }
                        s.close()
                    }
                }
            }
            o.ch.socket().soTimeout = 120_000
            if (!o.inp.readBoolean()) throw IllegalStateException("Penerima gagal menyimpan")
            xfers.remove(x.id)
            batchEdit(x.id) { b -> b.copy(st = ChatBatch.DONE, files = b.files.map { f -> f.copy(done = f.size) }) }
        } catch (e: Exception) {
            if (xfers.containsKey(x.id)) abort(x, if (x.cancelled) "Dibatalkan" else "Kiriman terputus", x.cancelled)
        } finally { runCatching { o.ch.close() } }
    }

    private fun writeAll(s: java.nio.channels.SocketChannel, b: ByteBuffer) { while (b.hasRemaining()) s.write(b) }

    /** Sumber baca yang bisa diloncat ke offset: file biasa atau dokumen dari pemilih file. */
    private fun source(ctx: Context, src: String): java.io.FileInputStream =
        // AutoCloseInputStream memegang ParcelFileDescriptor; tanpa itu GC bisa menutup fd di tengah kiriman.
        if (src.startsWith("content://")) android.os.ParcelFileDescriptor.AutoCloseInputStream(ctx.contentResolver.openFileDescriptor(Uri.parse(src), "r")!!)
        else java.io.FileInputStream(src)

    private fun fail(e: Throwable) {
        state.value = BeamSt.Failed(e.message?.takeIf { it.isNotBlank() } ?: "Pengiriman terputus")
    }

    /** Hentikan semuanya: server, penemuan, grup Wi-Fi Direct, sesi chat. */
    fun stop() {
        busy = false; stopBle(appCtx)
        accept?.complete(false); accept = null
        xfers.values.toList().forEach { x -> x.sockets.forEach { runCatching { it.close() } }; x.chans.forEach { runCatching { it.close() } } }
        xfers.clear()
        runCatching { wifiLock?.release() }; wifiLock = null
        runCatching { server?.close() }; server = null
        scope?.cancel(); scope = null
        val m = mgr; val c = ch
        if (m != null && c != null) {
            m.stopPeerDiscovery(c, null)
            m.clearServiceRequests(c, null)
            m.clearLocalServices(c, null)
            m.removeGroup(c, null)
        }
        peers.value = emptyList()
        chat.value = emptyList(); live.value = null; isOwner = false
        state.value = BeamSt.Idle
    }
}
