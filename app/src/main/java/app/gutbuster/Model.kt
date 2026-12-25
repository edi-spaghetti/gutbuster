package app.gutbuster

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.roundToInt

fun newId(): String = UUID.randomUUID().toString()

data class Profile(
    val heightCm: Double? = null,
    val birthDate: LocalDate? = null,
    val sex: String = "male",
    val activityFactor: Double = 1.2,
    /** "adaptive" (learned from intake vs weight trend) or "formula" (Mifflin-St Jeor x activity + exercise). */
    val targetMode: String = "adaptive",
    /** Added to maintenance: 0 to maintain, negative to lose. */
    val goalKcalPerDay: Int = 0,
) { val id get() = "profile" }

/**
 * An amount of something: a component of a recipe or dish, or a thing eaten in a meal.
 * Linked to a food ([foodId], optionally one of its [variation]s), or a one-off estimate with its own [kcal].
 * In a meal, [kcal] is the value worked out when it was logged and is then kept.
 */
data class Item(
    val foodId: String?, val name: String, val grams: Double, val gramsText: String = "", val kcal: Double? = null,
    val variation: String? = null,
    /** Its part in the recipe's ratio when it differs from the food's usual one (banana as the liquid); "extra" = not in the ratio. */
    val role: String? = null,
)

/** One part of a ratio: "flour" 2. */
data class RatioPart(val role: String, val parts: Double)

/**
 * What makes a thing that thing, by weight (Ruhlman's Ratio): pancake = flour 2 : liquid 2 : egg 1 : fat ½.
 * A recipe can follow one; its ingredients fill the roles and anything else is an extra.
 */
data class Ratio(val id: String = newId(), val name: String, val parts: List<RatioPart>, val notes: String = "") {
    val roles get() = parts.map { it.role }
    fun text() = parts.joinToString(" : ") { "${it.role} ${frac(it.parts)}" }

