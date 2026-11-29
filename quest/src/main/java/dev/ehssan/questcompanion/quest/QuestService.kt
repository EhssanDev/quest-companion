package dev.ehssan.questcompanion.quest

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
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
 *  - SYNC: replaces the text of whatever field is currently focused inside Quest with the phone's
 *    current full text (the "type with your phone instead of the hand controllers" mode). The phone
 *    always sends its whole buffer, never a diff, so there's nothing here to get out of sync.
 *  - BKSP / ENTER / CLEAR: edit that same focused field.
 *  - SEND: adds an item to the feed shown by MainActivity (plain text, or a link to open).
 *
 * Whenever the focused field changes (the user looks at a different app or box), we tell the phone
 * so it can clear its own buffer and show what it's typing into — otherwise a stale buffer would get
 * pasted into the wrong place the next time the phone sends a keystroke.
 */
class QuestService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var server: ServerSocket? = null
    private var nsd: NsdManager? = null
    private var reg: NsdManager.RegistrationListener? = null

    // What we last wrote into the focused field ourselves — the single source of truth for
    // backspace/enter, so we never have to read the field back (that read can race the write).
    private var buffer = ""
    private var focusedId: Int = -1

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                val n = input() ?: return
                val id = System.identityHashCode(n)
                if (id != focusedId) {
                    focusedId = id
                    buffer = current(n)
                    setTarget(appLabel(event.packageName?.toString()))
                }
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // Switched app or screen — forget the old focused field until a new one is
                // actually focused, so a stale phone buffer never lands in the wrong place.
                focusedId = -1
                buffer = ""
                setTarget("")
            }
        }
    }

    private fun setTarget(label: String) {
        if (label == Host.targetLabel) return
        Host.targetLabel = label
        main.post {
            Host.broadcast("FOCUS " + b64(label))
            Host.onChange?.invoke()
        }
    }

    override fun onInterrupt() {}

    private fun appLabel(pkg: String?): String {
        if (pkg.isNullOrEmpty() || pkg == packageName) return ""
        return try {
            val pm = packageManager
            val info: ApplicationInfo = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        } catch (e: Exception) {
            pkg
        }
    }

    private fun b64(s: String) = Base64.encodeToString(s.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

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
        var out: ((String) -> Unit)? = null
        try {
            s.tcpNoDelay = true
            s.soTimeout = 20000
            val rd = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val wr = PrintWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8), false)
            val lock = Any()
            val sender: (String) -> Unit = { l -> synchronized(lock) { wr.print(l + "\n"); wr.flush() } }
            out = sender
            fun out(l: String) = sender(l)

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
            Host.outs.add(sender)
            s.soTimeout = 0
            main.post {
                Host.onChange?.invoke()
                if (Host.targetLabel.isNotEmpty()) out("FOCUS " + b64(Host.targetLabel))
            }

            while (true) {
                val l = rd.readLine() ?: break
                try { exec(l) } catch (e: Exception) {}
            }
        } catch (e: Exception) {
        } finally {
            if (tok.isNotEmpty()) Host.sessions.remove(tok)
            if (who.isNotEmpty() && Host.connectedFrom == who) Host.connectedFrom = ""
            out?.let { Host.outs.remove(it) }
            main.post { Host.onChange?.invoke() }
            try { s.close() } catch (e: Exception) {}
        }
    }

    private fun exec(line: String) {
        val sp = line.indexOf(' ')
        val cmd = if (sp < 0) line else line.substring(0, sp)
        val rest = if (sp < 0) "" else line.substring(sp + 1)
        when (cmd) {
            "SYNC" -> {
                val t = String(Base64.decode(rest, Base64.NO_WRAP), Charsets.UTF_8)
                main.post { sync(t) }
            }
            "BKSP" -> main.post { backspace() }
            "ENTER" -> main.post { enter() }
            "CLEAR" -> main.post { sync("") }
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

    /**
     * Replaces the focused field's text with [t] in one shot. We never read the field back to build
     * the next edit — ACTION_SET_TEXT lands asynchronously in the target app, so re-reading it right
     * after risks seeing stale text and corrupting fast, repeated keystrokes. [buffer] is our own
     * record of what we last wrote and is always authoritative instead.
     */
    private fun sync(t: String) {
        val n = input() ?: return
        buffer = t
        setText(n, t)
    }

    private fun backspace() {
        val n = input() ?: return
        if (buffer.isEmpty()) return
        buffer = buffer.substring(0, buffer.offsetByCodePoints(buffer.length, -1))
        setText(n, buffer)
    }

    private fun enter() {
        val n = input() ?: return
        if (Build.VERSION.SDK_INT >= 30) n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }
}
