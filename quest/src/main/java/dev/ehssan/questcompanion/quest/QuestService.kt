package dev.ehssan.questcompanion.quest

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket

/**
 * Runs on the headset. Accepts a paired phone over the local Wi-Fi and:
 *  - TYPE: appends text to whatever text field is currently focused inside Quest (the "type with your
 *    phone instead of the hand controllers" mode).
 *  - BKSP / ENTER: edits that same focused field.
 *  - SEND: adds an item to the feed shown by MainActivity (plain text, or a link to open).
 */
class QuestService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var server: ServerSocket? = null
    private var nsd: NsdManager? = null
    private var reg: NsdManager.RegistrationListener? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onServiceConnected() {
        super.onServiceConnected()
        Host.service = this
        startServer()
        main.post { Host.onChange?.invoke() }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Host.service = null
        try { server?.close() } catch (e: Exception) {}
        try { reg?.let { nsd?.unregisterService(it) } } catch (e: Exception) {}
        main.post { Host.onChange?.invoke() }
        return super.onUnbind(intent)
    }

    private fun localIp(): String {
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (a in ni.inetAddresses) if (a is Inet4Address && a.isSiteLocalAddress) return a.hostAddress ?: ""
            }
        } catch (e: Exception) {}
        return ""
    }

    private fun startServer() {
        Thread {
            val ss = try {
                ServerSocket(Net.PORT)
            } catch (e: Exception) {
                try { ServerSocket(0) } catch (e2: Exception) { return@Thread }
            }
            server = ss
            Host.port = ss.localPort
            Host.ip = localIp()
            main.post {
                registerNsd(ss.localPort)
                Host.onChange?.invoke()
            }
            while (!ss.isClosed) {
                try {
                    val s = ss.accept()
                    Thread { handle(s) }.start()
                } catch (e: Exception) {
                    break
                }
            }
        }.start()
    }

    private fun registerNsd(port: Int) {
        try {
            val m = getSystemService(Context.NSD_SERVICE) as NsdManager
            nsd = m
            val info = NsdServiceInfo()
            info.serviceName = "QuestCompanion-" + Build.MODEL
            info.serviceType = Net.TYPE
            info.port = port
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo?) {}
                override fun onRegistrationFailed(i: NsdServiceInfo?, e: Int) {}
                override fun onServiceUnregistered(i: NsdServiceInfo?) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo?, e: Int) {}
            }
            reg = l
            m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (e: Exception) {}
    }

    private fun handle(s: Socket) {
        var tok = ""
        var who = ""
        try {
            s.tcpNoDelay = true
            s.soTimeout = 20000
            val rd = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val wr = PrintWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8), false)
            val lock = Any()
            val out: (String) -> Unit = { l -> synchronized(lock) { wr.print(l + "\n"); wr.flush() } }

            val nonce = Net.rnd(16)
            out("CHAL " + Net.hex(nonce))
            val first = rd.readLine() ?: return
            val a = first.split(" ", limit = 3)
            if (a.size < 3) { out("FAIL format"); return }
            val name = Net.clean(a[2])
            val proof = try { Net.unhex(a[1]) } catch (e: Exception) { out("FAIL format"); return }

            when (a[0]) {
                "PAIR" -> {
                    val c = Host.code
                    if (c == null || !Host.codeValid()) { out("FAIL pairing-off"); return }
                    if (!Net.eq(proof, Net.hmac(c.toByteArray(), nonce))) {
                        Host.fails++
                        out("FAIL bad-code")
                        return
                    }
                    val secret = Net.rnd(32)
                    val mask = Net.mask(c, nonce)
                    val enc = ByteArray(32) { (secret[it].toInt() xor mask[it].toInt()).toByte() }
                    Host.add(this, name, Net.hex(secret))
                    Host.code = null
                    out("PAIRED " + Net.hex(enc) + " " + Build.MODEL)
                }
                "AUTH" -> {
                    val ok = Host.devices(this).any { Net.eq(proof, Net.hmac(Net.unhex(it.secret), nonce)) }
                    if (!ok) { out("FAIL unknown"); return }
                    out("OK " + Build.MODEL)
                }
                else -> { out("FAIL format"); return }
            }

            who = name
            tok = Net.hex(Net.rnd(8))
            Host.sessions[tok] = true
            Host.connectedFrom = who
            s.soTimeout = 0
            main.post { Host.onChange?.invoke() }

            while (true) {
                val l = rd.readLine() ?: break
                try { exec(l) } catch (e: Exception) {}
            }
        } catch (e: Exception) {
        } finally {
            if (tok.isNotEmpty()) Host.sessions.remove(tok)
            if (who.isNotEmpty() && Host.connectedFrom == who) Host.connectedFrom = ""
            main.post { Host.onChange?.invoke() }
            try { s.close() } catch (e: Exception) {}
        }
    }

    private fun exec(line: String) {
        val sp = line.indexOf(' ')
        val cmd = if (sp < 0) line else line.substring(0, sp)
        val rest = if (sp < 0) "" else line.substring(sp + 1)
        when (cmd) {
            "TYPE" -> {
                val t = String(Base64.decode(rest, Base64.NO_WRAP), Charsets.UTF_8)
                main.post { typeText(t) }
            }
            "BKSP" -> main.post { backspace() }
            "ENTER" -> main.post { enter() }
            "SEND" -> {
                val t = String(Base64.decode(rest, Base64.NO_WRAP), Charsets.UTF_8)
                val link = t.trim().let { it.startsWith("http://") || it.startsWith("https://") }
                main.post {
                    Host.feed.add(0, FeedItem(t, link))
                    while (Host.feed.size > 200) Host.feed.removeAt(Host.feed.size - 1)
                    Host.onChange?.invoke()
                }
            }
        }
    }

    // ---------- typing into the currently focused field ----------

    private fun input(): AccessibilityNodeInfo? {
        val r = rootInActiveWindow ?: return null
        return r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
    }

    private fun setText(n: AccessibilityNodeInfo, s: String) {
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    private fun current(n: AccessibilityNodeInfo): String = if (n.isShowingHintText) "" else n.text?.toString() ?: ""

    private fun typeText(t: String) {
        val n = input() ?: return
        setText(n, current(n) + t)
    }

    private fun backspace() {
        val n = input() ?: return
        val c = current(n)
        if (c.isEmpty()) return
        setText(n, c.substring(0, c.offsetByCodePoints(c.length, -1)))
    }

    private fun enter() {
        val n = input() ?: return
        if (Build.VERSION.SDK_INT >= 30) n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }
}