    companion object {
        /** "flour 2, liquid 2, egg 1, fat ½" or "flour 2 : liquid 2" or "2 flour, 1 egg"; null if any part can't be read. */
        fun parse(s: String): List<RatioPart>? {
            val bits = s.split(',', ':', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (bits.isEmpty()) return null
            return bits.map { b ->
                val m = Regex("""^(.*?)\s+([0-9.,/½¼¾⅓]+)$""").find(b) ?: Regex("""^([0-9.,/½¼¾⅓]+)\s+(.*)$""").find(b) ?: return null
                val (x, y) = m.destructured
                val (role, n) = if (x.firstOrNull()?.isDigit() == true || x.first() in "½¼¾⅓") y to x else x to y
                RatioPart(role.trim().lowercase().ifEmpty { return null }, Expr.eval(n)?.takeIf { it > 0 } ?: return null)
            }
        }
    }
}

/** 0.5 -> "½", 1.5 -> "1½", 0.25 -> "¼", else up to 2 decimals. */
fun frac(x: Double): String {
    val w = kotlin.math.floor(x).toInt(); val r = x - w
    val f = when { kotlin.math.abs(r - 0.5) < 1e-6 -> "½"; kotlin.math.abs(r - 0.25) < 1e-6 -> "¼"; kotlin.math.abs(r - 0.75) < 1e-6 -> "¾"; else -> null }
    return if (f != null) (if (w == 0) "" else w.toString()) + f else num(x, 2)
}

/** A cooking step: which components it uses (indexes into the items) and an optional picture file. */
data class Step(val text: String, val items: List<Int> = emptyList(), val image: String? = null)

/** A named amount: 1 slice = 36 g. */
data class Portion(val name: String, val grams: Double)

/** A recipe made differently: its own full component list (the standard with swaps), and its own cooked weight if weighed. */
data class Variation(val id: String = newId(), val name: String, val items: List<Item>, val finishedWeight: Double? = null)

object Kind {
    const val INGREDIENT = "ingredient"
    const val RECIPE = "recipe"        // a method + its standard batch
    const val DISH = "dish"            // put together from batches and ingredients
    const val RESTAURANT = "restaurant" // a dish from a place, estimated once by breaking it down
    val made = listOf(RECIPE, DISH, RESTAURANT)
    fun label(k: String) = when (k) { RECIPE -> "Recipe"; DISH -> "Dish"; RESTAURANT -> "Restaurant dish"; else -> "Ingredient" }
    fun icon(k: String) = when (k) { RECIPE -> "🍲 "; DISH -> "🍽️ "; RESTAURANT -> "🏠 "; else -> "" }
}

/**
 * Everything that can be eaten or used: an ingredient (kcal per 100 g given), or a made thing worked out from its
 * components: a recipe (method + standard batch), a dish, or a restaurant dish.
 */
data class Food(
    val id: String = newId(),
    val name: String,
    val kcalPer100: Double? = null,
    val notes: String = "",
    val kind: String = Kind.INGREDIENT,
    val items: List<Item> = emptyList(),
    /** Weighed after cooking, so water lost counts. Null = not weighed: the components' weights added up. */
    val finishedWeight: Double? = null,
    val steps: List<Step> = emptyList(),
    val source: String = "",
    val archived: Boolean = false,
    /** How many portions the whole thing makes (8 pies). */
    val makes: Double? = null,
    val portions: List<Portion> = emptyList(),
    val variations: List<Variation> = emptyList(),
    /** Restaurant dishes: where from. */
    val place: String = "",
    /**
     * Restaurant dishes: the kcal a chain publishes per portion. When set it is what the dish counts as, and the
     * breakdown (if any) is only a check; [finishedWeight] is then the portion's published weight, if known.
     */
    val statedKcal: Double? = null,
    /** The version this one replaced (Cassoulet v1 -> v2). */
    val previous: String? = null,
    /** Ingredients: its usual part in a ratio (flour, liquid, egg, fat, sugar...). */
    val role: String = "",
    /** Recipes: the ratio it follows. */
    val ratio: String? = null,
    /** Ingredients: a named product (Tyrrell's, Jason's) has its brand; produce (apples, whole milk) has none. */
    val brand: String = "",
    val barcode: String = "",
    /** Per 100 g, from the label or Open Food Facts: protein, fat, saturates, carbs, sugars, fibre, salt. */
    val nutrients: Map<String, Double> = emptyMap(),
) {
    val made get() = kind != Kind.INGREDIENT
    /** A named product rather than generic produce. */
    val product get() = kind == Kind.INGREDIENT && brand.isNotBlank()
    fun variation(id: String?) = id?.let { v -> variations.firstOrNull { it.id == v } }
    fun itemsFor(v: String?) = variation(v)?.items ?: items
    fun weighedFor(v: String?) = variation(v)?.finishedWeight ?: finishedWeight
}

/**
 * One log: whatever was eaten at one time, as many a day as you like. The [label] (breakfast, second breakfast...)
 * is cosmetic. Each item keeps the kcal it was logged with, so changing a food later never rewrites history.
 */
data class Entry(
    val id: String = newId(),
    val date: LocalDate,
    val items: List<Item> = emptyList(),
    /** Optional title, e.g. "dinner at Brea". */
    val name: String = "",
    val label: String = "",
    val place: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
) {
    /** Sum of the items that have a value; null when none do yet. */
    val kcal: Double? get() = Calc.mealKcal(items)
    val pending get() = items.isEmpty() || items.any { it.kcal == null }
    val title get() = name.ifBlank { items.joinToString(", ") { it.name }.ifBlank { "?" } }

    companion object {
        /** A log of one thing. */
        fun one(date: LocalDate, name: String, foodId: String? = null, grams: Double? = null, kcal: Double? = null, gramsText: String = "",
                id: String = newId(), notes: String = "", createdAt: Long = System.currentTimeMillis()) =
            Entry(id, date, listOf(Item(foodId, name, grams ?: 0.0, gramsText, kcal)), notes = notes, createdAt = createdAt)
    }
}

data class Weight(val id: String = newId(), val date: LocalDate, val kg: Double)

data class Exercise(
    val id: String = newId(), val date: LocalDate, val kind: String = "walk", val intensity: Int = 1,
    val minutes: Double? = null, val kcal: Double? = null, val km: Double? = null, val notes: String = "",
)

/**
 * A restaurant, cafe, shop or someone's house that meals and restaurant dishes are from. Meals and dishes refer to it
 * by [name]; [mapsUrl] ties it to one place on Google Maps (shared from the Maps app), [mapsName] is what Maps calls it.
 */
data class Place(
    val id: String = newId(), val name: String, val address: String = "", val mapsUrl: String = "", val mapsName: String = "",
    val notes: String = "",
    /** A chain's own website, "chainname.co.uk": where its logo comes from. */
    val website: String = "",
) {
    val linked get() = mapsUrl.isNotBlank()
}

data class DayNote(val id: String = newId(), val date: LocalDate, val text: String)

data class Use(val count: Int, val item: Item, val at: Long)

data class Data(
    val profile: Profile? = null,
    val foods: List<Food> = emptyList(),
    val entries: List<Entry> = emptyList(),
    val weights: List<Weight> = emptyList(),
    val exercises: List<Exercise> = emptyList(),
    val dayNotes: List<DayNote> = emptyList(),
    val ratios: List<Ratio> = emptyList(),
    val places: List<Place> = emptyList(),
) {
    val placeByName: Map<String, Place> by lazy { places.associateBy { it.name.trim().lowercase() } }
    fun place(name: String): Place? = placeByName[name.trim().lowercase()]
    val ratioById: Map<String, Ratio> by lazy { ratios.associateBy { it.id } }
    /** Every role any ratio uses, in a sensible order. */
    val roles: List<String> by lazy { ratios.flatMap { it.roles }.distinct() }
    /** How often each food is used inside recipes and dishes. */
    val componentUse: Map<String, Int> by lazy { foods.flatMap { f -> f.items.mapNotNull { it.foodId } }.groupingBy { it }.eachCount() }
    val foodById: Map<String, Food> by lazy { foods.associateBy { it.id } }
    val entriesByDate: Map<LocalDate, List<Entry>> by lazy { entries.groupBy { it.date } }
    private val per100Cache = HashMap<String, Double?>()

    /** kcal per 100 g; null when something inside has no value (or it loops back on itself). */
    fun per100(f: Food, variation: String? = null): Double? =
        synchronized(per100Cache) { per100Cache.getOrPut(f.id + "/" + variation) { Calc.per100(f, foodById, emptySet(), variation) } }

    val foodByName: Map<String, Food> by lazy { foods.filter { !it.archived }.associateBy { it.name.trim().lowercase() } }

    /** Old version -> the version that replaced it. */
    private val nextVersion: Map<String, String> by lazy { foods.mapNotNull { f -> f.previous?.let { it to f.id } }.toMap() }

    /** The newest version of a food. */
    fun latest(id: String): String { var x = id; var n = 0; while (n++ < 50) x = nextVersion[x] ?: return x; return x }

    fun dayKcal(d: LocalDate) = entriesByDate[d].orEmpty().sumOf { it.kcal ?: 0.0 }
    fun dayExercise(d: LocalDate) = exercises.filter { it.date == d }.sumOf { it.kcal ?: 0.0 }
    fun note(d: LocalDate) = dayNotes.firstOrNull { it.date == d }

    /** Foods by how much they are logged, with the last amount used: drives quick add. Old versions count for the newest. */
    val usage: Map<String, Use> by lazy {
        val m = HashMap<String, Use>()
        entries.sortedBy { it.createdAt }.forEach { e ->
            e.items.forEach { i ->
                val id = i.foodId?.let { latest(it) } ?: return@forEach
                m[id] = Use((m[id]?.count ?: 0) + 1, i, e.createdAt)
            }
        }
        m
    }

    /** How many meals were at each place (by lower-case name). */
    val visits: Map<String, Int> by lazy { entries.filter { it.place.isNotBlank() }.groupingBy { it.place.trim().lowercase() }.eachCount() }

    /** Every place name: saved places, and places named on restaurant dishes and meals; most visited first. */
    val placeNames: List<String> by lazy {
        val names = LinkedHashMap<String, String>()
        (places.map { it.name } + foods.filter { it.kind == Kind.RESTAURANT && !it.archived }.map { it.place } + entries.map { it.place })
            .map { it.trim() }.filter { it.isNotEmpty() }.forEach { names.putIfAbsent(it.lowercase(), it) }
        names.entries.sortedWith(compareByDescending<Map.Entry<String, String>> { visits[it.key] ?: 0 }
            .thenByDescending { k -> foods.count { it.kind == Kind.RESTAURANT && it.place.trim().lowercase() == k.key } }).map { it.value }
    }

    /** Foods that use [id] directly (in the standard list or a variation). */
    fun usersOf(id: String) = foods.filter { f -> f.id != id && (f.items.any { it.foodId == id } || f.variations.any { v -> v.items.any { it.foodId == id } }) }

    /** Ids of foods logged directly in a meal. */
    val logged: Set<String> by lazy { entries.flatMap { e -> e.items.mapNotNull { it.foodId } }.toSet() }

    /** True when [id], or anything made with it, is in the log: changing it would change what past meals were made of. */
    fun inHistory(id: String, seen: Set<String> = emptySet()): Boolean =
        id in logged || (id !in seen && usersOf(id).any { inHistory(it.id, seen + id) })

    /** True when [f] contains [id] somewhere inside it (so adding [f] to [id] would loop). */
    fun contains(f: Food, id: String, seen: Set<String> = emptySet()): Boolean {
        if (f.id == id) return true
        if (f.id in seen) return false
        return (f.items + f.variations.flatMap { it.items }).any { i -> i.foodId?.let { foodById[it] }?.let { contains(it, id, seen + f.id) } == true }
    }
}

/** One raw ingredient (or estimate) inside something eaten. */
data class Part(val key: String, val name: String, val grams: Double, val kcal: Double?)

object Calc {
    /**
     * Meal items still to fill in that the foods can now answer: a weight and a food (linked, or with exactly the item's name).
     * The sheet did this with its lookup formula; here it happens whenever the data changes. Only fills gaps, never changes a kcal.
     */
    fun fillIns(data: Data): List<Entry> = data.entries.filter { it.pending }.mapNotNull { e ->
        var changed = false
        val items = e.items.map { i ->
            if (i.kcal != null || (i.grams <= 0 && i.gramsText.isBlank())) return@map i
            val f = i.foodId?.let { data.foodById[it] } ?: data.foodByName[i.name.trim().lowercase()] ?: return@map i
            val p = data.per100(f, i.variation) ?: return@map i
            // "1 portion" of a dish that had no weight yet was saved as 0 g: work it out again now it has one
            val g = i.grams.takeIf { it > 0 } ?: Amount.grams(i.gramsText, f, i.variation)?.takeIf { it > 0 } ?: return@map i
            changed = true
            i.copy(foodId = f.id, grams = g, kcal = p * g / 100)
        }
        if (changed) e.copy(items = items) else null
    }

