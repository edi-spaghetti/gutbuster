package app.gutbuster

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * "Read with AI": plain words ("two slices of toast with bovril and 185g milk for breakfast") go to the text reader on the
 * home server (a local model), which splits them into foods and amounts. Matching them to your own foods happens here.
 */
object AiReader {
    /**
     * One food the reader found. [unit] is g, ml, piece, slice, portion or "-"; [meal] breakfast/lunch/dinner/snack or "-";
     * [dish] a name shared by foods eaten together on one plate, or "".
     */
    data class Line(val food: String, val amount: Double?, val unit: String, val meal: String, val dish: String = "",
                    /** From the cloud reader, which sees your foods: the food's name, its variation, a kind not saved yet, a brand. */
                    val match: String = "", val variation: String = "", val newVariation: String = "", val brand: String = "",
                    /** One piece, slice or portion of it in grams, when a count was said. */
                    val unitGrams: Double? = null,
                    /** A food that is not one of yours yet: the name to save it under, product/produce/dish, and its kcal per 100 g. */
                    val saveAs: String = "", val kind: String = "", val kcal100: Double? = null) {
        /** A count was said ("2 piece", "two sausages") rather than a weight. */
        val counted get() = amount != null && (unit in COUNTS || (unit == "-" && amount < 20))
    }

    val COUNTS = listOf("piece", "slice", "portion")

    /**
     * What the app made of a line beyond the food it linked: what was said, a brand said for a generic food ("tyrrells" on
     * crisps: make it a product?), a kind of a recipe it has no variation for ("blueberry" pancakes), the plate it was part of.
     */
    data class Hint(val said: String, val brand: String = "", val newVariation: String = "", val dish: String = "",
                    /** A count said that could not be turned into grams ("2 piece"): weigh it or enter grams. */
                    val unweighed: String = "",
                    /** A food Read with AI saved for you just now, and where its kcal came from. */
                    val added: String = "")

    data class Found(val meal: String, val item: Item, val hint: Hint)

    /** Draft with AI: one ingredient and its raw weight; [estimated] when the model guessed the weight, [note] how. */
    data class DraftItem(val food: String, val grams: Double, val estimated: Boolean, val note: String, val match: String, val kcal100: Double?)
    /** A recipe, dish or plate drafted from a list, a photo or both: its ingredients, and the cooked weight and portions it guessed. */
    data class Draft(val name: String, val items: List<DraftItem>, val cookedGrams: Double?, val portions: Double?, val model: String = "")

    fun parseDraft(text: String): Draft {
        val j = JSONObject(text)
        if (j.has("error")) throw IllegalStateException(j.getString("error"))
        val d = j.getJSONObject("draft")
        fun num(o: JSONObject, k: String) = if (o.isNull(k)) null else o.optDouble(k).takeIf { !it.isNaN() }
        val a = d.getJSONArray("items")
        val items = (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            DraftItem(o.optString("food").trim(), o.optDouble("grams", 0.0), o.optBoolean("estimated", true), o.optString("note").trim(),
                o.optString("match").trim(), num(o, "kcal_per_100g"))
        }.filter { it.food.isNotBlank() && it.grams > 0 }
        return Draft(d.optString("name").trim(), items, num(d, "cooked_grams"), num(d, "portions"), j.optString("model"))
    }

    /** The saved food a drafted ingredient is: the model's pick when it names one of your foods, else the same name. */
    fun draftFood(it: DraftItem, data: Data): Food? =
        data.foodByName[it.match.substringBefore(" [").lowercase().trim()]?.takeIf { f -> !f.archived } ?: ListParser.exact(it.food, data)?.takeIf { f -> !f.archived }

