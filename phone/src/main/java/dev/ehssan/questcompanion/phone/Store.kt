package dev.ehssan.questcompanion.phone

import android.content.Context

class Saved(val name: String, val host: String, val port: Int, val secret: String)

/** Headsets this phone has paired with. */
object Store {
    private fun p(ctx: Context) = ctx.getSharedPreferences("remote", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Saved> =
        (p(ctx).getStringSet("tabs", emptySet()) ?: emptySet()).mapNotNull {
            val a = it.split("\t")
            if (a.size == 4) Saved(a[0], a[1], a[2].toIntOrNull() ?: Net.PORT, a[3]) else null
        }.sortedBy { it.name }

    fun save(ctx: Context, s: Saved) {
        val set = HashSet(p(ctx).getStringSet("tabs", emptySet()) ?: emptySet())
        set.removeAll { it.startsWith(s.name + "\t") }
        set.add(s.name + "\t" + s.host + "\t" + s.port + "\t" + s.secret)
        p(ctx).edit().putStringSet("tabs", set).apply()
    }

    fun remove(ctx: Context, name: String) {
        val set = HashSet(p(ctx).getStringSet("tabs", emptySet()) ?: emptySet())
        set.removeAll { it.startsWith(name + "\t") }
        p(ctx).edit().putStringSet("tabs", set).apply()
    }
}