    fun mealKcal(items: List<Item>): Double? = items.mapNotNull { it.kcal }.takeIf { it.isNotEmpty() }?.sum()

    const val KCAL_PER_KG = 7700.0

    /** A portion's weight when nothing says what it weighs: published per-portion dishes are logged in portions. */
    const val UNWEIGHED_PORTION = 100.0

    /** A restaurant dish counted by the kcal the chain publishes, not by its breakdown. */
    fun published(f: Food) = f.kind == Kind.RESTAURANT && f.statedKcal != null

    /** False when a published dish's weight is unknown, so its portion "weighs" [UNWEIGHED_PORTION] g. */
    fun weightKnown(f: Food, variation: String? = null) = f.weighedFor(variation) != null || rawWeight(f, variation) > 0

    fun per100(f: Food, byId: Map<String, Food>, seen: Set<String>, variation: String? = null): Double? {
        if (!f.made) return f.kcalPer100
        if (published(f)) return f.statedKcal!! * 100 / weight(f, variation)
        val items = f.itemsFor(variation)
        if (f.id in seen || items.isEmpty()) return null
        val total = madeKcal(f, byId, seen + f.id, variation) ?: return null
        val w = weight(f, variation)
        return if (w > 0) total * 100 / w else null
    }

    /** Raw weight: the components added up. */
    fun rawWeight(f: Food, variation: String? = null) = f.itemsFor(variation).sumOf { it.grams }