    /** Blocks: about 5-15 s on the cloud, longer on the local model. [url] is the reader's /parse address. */
    fun draft(url: String, text: String, photo: ByteArray?, kind: String, foods: List<String>): Draft {
        val c = URL(url.replace(Regex("/parse$"), "/draft")).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = 300_000
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val body = JSONObject().put("text", text).put("kind", kind).put("foods", org.json.JSONArray(foods))
            if (photo != null) body.put("image", java.util.Base64.getEncoder().encodeToString(photo))
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            return parseDraft((if (c.responseCode < 400) c.inputStream else c.errorStream ?: c.inputStream).bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    /** What a chain publishes for one of its dishes: kcal a portion, the portion's weight if known, where it says so. */
    data class Published(val found: Boolean, val name: String, val kcal: Double?, val grams: Double?, val source: String, val website: String, val note: String)

    fun parsePublished(text: String): Published {
        val j = JSONObject(text)
        if (j.has("error")) throw IllegalStateException(j.getString("error"))
        val o = j.getJSONObject("published")
        fun dbl(k: String) = if (o.isNull(k)) null else o.optDouble(k).takeIf { !it.isNaN() && it > 0 }
        val kcal = dbl("kcal")
        return Published(o.optBoolean("found") && kcal != null, o.optString("name").trim(), kcal, dbl("grams"), o.optString("source").trim(),
            o.optString("website").trim().lowercase(), o.optString("note").trim())
    }

    /** Blocks for up to a minute or two: the model searches the web. */
    fun published(url: String, dish: String, place: String): Published {
        val c = URL(url.replace(Regex("/parse$"), "/published")).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = 180_000
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(JSONObject().put("dish", dish).put("place", place).toString().toByteArray()) }
            return parsePublished((if (c.responseCode < 400) c.inputStream else c.errorStream ?: c.inputStream).bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    fun parse(text: String): List<Line> {
        val j = JSONObject(text)
        if (j.has("error")) throw IllegalStateException(j.getString("error"))
        val a = j.getJSONArray("items")
        return (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            Line(o.optString("food").trim(), if (o.isNull("amount")) null else o.optDouble("amount").takeIf { !it.isNaN() },
                o.optString("unit", "-"), o.optString("meal", "-"), o.optString("dish", "").trim(),
                o.optString("match").trim(), o.optString("variation").trim(), o.optString("new_variation").trim(), o.optString("brand").trim(),
                pos(o, "unit_grams"), o.optString("save_as").trim(), o.optString("kind").trim(), pos(o, "kcal_per_100g"))
        }.filter { it.food.isNotBlank() }
    }

    private fun pos(o: JSONObject, k: String) = if (!o.has(k) || o.isNull(k)) null else o.optDouble(k).takeIf { !it.isNaN() && it > 0 }

    /** What a read adds to your foods before it is logged: new foods, and piece weights for foods that had none. */
    data class Prepared(val foods: List<Food>, val added: Map<String, String>) {
        /** [data] as it will be once these are saved, to link the items to them straight away. */
        fun on(data: Data): Data = if (foods.isEmpty()) data else foods.map { it.id }.toSet().let { ids -> data.copy(foods = data.foods.filter { it.id !in ids } + foods) }
    }

    /**
     * The lookups a read needs before it can be logged. A food that is not one of yours is saved as a new one: a named
     * product with its figures from Open Food Facts when it has them, else with the reader's kcal per 100 g. And when a
     * count was said ("2 cadbury roses") for a food with no weight for one, that weight is saved on the food, so the
     * amount can be logged in grams. Blocks (Open Food Facts): run off the main thread.
     */
    fun prepare(lines: List<Line>, data: Data, offSearch: (String) -> List<OffProduct>): Prepared {
        val changed = LinkedHashMap<String, Food>()
        val added = HashMap<String, String>()
        val made = HashMap<String, Food>()   // by name: the same new food said twice is saved once
        fun cur(f: Food) = changed[f.id] ?: f
        for (l in lines) {
            var f = resolve(l, data).food?.let(::cur)
            if (f == null) {
                val name = l.saveAs.ifBlank { l.food }.lowercase().trim()
                f = made[name] ?: newFood(l, name, offSearch)?.also { nf ->
                    made[name] = nf; changed[nf.id] = nf
                    added[nf.id] = if (nf.barcode.isNotBlank()) "Open Food Facts" else "AI estimate"
                } ?: continue
            }
            // a count with no weight for one yet: keep the reader's weight for one on the food
            val g = l.unitGrams
            if (l.counted && g != null && countGrams(l, f) == null) {
                val unit = if (l.unit == "-") "piece" else l.unit
                f = f.copy(portions = f.portions + Portion(unit, Math.round(g * 10) / 10.0)); changed[f.id] = f
            }
        }
        return Prepared(changed.values.toList(), added)
    }

    private fun newFood(l: Line, name: String, offSearch: (String) -> List<OffProduct>): Food? {
        val product = l.kind == "product" || l.brand.isNotBlank()
        val off = if (!product) null else try {
            val want = Matcher.words(name).toSet()
            offSearch(name).firstOrNull { p -> p.kcal100 != null && Matcher.words(p.fullName + " " + p.brand).toSet().containsAll(want) }
        } catch (_: Exception) { null }
        val kcal = off?.kcal100 ?: l.kcal100 ?: return null
        val brand = if (product) l.brand.ifBlank { off?.brand.orEmpty() }.replaceFirstChar { it.uppercase() } else ""
        return Food(name = name, kcalPer100 = kcal, brand = brand,
            barcode = off?.code.orEmpty(), nutrients = off?.nutrients.orEmpty(), portions = off?.portions().orEmpty(),
            source = off?.url.orEmpty(),
            notes = "Added by Read with AI from \"${l.food}\": " + if (off != null) "figures from Open Food Facts." else "kcal is an AI estimate, check the pack.")
    }

    /** Grams for a count said, from a weight for one the food already has; null when it has none. */
    private fun countGrams(l: Line, f: Food?, variation: String? = null): Double? {
        val n = l.amount ?: return null
        val units = if (l.unit == "-") listOf("piece", "portion") else listOf(l.unit)
        return units.firstNotNullOfOrNull { Amount.grams("${num(n, 3)} $it", f, variation) }
    }

    /** Blocks for up to a couple of minutes: the model takes 20-50 s. */
    /**
     * Your foods as the reader sees them, one per line: "lindt chocolate [product, Lindt]", "pancakes [recipe; variations:
     * banana]". Sorted, so the list stays the same between reads and the cloud can reuse it.
     */
    fun foodList(data: Data): List<String> = data.foods.filter { !it.archived }.sortedBy { it.name.lowercase() }.map { f ->
        val what = when {
            f.product -> "product, ${f.brand}"
            f.kind == Kind.INGREDIENT -> "produce"
            f.kind == Kind.RESTAURANT -> "restaurant dish" + if (f.place.isNotBlank()) " at ${f.place}" else ""
            else -> Kind.label(f.kind).lowercase() + if (f.variations.isEmpty()) "" else "; variations: " + f.variations.joinToString(", ") { it.name }
        }
        "${f.name} [$what]"
    }

    fun read(url: String, text: String, foods: List<String> = emptyList()): List<Line> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 10_000; c.readTimeout = 180_000
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(JSONObject().put("text", text).put("foods", org.json.JSONArray(foods)).toString().toByteArray()) }
            val body = (if (c.responseCode < 400) c.inputStream else c.errorStream ?: c.inputStream).bufferedReader().use { it.readText() }
            return parse(body)
        } finally { c.disconnect() }
    }

