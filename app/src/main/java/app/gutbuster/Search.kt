package app.gutbuster

import java.util.concurrent.ConcurrentHashMap

/** Hanzi -> toneless pinyin, from resources/app/gutbuster/pinyin.txt (built by tools/make_pinyin.py). */
object Pinyin {
    private val table: Map<Char, String> by lazy {
        val m = HashMap<Char, String>(24000)
        Pinyin::class.java.getResourceAsStream("pinyin.txt")?.bufferedReader(Charsets.UTF_8)?.useLines { lines ->
            lines.forEach { l -> val sp = l.indexOf(' '); if (sp > 0) { val p = l.substring(0, sp); l.substring(sp + 1).forEach { m[it] = p } } }
        }
        m
    }

    fun hasHanzi(s: String) = s.any { it in '一'..'鿿' }

    /** Syllables of [s], one per hanzi; runs of other text kept as their own words. Empty when there is no hanzi. */
    fun syllables(s: String): List<String> {
        if (!hasHanzi(s)) return emptyList()
        val out = mutableListOf<String>()
        val run = StringBuilder()
        fun flush() { run.toString().trim().lowercase().split(" ").filter { it.isNotBlank() }.forEach { out += it }; run.clear() }
        s.forEach { c -> val p = table[c]; if (p != null) { flush(); out += p } else run.append(c) }
        flush()
        return out
    }
}

/** What a search is matched against: the name and place, plus for Chinese names their pinyin
 *  joined ("roujiamo"), spaced ("rou jia mo") and as initials ("rjm"). */
object Search {
    private val keys = ConcurrentHashMap<String, String>()

    fun key(name: String, place: String = ""): String = keys.getOrPut("$name\u0000$place") {
        val base = "$name $place".lowercase()
        val py = Pinyin.syllables(name)
        if (py.isEmpty()) base else base + " | " + py.joinToString("") + " | " + py.joinToString(" ") + " | " + py.joinToString("") { it.take(1) }
    }

    fun key(f: Food) = key(f.name, f.place)

    /** Every word of [q] is found in [f]'s key. */
    fun matches(f: Food, q: String): Boolean = words(q).let { w -> w.all { key(f).contains(it) } }

    /** The name, or its joined pinyin, starts with [q]. */
    fun startsWith(f: Food, q: String): Boolean {
        val t = q.trim().lowercase()
        return f.name.lowercase().startsWith(t) || Pinyin.syllables(f.name).joinToString("").startsWith(t.replace(" ", ""))
    }

    fun words(q: String) = q.trim().lowercase().split(" ").filter { it.isNotBlank() }
}