    /** What the whole thing weighs when done: weighed after cooking, else the raw weight. */
    fun weight(f: Food, variation: String? = null) = f.weighedFor(variation) ?: rawWeight(f, variation).let { if (it <= 0 && published(f)) UNWEIGHED_PORTION else it }

    fun portion(f: Food, variation: String? = null): Double? = f.makes?.takeIf { it > 0 }?.let { weight(f, variation) / it }
        ?: if (f.kind == Kind.RESTAURANT) weight(f, variation) else null

    fun itemKcal(i: Item, byId: Map<String, Food>, seen: Set<String> = emptySet()): Double? {
        val food = i.foodId?.let { byId[it] } ?: return i.kcal
        return per100(food, byId, seen, i.variation)?.let { it * i.grams / 100 }
    }

    fun madeKcal(f: Food, byId: Map<String, Food>, seen: Set<String> = setOf(f.id), variation: String? = null): Double? {
        var t = 0.0
        for (i in f.itemsFor(variation)) t += itemKcal(i, byId, seen) ?: return null
        return t
    }

    /** Works backwards from [grams] of [f] to the raw ingredients in it, largest kcal first. */
    fun breakdown(data: Data, f: Food, grams: Double, variation: String? = null): List<Part> {
        val out = LinkedHashMap<String, Part>()
        fun add(p: Part) { val o = out[p.key]; out[p.key] = if (o == null) p else o.copy(grams = o.grams + p.grams, kcal = if (o.kcal == null || p.kcal == null) null else o.kcal + p.kcal) }
        fun walk(f: Food, g: Double, v: String?, seen: Set<String>) {
            if (!f.made || published(f)) { add(Part(f.id, f.name, g, per100(f, data.foodById, emptySet(), v)?.let { it * g / 100 })); return }
            if (f.id in seen) return
            val w = weight(f, v); if (w <= 0) return
            val k = g / w
            for (i in f.itemsFor(v)) {
                val sub = i.foodId?.let { data.foodById[it] }
                if (sub == null) add(Part("?" + i.name, i.name, i.grams * k, i.kcal?.times(k))) else walk(sub, i.grams * k, i.variation, seen + f.id)
            }
        }
        walk(f, grams, variation, emptySet())
        return out.values.sortedByDescending { it.kcal ?: Double.MAX_VALUE }
    }