    /**
     * The amount in grams, as typed in the form. A number with no unit is grams from 20 up, else a count; a count is
     * worked out from the food's weight for one (saved before, or just now by [prepare]), else the reader's, else left
     * blank to fill in. A food with no amount gets none (a restaurant dish gets one portion), like picking it from the list.
     */
    fun amountText(l: Line, f: Food?, variation: String? = null): String {
        val n = l.amount ?: return if (f?.kind == Kind.RESTAURANT) "1 portion" else ""
        if (!l.counted) return num(n, 1)
        val g = countGrams(l, f, variation) ?: l.unitGrams?.let { n * it } ?: return ""
        return num(g, 1)
    }

    /** Which of your foods a line is: the cloud reader's pick, the name it was saved under, else the app's own matching. */
    fun resolve(l: Line, data: Data): Matcher.Match = picked(l, data)
        ?: l.saveAs.takeIf { it.isNotBlank() }?.let { data.foodByName[it.lowercase().trim()] }?.let { Matcher.Match(it) }
        ?: Matcher.decide(l.food, data)

    /** What the cloud reader said the line is, when that is one of your foods; else null and the app decides. */
    fun picked(l: Line, data: Data): Matcher.Match? {
        val f = data.foodByName[l.match.lowercase()] ?: return null
        val v = f.variations.firstOrNull { it.name.equals(l.variation, true) }
        val brand = if (!f.product && f.kind == Kind.INGREDIENT && l.brand.isNotBlank() && !f.name.contains(l.brand, true)) l.brand else ""
        return Matcher.Match(f, v?.id, brand, if (v == null && f.made) l.newVariation else "")
    }

