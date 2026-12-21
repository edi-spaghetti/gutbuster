package app.gutbuster

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * "Read with AI": plain words ("two slices of toast with bovril and 185g milk for breakfast") go to the text reader on the
 * home server (a local model), which splits them into foods and amounts. Matching them to your own foods happens here.
 */
object AiReader {
    /** One food the reader found. [unit] is g, ml, piece, slice, portion or "-"; [meal] breakfast/lunch/dinner/snack or "-". */
    data class Line(val food: String, val amount: Double?, val unit: String, val meal: String)

    fun parse(text: String): List<Line> {
        val j = JSONObject(text)
        if (j.has("error")) throw IllegalStateException(j.getString("error"))
        val a = j.getJSONArray("items")
        return (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            Line(o.optString("food").trim(), if (o.isNull("amount")) null else o.optDouble("amount").takeIf { !it.isNaN() },
                o.optString("unit", "-"), o.optString("meal", "-"))
        }.filter { it.food.isNotBlank() }
    }

    /** Blocks for up to a couple of minutes: the model takes 20-50 s. */
    fun read(url: String, text: String): List<Line> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = 180_000
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(JSONObject().put("text", text).toString().toByteArray()) }
            val body = (if (c.responseCode < 400) c.inputStream else c.errorStream ?: c.inputStream).bufferedReader().use { it.readText() }
            return parse(body)
        } finally { c.disconnect() }
    }

    /**
     * The amount as you would type it: "43", "2 slice", "1 portion". A number with no unit is grams from 20 up, else a count.
     * A food with no amount gets what you had last time (a portion for dishes), like picking it from the list.
     */
    fun amountText(l: Line, f: Food?, data: Data): String {
        val dish = f != null && (f.kind == Kind.RESTAURANT || f.makes != null)
        val n = l.amount ?: return f?.let { data.usage[it.id]?.item }?.let { it.gramsText.ifBlank { num(it.grams, 1) } } ?: if (dish) "1 portion" else ""
        return when {
            l.unit == "g" || l.unit == "ml" || (l.unit == "-" && n >= 20) -> num(n, 1)
            l.unit == "-" -> num(n, 1) + if (dish) " portion" else " piece"
            else -> num(n, 1) + " " + l.unit
        }
    }

    /** What the reader found, as meal items linked to your foods where the name clearly matches, grouped by meal. */
    fun items(lines: List<Line>, data: Data): List<Pair<String, Item>> {
        var meal = lines.firstOrNull { it.meal != "-" }?.meal ?: "-"
        return lines.map { l ->
            if (l.meal != "-") meal = l.meal
            val f = ListParser.match(l.food, data)
            val text = amountText(l, f, data)
            val g = Amount.grams(text, f) ?: 0.0
            val k = f?.let { data.per100(it) }?.takeIf { g > 0 }?.let { it * g / 100 }
            meal to Item(f?.id, f?.name ?: l.food, g, if (text == num(g, 1)) "" else text, k)
        }
    }
}