    fun roleOf(i: Item, byId: Map<String, Food>): String = i.role ?: i.foodId?.let { byId[it] }?.role ?: ""

    /** A recipe's own proportions set beside the ratio it follows, scaled to the same total; [extras] are the parts outside it. */
    data class RatioCheck(val ratio: Ratio, val mine: List<Pair<String, Double>>, val extras: List<String>, val missing: List<String>) {
        fun text() = mine.joinToString(" : ") { (r, x) -> "$r ${frac(Math.round(x * 20) / 20.0)}" }
    }

    fun ratioCheck(data: Data, f: Food, variation: String? = null, items: List<Item> = f.itemsFor(variation)): RatioCheck? {
        val r = f.ratio?.let { data.ratioById[it] } ?: return null
        val grams = LinkedHashMap<String, Double>(); val extras = mutableListOf<String>()
        for (i in items) { val role = roleOf(i, data.foodById); if (role in r.roles) grams[role] = (grams[role] ?: 0.0) + i.grams else extras += i.name }
        val mineSum = grams.values.sum()
        val baseSum = r.parts.filter { it.role in grams }.sumOf { it.parts }
        val k = if (mineSum > 0) baseSum / mineSum else 0.0
        return RatioCheck(r, r.parts.map { it.role to (grams[it.role] ?: 0.0) * k }, extras, r.roles.filter { it !in grams })
    }

    /** The ingredient most used for a role, to start a recipe from a ratio with. */
    fun defaultFor(data: Data, role: String): Food? =
        data.foods.filter { !it.archived && !it.made && it.role == role }.maxByOrNull { (data.componentUse[it.id] ?: 0) * 1000 + (data.usage[it.id]?.count ?: 0) }

    /** A batch of [total] grams in the ratio's proportions, one ingredient per role (swap them after). */
    fun fromRatio(data: Data, r: Ratio, total: Double): List<Item> {
        val sum = r.parts.sumOf { it.parts }
        return r.parts.map { p ->
            val f = defaultFor(data, p.role)
            Item(f?.id, f?.name ?: p.role, Math.round(total * p.parts / sum * 10) / 10.0, role = if (f == null) p.role else null)
        }
    }

    /** "Cassoulet" -> "Cassoulet v2", "Cassoulet v2" -> "Cassoulet v3". */
    private val versionRe = Regex("""\s+v(\d+)$""")
    fun baseName(n: String) = n.trim().replace(versionRe, "")
    fun versionOf(n: String) = versionRe.find(n.trim())?.groupValues?.get(1)?.toInt() ?: 1

