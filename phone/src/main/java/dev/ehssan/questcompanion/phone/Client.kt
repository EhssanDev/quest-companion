package dev.ehssan.questcompanion.phone

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Base64
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue

/** The phone's connection to one headset. */
object Client {
    @Volatile var status = 0 // 0 off, 1 connecting, 2 connected
    @Volatile var deviceName = ""
    var onStatus: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val q = LinkedBlockingQueue<String>()
    private var sock: Socket? = null
    private var gen = 0

    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    fun sendType(text: String) {
        if (status == 2 && text.isNotEmpty()) q.offer("TYPE " + b64(text))
    }

    fun sendBackspace() {
        if (status == 2) q.offer("BKSP")
    }

    fun sendEnter() {
        if (status == 2) q.offer("ENTER")
    }

    fun sendToFeed(text: String) {
        if (status == 2 && text.isNotBlank()) q.offer("SEND " + b64(text))
    }

    fun close() {
        gen++
        status = 0
        try { sock?.close() } catch (e: Exception) {}
        q.clear()
        main.post { onStatus?.invoke() }
    }

    /** [done] runs on the main thread: ok, message, headset name, new secret (set after pairing). */
    fun connect(host: String, port: Int, me: String, secret: String?, code: String?, done: (Boolean, String, String, String?) -> Unit) {
        try { sock?.close() } catch (e: Exception) {}
        val g = ++gen
        status = 1
        main.post { onStatus?.invoke() }
        Thread {
            var fail = "Could not connect"
            var newSecret: String? = null
            try {
                val s = Socket()
                s.connect(InetSocketAddress(host, port), 4000)
                s.tcpNoDelay = true
                s.soTimeout = 8000
                sock = s
                val rd = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val wr = PrintWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8), false)
                val ch = (rd.readLine() ?: throw Exception()).split(" ")
                if (ch[0] != "CHAL") throw Exception()
                val nonce = Net.unhex(ch[1])
                val key = if (secret != null) Net.unhex(secret) else (code ?: "").toByteArray()
                val cmd = if (secret != null) "AUTH" else "PAIR"
                wr.print(cmd + " " + Net.hex(Net.hmac(key, nonce)) + " " + Net.clean(me) + "\n")
                wr.flush()
                val r = (rd.readLine() ?: throw Exception()).split(" ", limit = 3)
                var name = ""
                when (r[0]) {
                    "OK" -> name = r.getOrElse(1) { "" }
                    "PAIRED" -> {
                        val enc = Net.unhex(r[1])
                        val mask = Net.mask(code ?: "", nonce)
                        val sec = ByteArray(32) { (enc[it].toInt() xor mask[it].toInt()).toByte() }
                        newSecret = Net.hex(sec)
                        name = r.getOrElse(2) { "" }
                    }
                    else -> {
                        fail = when (r.getOrElse(1) { "" }) {
                            "bad-code" -> "Wrong code"
                            "pairing-off" -> "Generate a new code on the headset first"
                            "unknown" -> "This phone isn't paired anymore — pair again"
                            else -> "Could not connect"
                        }
                        throw Exception()
                    }
                }
                s.soTimeout = 0
                if (g != gen) { s.close(); return@Thread }
                deviceName = name
                q.clear()
                status = 2
                main.post { done(true, "", name, newSecret); onStatus?.invoke() }
                val w = Thread {
                    try {
                        while (g == gen) {
                            val l = q.take()
                            wr.print(l + "\n")
                            wr.flush()
                        }
                    } catch (e: Exception) {}
                }
                w.start()
                while (g == gen) {
                    if ((rd.readLine()) == null) break
                }
                w.interrupt()
            } catch (e: Exception) {
                if (g == gen && status != 2) {
                    status = 0
                    main.post { done(false, fail, "", null); onStatus?.invoke() }
                    return@Thread
                }
            }
            if (g == gen) {
                status = 0
                try { sock?.close() } catch (e: Exception) {}
                main.post { onStatus?.invoke() }
            }
        }.start()
    }
}

/** Finds headsets on the Wi-Fi through mDNS. */
class Finder(private val ctx: Context, private val changed: () -> Unit) {
    val found = LinkedHashMap<String, Pair<String, Int>>()
    private val main = Handler(Looper.getMainLooper())
    private val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val queue = ArrayList<NsdServiceInfo>()
    private var resolving = false
    private var listener: NsdManager.DiscoveryListener? = null

    private fun next() {
        if (queue.isEmpty()) { resolving = false; return }
        resolving = true
        val i = queue.removeAt(0)
        try {
            nsd.resolveService(i, object : NsdManager.ResolveListener {
                override fun onResolveFailed(s: NsdServiceInfo?, e: Int) { main.post { next() } }
                override fun onServiceResolved(s: NsdServiceInfo) {
                    val h = s.host?.hostAddress
                    if (h != null) {
                        val nm = s.serviceName.removePrefix("QuestCompanion-")
                        main.post { found[nm] = h to s.port; changed(); next() }
                    } else main.post { next() }
                }
            })
        } catch (e: Exception) { main.post { next() } }
    }

    fun start() {
        stop()
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(t: String?, e: Int) {}
            override fun onStopDiscoveryFailed(t: String?, e: Int) {}
            override fun onDiscoveryStarted(t: String?) {}
            override fun onDiscoveryStopped(t: String?) {}
            override fun onServiceFound(s: NsdServiceInfo) {
                main.post { queue.add(s); if (!resolving) next() }
            }
            override fun onServiceLost(s: NsdServiceInfo) {
                main.post { found.remove(s.serviceName.removePrefix("QuestCompanion-")); changed() }
            }
        }
        listener = l
        try { nsd.discoverServices(Net.TYPE, NsdManager.PROTOCOL_DNS_SD, l) } catch (e: Exception) {}
    }

    fun stop() {
        listener?.let { try { nsd.stopServiceDiscovery(it) } catch (e: Exception) {} }
        listener = null
        queue.clear()
        resolving = false
    }
}
