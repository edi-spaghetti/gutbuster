package app.gutbuster

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A packaged product as Open Food Facts has it: kcal and nutrients per 100 g, pack and serving sizes. */
data class OffProduct(
    val code: String, val name: String, val brand: String, val quantity: String, val serving: String,
    val kcal100: Double?, val nutrients: Map<String, Double>,
) {
    /** The name to save: the product name with its brand in front when the name doesn't already say it. */
    val fullName get() = if (brand.isBlank() || Search.norm(name).contains(Search.norm(brand))) name else "$brand $name"
    val url get() = "https://world.openfoodfacts.org/product/$code"

    /** Pack and serving as portions: "40 g" -> pack 40 g; "1 slice (48 g)" -> slice 48 g. */
    fun portions(): List<Portion> {
        val out = mutableListOf<Portion>()
        OpenFoodFacts.grams(serving)?.let { g ->
            val word = Regex("""^\s*\d*\s*([a-zA-Z][a-zA-Z ]*?)\s*\(""").find(serving)?.groupValues?.get(1)?.trim()?.lowercase()
            out += Portion(word?.takeIf { it.isNotBlank() && it != "g" && it != "portion" && it != "serving size" } ?: "serving", g)
        }
        OpenFoodFacts.grams(quantity)?.takeIf { g -> out.none { it.grams == g } }?.let { out += Portion("pack", it) }
        return out
    }
}

/**
 * Looks products up on Open Food Facts (free, open, no account). Searches UK products first, then everywhere.
 * Network calls block: run them off the main thread.
 */
object OpenFoodFacts {
    private const val FIELDS = "code,product_name,product_name_en,brands,quantity,serving_size,nutriments"
    /** Nutrients kept, by Open Food Facts key -> our key. */
    val NUTRIENTS = linkedMapOf("proteins" to "protein", "fat" to "fat", "saturated-fat" to "saturates", "carbohydrates" to "carbs",
        "sugars" to "sugars", "fiber" to "fibre", "salt" to "salt")

    fun search(q: String): List<OffProduct> {
        val enc = URLEncoder.encode(q.trim(), "UTF-8")
        val base = "https://world.openfoodfacts.org/cgi/search.pl?search_terms=$enc&search_simple=1&json=1&page_size=20&fields=$FIELDS"
        val uk = parseSearch(get("$base&countries_tags_en=united-kingdom"))
        return uk.ifEmpty { parseSearch(get(base)) }
    }

    fun byBarcode(code: String): OffProduct? {
        val c = code.filter { it.isDigit() }
        if (c.isEmpty()) return null
        val j = JSONObject(get("https://world.openfoodfacts.org/api/v2/product/$c.json?fields=$FIELDS"))
        return j.optJSONObject("product")?.let { product(it.put("code", it.optString("code", c))) }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "Gutbuster/${BuildConfig.VERSION_NAME} (Android app)")
        try {
            if (c.responseCode == 404) return "{}"
            check(c.responseCode == 200) { "Open Food Facts answered ${c.responseCode}" }
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally { c.disconnect() }
    }

    fun parseSearch(text: String): List<OffProduct> {
        val a = JSONObject(text).optJSONArray("products") ?: JSONArray()
        return (0 until a.length()).mapNotNull { product(a.getJSONObject(it)) }
    }

    fun product(j: JSONObject): OffProduct? {
        val name = j.optString("product_name").ifBlank { j.optString("product_name_en") }.trim()
        if (name.isBlank()) return null
        val n = j.optJSONObject("nutriments") ?: JSONObject()
        fun per100(k: String) = if (n.has("${k}_100g") && !n.isNull("${k}_100g")) n.optDouble("${k}_100g").takeIf { !it.isNaN() } else null
        val kcal = per100("energy-kcal") ?: per100("energy-kj")?.div(4.184) ?: per100("energy")?.div(4.184)
        val brands = when (val b = j.opt("brands")) {
            is JSONArray -> (0 until b.length()).map { b.getString(it) }
            is String -> b.split(',')
            else -> emptyList()
        }.map { it.substringAfter(':').trim() }.filter { it.isNotBlank() }
        return OffProduct(j.optString("code"), name, brands.firstOrNull() ?: "", j.optString("quantity").trim(), j.optString("serving_size").trim(),
            kcal?.let { Math.round(it * 10) / 10.0 }, NUTRIENTS.mapNotNull { (k, ours) -> per100(k)?.let { ours to Math.round(it * 100) / 100.0 } }.toMap())
    }

    /** Grams in "40 g", "1 slice (48 g)", "150g"; null for "6 x 25 g", "1 l" or nothing. */
    fun grams(s: String): Double? {
        if (Regex("""\d\s*[x×]\s*\d""").containsMatchIn(s)) return null
        val m = Regex("""(\d+(?:[.,]\d+)?)\s*(g|gr|grams?)\b""", RegexOption.IGNORE_CASE).findAll(s).lastOrNull() ?: return null
        return m.groupValues[1].replace(',', '.').toDouble().takeIf { it > 0 }
    }
}

/** Barcodes as scanned or typed. A 12-digit UPC is the same product as its 13-digit EAN with a leading 0. */
object Barcodes {
    fun same(a: String, b: String) = a.isNotBlank() && b.isNotBlank() && a.trim().trimStart('0') == b.trim().trimStart('0')
    /** The saved food with this barcode, a current one before an archived one. */
    fun food(data: Data, code: String): Food? = data.foods.filter { same(it.barcode, code) }.minByOrNull { if (it.archived) 1 else 0 }
}