    /**
     * Saving a made food. If what it is made of changed and it (or something made with it) is in the log, the old one
     * stays as it was for history and the change becomes a new version (Cassoulet v2); things made with the old one
     * move to the new one the same way. Otherwise it is changed in place. Returns the records to save.
     */
    fun saveMade(data: Data, f: Food): List<Food> {
        val old = data.foodById[f.id] ?: return listOf(f)
        fun recipeOf(x: Food) = listOf(x.items, x.finishedWeight, x.makes, x.variations.map { it.items to it.finishedWeight }, x.kcalPer100)
        if (recipeOf(old) == recipeOf(f) || !data.inHistory(old.id)) return listOf(f)
        val n = versionOf(old.name) + 1
        val next = f.copy(id = newId(), name = "${baseName(f.name)} v$n", previous = old.id, archived = false)
        val oldKept = old.copy(archived = true, name = if (versionRe.containsMatchIn(old.name)) old.name else "${old.name.trim()} v1")
        val out = mutableListOf(oldKept, next)
        val moved = data.copy(foods = data.foods.map { if (it.id == old.id) oldKept else it } + next)
        data.usersOf(old.id).filter { !it.archived }.forEach { u ->
            fun swap(items: List<Item>) = items.map { if (it.foodId == old.id) it.copy(foodId = next.id, name = next.name) else it }
            val u2 = u.copy(items = swap(u.items), variations = u.variations.map { it.copy(items = swap(it.items)) })
            out += saveMade(moved, u2)
        }
        return out
    }

    fun ageOn(p: Profile, d: LocalDate): Double? = p.birthDate?.let { ChronoUnit.DAYS.between(it, d) / 365.25 }

    /** Mifflin-St Jeor. */
    fun bmr(p: Profile, kg: Double, d: LocalDate): Double? {
        val h = p.heightCm ?: return null
        val age = ageOn(p, d) ?: return null
        return 10 * kg + 6.25 * h - 5 * age + if (p.sex == "female") -161 else 5
    }

    fun weightOn(data: Data, d: LocalDate): Double? =
        (data.weights.lastOrNull { !it.date.isAfter(d) } ?: data.weights.firstOrNull())?.kg

    /** The sheet's rule: average exercise kcal over the 8 days up to and including [d], divided by 7. */
    fun exerciseAllowance(data: Data, d: LocalDate) =
        data.exercises.filter { !it.date.isBefore(d.minusDays(7)) && !it.date.isAfter(d) }.sumOf { it.kcal ?: 0.0 } / 7

    fun formulaTarget(data: Data, d: LocalDate): Double? {
        val p = data.profile ?: return null
        val kg = weightOn(data, d) ?: return null
        return bmr(p, kg, d)?.let { it * p.activityFactor + exerciseAllowance(data, d) }
    }

    data class Learned(val maintenance: Double, val avgIntake: Double, val kgPerWeek: Double, val intakeDays: Int, val weighIns: Int, val from: LocalDate, val to: LocalDate)

    /**
     * Real maintenance from what was eaten and what the scales did: average intake minus the energy in the weight change.
     * Uses complete days (logged, nothing left to fill in) in the [days] before [d], and the weight trend over the same span.
     */
    fun learned(data: Data, d: LocalDate, days: Long = 28): Learned? {
        val from = d.minusDays(days); val to = d.minusDays(1)
        val intake = (0 until days).map { from.plusDays(it) }.mapNotNull { day ->
            val es = data.entriesByDate[day].orEmpty()
            if (es.isEmpty() || es.any { it.pending }) null else es.sumOf { it.kcal ?: 0.0 }
        }
        if (intake.size < days / 2) return null
        var ws = data.weights.filter { !it.date.isBefore(from) && !it.date.isAfter(to) }
        if (ws.size < 3) ws = data.weights.filter { !it.date.isBefore(d.minusDays(days * 2)) && !it.date.isAfter(to) }
        if (ws.size < 3 || ChronoUnit.DAYS.between(ws.first().date, ws.last().date) < 14) return null
        val slope = slopePerDay(ws)
        val avg = intake.average()
        return Learned(avg - slope * KCAL_PER_KG, avg, slope * 7, intake.size, ws.size, from, to)
    }

    /** Least-squares kg per day. */
    fun slopePerDay(ws: List<Weight>): Double {
        val x0 = ws.first().date
        val xs = ws.map { ChronoUnit.DAYS.between(x0, it.date).toDouble() }; val ys = ws.map { it.kg }
        val mx = xs.average(); val my = ys.average()
        val num = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) }
        val den = xs.sumOf { (it - mx) * (it - mx) }
        return if (den == 0.0) 0.0 else num / den
    }

    data class Target(val kcal: Double, val how: String)

    fun target(data: Data, d: LocalDate): Target? {
        val p = data.profile ?: return null
        val goal = p.goalKcalPerDay
        if (p.targetMode == "adaptive") learned(data, d)?.let { return Target(it.maintenance + goal, "learned") }
        return formulaTarget(data, d)?.let { Target(it + goal, "formula") }
    }

    /**
     * Smoothed weight, one point per day from the first weigh-in to [until]: an exponential moving average that moves 10%
     * per day of time, so a weigh-in after a week's gap counts for 1 - 0.9^7 = 52% and sparse weigh-ins don't lag behind.
     */
    fun trend(ws: List<Weight>, until: LocalDate): List<Pair<LocalDate, Double>> {
        if (ws.isEmpty()) return emptyList()
        val byDay = ws.groupBy { it.date }.mapValues { e -> e.value.map { it.kg }.average() }
        val out = ArrayList<Pair<LocalDate, Double>>()
        var t = ws.first().kg
        var day = ws.first().date
        var last = day
        while (!day.isAfter(until)) {
            byDay[day]?.let { v ->
                val gap = ChronoUnit.DAYS.between(last, day).coerceAtLeast(1).toDouble()
                t += (1 - Math.pow(0.9, gap)) * (v - t); last = day
            }
            out += day to t
            day = day.plusDays(1)
        }
        return out
    }
}