    /** What the reader found, as meal items linked to your foods where it can tell which, grouped by meal, with hints. */
    fun items(lines: List<Line>, data: Data, added: Map<String, String> = emptyMap()): List<Found> {
        var meal = lines.firstOrNull { it.meal != "-" }?.meal ?: "-"
        // a plate needs two foods or more: the model also gives single foods a "dish" name
        val plates = lines.filter { it.dish.isNotBlank() }.groupingBy { it.dish.lowercase() }.eachCount().filterValues { it > 1 }.keys
        return lines.map { l ->
            if (l.meal != "-") meal = l.meal
            val m = resolve(l, data)
            val f = m.food
            val text = amountText(l, f, m.variation)
            val g = Amount.grams(text, f, m.variation) ?: 0.0
            val k = f?.let { data.per100(it, m.variation) }?.takeIf { g > 0 }?.let { it * g / 100 }
            val unweighed = if (l.counted && text.isEmpty()) num(l.amount!!, 1) + " " + (if (l.unit == "-") "piece" else l.unit) else ""
            Found(meal, Item(f?.id, f?.name ?: l.food, g, if (text == num(g, 1)) "" else text, k, m.variation),
                Hint(l.food, m.brand.ifBlank { if (f == null) l.brand else "" }, m.newVariation, l.dish.lowercase().takeIf { it in plates } ?: "",
                    unweighed, f?.id?.let { added[it] }.orEmpty()))
        }
    }
}

/**
 * Which of your foods a name means, when it is not worded exactly the same: "lindt chocolate truffles" is the Lindt
 * product "lindt chocolate", "blueberry pancakes" is pancakes (with no blueberry variation yet), "tyrrells crisps" is
 * crisps with a brand said. A food matches when all of its own words were said (its brand aside), or at least half of
 * them and half of what was said; the best score wins (a product's brand said counts most), then the most used.
 */
object Matcher {
    data class Match(val food: Food?, val variation: String? = null, val brand: String = "", val newVariation: String = "")

    private val stop = setOf("and", "with", "the", "for", "some", "bit", "of", "a", "an", "on", "in", "my", "few", "little")

    private val splitter = Regex("""[^\p{L}\p{N}&]+""")
    /** Food names and brands are asked about again and again (every food, every keystroke): kept once worked out. */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    /** Words of [s], lower case, without apostrophes or a plural s. */
    fun words(s: String): List<String> = cache[s] ?: Search.norm(s).split(splitter).filter { it.isNotBlank() && it !in stop && !it.all(Char::isDigit) }
        .map { if (it.length > 3 && it.endsWith("s") && !it.endsWith("ss")) it.dropLast(1) else it }.also { if (cache.size < 20_000) cache[s] = it }

    fun decide(said: String, data: Data): Match {
        // "bibimbap with bacon and mussels" is bibimbap made differently, never bacon; "beef shin ramen with egg" is not eggs
        val head = said.split(Regex("""\s+with\s+""", RegexOption.IGNORE_CASE)).first()
        val f = ListParser.exact(said, data) ?: best(words(head).toSet(), data) ?: return Match(null)
        val own = words(f.name).toSet() + words(f.brand).toSet()
        val extra = words(said).toSet() - own
        if (extra.isEmpty()) return Match(f)
        if (f.made) {
            val v = f.variations.firstOrNull { v -> words(v.name).toSet().let { it.isNotEmpty() && extra.all { e -> e in it } } }
            if (v != null) return Match(f, v.id)
            return Match(f, newVariation = rest(said, f))
        }
        // a brand comes before the food: "tyrrells crisps", not "coffee with milk"
        if (f.kind == Kind.INGREDIENT && !f.product && (words(head).toSet() - own).isNotEmpty())
            return Match(f, brand = rest(head, f).replaceFirstChar { it.uppercase() })
        return Match(f)
    }

    /** What was said beyond the food's own words, in the words used: "blueberry", "bacon and mussels", "Tyrrells". */
    private fun rest(said: String, f: Food): String {
        val own = words(f.name).toSet() + words(f.brand).toSet()
        return said.split(Regex("""\s+""")).filter { t -> words(t).let { it.isEmpty() || it.none { x -> x in own } } }
            .joinToString(" ").trim().removePrefix("with ").removeSuffix(" with").trim().trim(',', '.')
    }

    private fun best(w: Set<String>, data: Data): Food? {
        if (w.isEmpty()) return null
        return data.foods.filter { !it.archived }.mapNotNull { f ->
            val brand = words(f.brand).toSet()
            val own = words(f.name).toSet() - brand
            if (own.isEmpty()) return@mapNotNull null
            val hit = own.count { it in w }
            val ok = hit == own.size || (hit * 2 >= own.size && hit * 2 >= w.size)
            if (hit == 0 || !ok) null else Triple(f, hit * 2 - (own.size - hit) + 3 * brand.count { it in w }, data.usage[f.id]?.count ?: 0)
        }.maxWithOrNull(compareBy<Triple<Food, Int, Int>> { it.second }.thenBy { it.third })?.first
    }
}
