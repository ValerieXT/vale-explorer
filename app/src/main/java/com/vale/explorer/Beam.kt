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
import kotlinx.coroutines.flow.MutableStateFlow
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
    data class Moving(val send: Boolean, val peer: String, val done: Long, val total: Long, val speed: Double, val file: String, val turbo: Boolean) : BeamSt
    data class Finished(val send: Boolean, val total: Long, val ms: Long, val count: Int) : BeamSt
    data class Failed(val msg: String) : BeamSt
}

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

    private var scope: CoroutineScope? = null
    private var mgr: WifiP2pManager? = null
    private var ch: WifiP2pManager.Channel? = null
    private var server: ServerSocket? = null
    private var accept: CompletableDeferred<Boolean>? = null
    @Volatile private var session: Session? = null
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

    private fun serve() {
        val ss = ServerSocket().apply { reuseAddress = true; receiveBufferSize = 4 shl 20; bind(InetSocketAddress(PORT)) }
        server = ss
        while (!ss.isClosed) {
            val s = runCatching { ss.accept() }.getOrNull() ?: break
            scope?.launch(Dispatchers.IO) { runCatching { handle(s) }.onFailure { e -> if (session != null) fail(e) }; runCatching { s.close() } }
        }
    }

    private class Session(val channels: List<FileChannel>, val total: Long, val count: Int) {
        val done = AtomicLong()
        val finished = CompletableDeferred<Unit>()
    }

    private suspend fun handle(s: Socket) {
        s.receiveBufferSize = 4 shl 20
        val inp = DataInputStream(BufferedInputStream(s.getInputStream(), 1 shl 20))
        if (inp.readInt() != MAGIC) return
        when (inp.readByte().toInt()) {
            1 -> control(s, inp)
            2 -> data(inp)
        }
    }

    private suspend fun control(s: Socket, inp: DataInputStream) {
        val out = DataOutputStream(s.getOutputStream())
        val js = JSONObject(String(ByteArray(inp.readInt()).also { inp.readFully(it) }))
        val from = js.optString("from", "Perangkat")
        val arr = js.getJSONArray("files")
        val files = (0 until arr.length()).map { arr.getJSONObject(it).let { o -> o.getString("n") to o.getLong("s") } }
        val total = files.sumOf { it.second }
        val ok = CompletableDeferred<Boolean>().also { accept = it }
        state.value = BeamSt.Ask(from, files.size, total)
        val yes = withTimeoutOrNull(90_000) { ok.await() } ?: false
        out.writeBoolean(yes); out.flush()
        if (!yes) { state.value = BeamSt.Ready(lastName, lastBand5, lastQr); return }
        busy = true; stopBle(appCtx)
        val base = inbox()
        val dests = files.map { (rel, size) -> unique(File(base, safe(rel))).also { it.parentFile?.mkdirs() } to size }
        val chans = dests.map { (f, size) -> RandomAccessFile(f, "rw").apply { setLength(size) }.channel }
        val sess = Session(chans, total, files.size)
        session = sess
        val t0 = System.currentTimeMillis()
        val ticker = scope?.launch { progress(false, from, sess.done, total, { "${sess.count} file" }, js.optBoolean("turbo")) }
        if (total == 0L) sess.finished.complete(Unit)
        sess.finished.await()
        ticker?.cancel()
        chans.forEach { runCatching { it.force(false); it.close() } }
        session = null
        out.writeBoolean(true); out.flush()
        state.value = BeamSt.Finished(false, total, System.currentTimeMillis() - t0, files.size)
        busy = false
    }

    private var lastName = ""
    private var lastBand5 = false
    private var lastQr = ""

    /** Setelah selesai menerima, kembali siap menerima lagi. */
    fun readyAgain() { state.value = BeamSt.Ready(lastName, lastBand5, lastQr) }

    private fun data(inp: DataInputStream) {
        val sess = session ?: return
        val buf = ByteArray(1 shl 20)
        while (true) {
            val idx = inp.readInt()
            if (idx < 0) break
            var off = inp.readLong()
            var left = inp.readInt()
            val chn = sess.channels[idx]
            while (left > 0) {
                val n = inp.read(buf, 0, minOf(buf.size, left))
                if (n < 0) throw java.io.EOFException()
                val bb = ByteBuffer.wrap(buf, 0, n)
                while (bb.hasRemaining()) off += chn.write(bb, off)
                left -= n
                if (sess.done.addAndGet(n.toLong()) >= sess.total) sess.finished.complete(Unit)
            }
        }
    }

    private fun safe(rel: String) = rel.split('/').filter { it.isNotBlank() && it != "." && it != ".." }.joinToString("/").ifEmpty { "file" }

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
            try {
                withContext(Dispatchers.IO) { transfer(ctx, h, peer, files, turbo) }
            } catch (e: Exception) { fail(e) }
            finally { call { m.removeGroup(c, it) } }
        }
    }

    private fun open(h: String): Socket {
        var last: Exception? = null
        repeat(20) {
            try {
                return Socket().apply { sendBufferSize = 4 shl 20; connect(InetSocketAddress(h, PORT), 5_000) }
            } catch (e: Exception) { last = e; Thread.sleep(400) }
        }
        throw last ?: IllegalStateException("Gagal menyambung")
    }

    private suspend fun transfer(ctx: Context, h: String, peer: Peer, files: List<Outgoing>, turbo: Boolean) {
        val ctl = open(h)
        val out = DataOutputStream(BufferedOutputStream(ctl.getOutputStream()))
        val inp = DataInputStream(ctl.getInputStream())
        val js = JSONObject().put("from", deviceName(ctx)).put("turbo", turbo)
            .put("files", JSONArray().apply { files.forEach { put(JSONObject().put("n", it.rel).put("s", it.size)) } })
            .toString().toByteArray()
        out.writeInt(MAGIC); out.writeByte(1); out.writeInt(js.size); out.write(js); out.flush()
        state.value = BeamSt.Connecting(peer.name)
        ctl.soTimeout = 100_000
        if (!inp.readBoolean()) throw IllegalStateException("${peer.name} menolak kiriman")
        val total = files.sumOf { it.size }
        val sent = AtomicLong()
        val queue = ConcurrentLinkedQueue(plan(files.map { it.size }))
        val current = java.util.concurrent.atomic.AtomicReference(files.firstOrNull()?.rel?.substringAfterLast('/') ?: "")
        val t0 = System.currentTimeMillis()
        val sc = scope!!
        val ticker = sc.launch { progress(true, peer.name, sent, total, { current.get() }, turbo) }
        val streams = if (turbo) 4 else 1
        val workers = (1..streams).map {
            sc.launch(Dispatchers.IO) {
                val s = open(h)
                val o = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 1 shl 20))
                o.writeInt(MAGIC); o.writeByte(2)
                val buf = ByteArray(1 shl 20)
                while (true) {
                    val b = queue.poll() ?: break
                    val f = files[b.file]
                    current.set(f.rel.substringAfterLast('/'))
                    o.writeInt(b.file); o.writeLong(b.off); o.writeInt(b.len)
                    source(ctx, f.src).use { r ->
                        r.channel.position(b.off)
                        var left = b.len
                        while (left > 0) {
                            val n = r.read(buf, 0, minOf(buf.size, left))
                            if (n < 0) throw java.io.EOFException(f.rel)
                            o.write(buf, 0, n); left -= n; sent.addAndGet(n.toLong())
                        }
                    }
                }
                o.writeInt(-1); o.flush()
                s.shutdownOutput()
                runCatching { s.getInputStream().read() }
                s.close()
            }
        }
        workers.forEach { it.join() }
        if (workers.any { it.isCancelled }) throw IllegalStateException("Pengiriman terputus")
        ctl.soTimeout = 120_000
        inp.readBoolean() // penerima selesai menulis semua file
        ticker.cancel()
        ctl.close()
        state.value = BeamSt.Finished(true, total, System.currentTimeMillis() - t0, files.size)
    }

    /** Sumber baca yang bisa diloncat ke offset: file biasa atau dokumen dari pemilih file. */
    private fun source(ctx: Context, src: String): java.io.FileInputStream =
        if (src.startsWith("content://")) java.io.FileInputStream(ctx.contentResolver.openFileDescriptor(Uri.parse(src), "r")!!.fileDescriptor)
        else java.io.FileInputStream(src)

    private suspend fun progress(send: Boolean, peer: String, done: AtomicLong, total: Long, file: () -> String, turbo: Boolean) {
        var last = done.get(); var t = System.currentTimeMillis(); var speed = 0.0
        while (true) {
            delay(200)
            val now = System.currentTimeMillis(); val d = done.get()
            val inst = (d - last) * 1000.0 / (now - t).coerceAtLeast(1)
            speed = if (speed == 0.0) inst else speed * 0.7 + inst * 0.3
            last = d; t = now
            state.value = BeamSt.Moving(send, peer, d, total, speed, file(), turbo)
        }
    }

    private fun fail(e: Throwable) {
        state.value = BeamSt.Failed(e.message?.takeIf { it.isNotBlank() } ?: "Pengiriman terputus")
    }

    /** Hentikan semuanya: server, penemuan, grup Wi-Fi Direct. */
    fun stop() {
        busy = false; stopBle(appCtx)
        accept?.complete(false); accept = null
        session?.channels?.forEach { runCatching { it.close() } }; session = null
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
        state.value = BeamSt.Idle
    }
}