/** Arithmetic the way the sheet allowed it in a cell: "199-59", "2*1/2", "120/5", "(80+95)*0.5", "½". */
object Expr {
    fun eval(s: String): Double? {
        val t = s.trim().removePrefix("=").replace(',', '.').replace('x', '*').replace('×', '*').replace(" ", "")
            .replace("½", "(1/2)").replace("¼", "(1/4)").replace("¾", "(3/4)").replace("⅓", "(1/3)").replace(Regex("""(\d)\("""), "$1+(")
        if (t.isEmpty()) return null
        return try { P(t).run { val v = sum(); if (i != t.length) null else v } } catch (_: Exception) { null }
    }

    private class P(val s: String) {
        var i = 0
        fun sum(): Double { var v = prod(); while (i < s.length && (s[i] == '+' || s[i] == '-')) { val op = s[i++]; val r = prod(); v = if (op == '+') v + r else v - r }; return v }
        fun prod(): Double { var v = unary(); while (i < s.length && (s[i] == '*' || s[i] == '/')) { val op = s[i++]; val r = unary(); v = if (op == '*') v * r else v / r }; return v }
        fun unary(): Double = if (i < s.length && s[i] == '-') { i++; -unary() } else atom()
        fun atom(): Double {
            if (s[i] == '(') { i++; val v = sum(); require(s[i++] == ')'); return v }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            require(i > st)
            return s.substring(st, i).toDouble()
        }
    }

    /** "199-59" stays as typed so it can be checked later; a plain number needs no record. */
    fun keep(s: String): String = s.trim().removePrefix("=").let { if (it.toDoubleOrNull() != null) "" else it }
}

/**
 * An amount typed for a food: grams ("200", "199-59", "200 g") or portions ("2 slices", "½ pie", "1 portion").
 * Portions come from the food's named portions, or "portion" = the whole thing / how many it makes.
 */
object Amount {
    private val re = Regex("""^([0-9\s.,/()+\-*½¼¾⅓]*)\s*(\D.*)?$""")

    fun grams(text: String, f: Food?, variation: String? = null): Double? {
        val t = text.trim().replace(Regex("""^(?:a\s+)?half\b""", RegexOption.IGNORE_CASE), "½").replace(Regex("""^an?\s+""", RegexOption.IGNORE_CASE), "1 ")
        if (t.isEmpty()) return null
        if (t == "½") return grams("½ portion", f, variation)
        Expr.eval(t)?.let { return it }
        val m = re.find(t) ?: return null
        val n = m.groupValues[1].ifBlank { "1" }.let { Expr.eval(it) } ?: return null
        val unit = m.groupValues[2].lowercase().trim()
        if (unit in listOf("g", "gr", "gram", "grams")) return n
        if (f == null) return null
        fun same(a: String) = a.lowercase().trim().let { it == unit || it + "s" == unit || it + "es" == unit || it == unit + "s" }
        f.portions.firstOrNull { same(it.name) }?.let { return n * it.grams }
        val p = Calc.portion(f, variation)
        if (p != null && (unit in listOf("portion", "portions", "serving", "servings", "piece", "pieces", "plate", "plates", "whole") || same(Calc.baseName(f.name)) ||
                Calc.baseName(f.name).lowercase().split(" ").any { w -> w.length > 2 && same(w) })) return n * p
        if (f.made && unit in listOf("batch", "pot", "all", "whole batch")) return n * Calc.weight(f, variation)
        return null
    }

