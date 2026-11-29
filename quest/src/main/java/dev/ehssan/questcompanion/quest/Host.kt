package dev.ehssan.questcompanion.quest

import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class Dev(val name: String, val secret: String)

/** State shared between the accessibility service and the on-screen UI. */
object Host {
    @Volatile var service: QuestService? = null
    @Volatile var code: String? = null
    @Volatile var codeUntil = 0L
    @Volatile var fails = 0
    @Volatile var ip = ""
    @Volatile var port = 0
    @Volatile var connectedFrom = ""
    @Volatile var targetLabel = ""
    val feed = CopyOnWriteArrayList<FeedItem>()
    val sessions = ConcurrentHashMap<String, Boolean>()
    val outs = CopyOnWriteArrayList<(String) -> Unit>()
    var onChange: (() -> Unit)? = null

    /** Pushes a line to every connected phone (there's normally just one). */
    fun broadcast(line: String) {
        for (o in outs) try { o(line) } catch (e: Exception) {}
    }

    private fun p(ctx: Context) = ctx.getSharedPreferences("host", Context.MODE_PRIVATE)

    fun devices(ctx: Context): List<Dev> =
        (p(ctx).getStringSet("devs", emptySet()) ?: emptySet()).mapNotNull {
            val a = it.split("\t")
            if (a.size == 2) Dev(a[0], a[1]) else null
        }

    fun add(ctx: Context, name: String, secret: String) {
        val s = HashSet(p(ctx).getStringSet("devs", emptySet()) ?: emptySet())
        s.removeAll { it.startsWith(name + "\t") }
        s.add(name + "\t" + secret)
        p(ctx).edit().putStringSet("devs", s).apply()
    }

    fun forget(ctx: Context, name: String) {
        val s = HashSet(p(ctx).getStringSet("devs", emptySet()) ?: emptySet())
        s.removeAll { it.startsWith(name + "\t") }
        p(ctx).edit().putStringSet("devs", s).apply()
    }

    fun newCode(): String {
        fails = 0
        val c = String.format("%06d", java.security.SecureRandom().nextInt(1_000_000))
        code = c
        codeUntil = System.currentTimeMillis() + 120_000
        return c
    }

    fun codeValid() = code != null && System.currentTimeMillis() < codeUntil && fails < 5
}

data class FeedItem(val text: String, val isLink: Boolean, val at: Long = System.currentTimeMillis())