    /** The units [f] can be measured in, for hints. */
    fun units(f: Food, variation: String? = null): List<String> =
        f.portions.map { "${it.name} = ${num(it.grams)} g" } +
            listOfNotNull(Calc.portion(f, variation)?.let { if (Calc.weightKnown(f, variation)) "portion = ${num(it)} g" else "portion" })
}

fun num(x: Double, dp: Int = 0): String =
    if (dp == 0 || x == x.roundToInt().toDouble()) x.roundToInt().toString() else "%.${dp}f".format(x).trimEnd('0').trimEnd('.')

fun kcal(x: Double?) = x?.let { "%,d".format(it.roundToInt()) } ?: "?"

/**
 * Turns a typed or spoken list into meal items: "cannellini cassoulet 227 g, sausage 57 g. cabbage 157 g" or
 * "spicy chicken burger, large fries, 3 and 1/2 nuggets" or "I had 300g of roasted cabbage cassoulet for dinner".
 * Splits on commas, semicolons, new lines and full stops, picks out "227 g" and "450 kcal", links each name to one of
 * your foods when it clearly matches, and picks out "for dinner" as the label.
 */
object ListParser {
    private val gramsRe = Regex("""(\d+(?:[.,]\d+)?)\s*(?:g|gr|grams?)\b""", RegexOption.IGNORE_CASE)
    private val kcalRe = Regex("""(\d+(?:[.,]\d+)?)\s*(?:kcal|cal|calories)\b""", RegexOption.IGNORE_CASE)
    private val bareRe = Regex("""(?<=\s)(\d+(?:[.,]\d+)?)\s*$""")
    private val labelRe = Regex("""\s*\b(?:for|at)\s+(?:my\s+|a\s+)?((?:second\s+)?(?:breakfast|brunch|lunch|dinner|tea|supper|snack|elevenses))\b""", RegexOption.IGNORE_CASE)
    private val leadRe = Regex("""^\s*(?:(?:today|yesterday|this morning|tonight)\s+)?(?:i\s+)?(?:had|ate)\s+""", RegexOption.IGNORE_CASE)

    data class Parsed(val label: String?, val items: List<Item>)

    fun parseMeal(text: String, data: Data): Parsed {
        val label = labelRe.find(text)?.groupValues?.get(1)?.lowercase()
        return Parsed(label, parse(text.replace(labelRe, " "), data))
    }

    fun parse(text: String, data: Data): List<Item> =
        text.split(Regex("""[,;\n]|\.(?!\d)""")).map { it.trim() }.filter { it.isNotEmpty() }.map { part0 ->
            val part = part0.replace(leadRe, "")
            val k = kcalRe.find(part)?.groupValues?.get(1)?.replace(',', '.')?.toDouble()
            // a number at the end with no unit is grams, as in the sheet: "panettone 123"
            val bare = if (gramsRe.containsMatchIn(part) || k != null) null else bareRe.find(part)
            val g = gramsRe.find(part)?.groupValues?.get(1)?.replace(',', '.')?.toDouble() ?: bare?.groupValues?.get(1)?.replace(',', '.')?.toDouble()
            val name = part.replace(gramsRe, " ").replace(kcalRe, " ").let { if (bare != null) it.replace(bareRe, " ") else it }.replace(Regex("""\s+"""), " ").trim()
                .removeSuffix(" of").removePrefix("of ").trim().ifEmpty { "?" }
            val f = match(name, data)
            val per100 = f?.let { data.per100(it) }
            Item(f?.id, f?.name ?: name, g ?: 0.0, "", k ?: if (g != null && per100 != null) per100 * g / 100 else null)
        }

    /** The food with exactly this name, or its singular or plural. */
    fun exact(name: String, data: Data): Food? {
        val n = name.lowercase().trim()
        return data.foodByName[n] ?: data.foodByName[n.removeSuffix("s")] ?: data.foodByName[n + "s"]
    }

    /** Exact name, then singular/plural, then the most used food whose name contains every word. */
    fun match(name: String, data: Data): Food? {
        val n = name.lowercase().trim()
        if (n == "?") return null
        exact(n, data)?.let { return it }
        val words = Search.words(n).filter { it.length > 2 }
        if (words.isEmpty()) return Matcher.decide(n, data).food
        return data.foods.filter { f -> !f.archived && words.all { w -> Search.key(f.name).contains(w) } }
            .maxWithOrNull(compareBy<Food> { data.usage[it.id]?.count ?: 0 }.thenByDescending { -it.name.length })
            ?: Matcher.decide(n, data).food
    }
}
