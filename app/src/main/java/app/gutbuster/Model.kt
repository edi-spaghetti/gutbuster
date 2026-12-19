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

/** One ingredient line in a recipe. [kcal] is only set when the line has no food to look up (a one-off). */
data class Item(val foodId: String?, val name: String, val grams: Double, val gramsText: String = "", val kcal: Double? = null)

/** A cooking step: which recipe lines it uses (indexes into the recipe's items) and an optional picture file. */
data class Step(val text: String, val items: List<Int> = emptyList(), val image: String? = null)

/** An ingredient (kcal per 100 g given) or a recipe (worked out from its items). */
data class Food(
    val id: String = newId(),
    val name: String,
    val kcalPer100: Double? = null,
    val notes: String = "",
    val recipe: Boolean = false,
    val items: List<Item> = emptyList(),
    /** Cooked weight of the whole recipe. Null = the items' weights added up. */
    val finishedWeight: Double? = null,
    val steps: List<Step> = emptyList(),
    val source: String = "",
    val archived: Boolean = false,
)

/** A food log line. kcal is worked out when it is saved and then kept, so editing a food later never rewrites history. */
data class Entry(
    val id: String = newId(),
    val date: LocalDate,
    val name: String,
    val foodId: String? = null,
    val grams: Double? = null,
    val gramsText: String = "",
    val kcal: Double? = null,
    /** "food" = worked out from the food, "given" = typed in (restaurant, packet), "pending" = fill in later. */
    val kcalSource: String = if (kcal == null) "pending" else "given",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** A meal of several things (a restaurant dinner, a plate): each item keeps its own kcal; [kcal] is their sum so far. */
    val items: List<Item> = emptyList(),
) {
    val pending get() = kcal == null || items.any { it.kcal == null }
    val meal get() = items.isNotEmpty()
}

data class Weight(val id: String = newId(), val date: LocalDate, val kg: Double)

data class Exercise(
    val id: String = newId(), val date: LocalDate, val kind: String = "walk", val intensity: Int = 1,
    val minutes: Double? = null, val kcal: Double? = null, val km: Double? = null, val notes: String = "",
)

data class DayNote(val id: String = newId(), val date: LocalDate, val text: String)

data class Data(
    val profile: Profile? = null,
    val foods: List<Food> = emptyList(),
    val entries: List<Entry> = emptyList(),
    val weights: List<Weight> = emptyList(),
    val exercises: List<Exercise> = emptyList(),
    val dayNotes: List<DayNote> = emptyList(),
) {
    val foodById: Map<String, Food> by lazy { foods.associateBy { it.id } }
    val entriesByDate: Map<LocalDate, List<Entry>> by lazy { entries.groupBy { it.date } }
    private val per100Cache = HashMap<String, Double?>()

    /** kcal per 100 g; null when a recipe has an ingredient without a value (or loops back on itself). */
    fun per100(f: Food): Double? = per100Cache.getOrPut(f.id) { Calc.per100(f, foodById, emptySet()) }

    val foodByName: Map<String, Food> by lazy { foods.filter { !it.archived }.associateBy { it.name.trim().lowercase() } }

    fun dayKcal(d: LocalDate) = entriesByDate[d].orEmpty().sumOf { it.kcal ?: 0.0 }
    fun dayExercise(d: LocalDate) = exercises.filter { it.date == d }.sumOf { it.kcal ?: 0.0 }
    fun note(d: LocalDate) = dayNotes.firstOrNull { it.date == d }

    /** Foods by how much they are used, most recent first: drives quick add. */
    val usage: Map<String, Pair<Int, Entry>> by lazy {
        val m = HashMap<String, Pair<Int, Entry>>()
        entries.sortedBy { it.createdAt }.forEach { e ->
            val id = e.foodId ?: return@forEach
            m[id] = ((m[id]?.first ?: 0) + 1) to e
        }
        m
    }
}

object Calc {
    /**
     * Entries still to fill in that the foods can now answer: a weight and a food (linked, or with exactly the entry's name).
     * The sheet did this with its lookup formula; here it happens whenever the data changes. Only fills gaps, never changes a kcal.
     */
    fun fillIns(data: Data): List<Entry> = data.entries.filter { it.pending }.mapNotNull { e ->
        fun find(id: String?, name: String) = id?.let { data.foodById[it] } ?: data.foodByName[name.trim().lowercase()]
        if (!e.meal) {
            val f = find(e.foodId, e.name) ?: return@mapNotNull null
            val g = e.grams ?: return@mapNotNull null
            val p = data.per100(f) ?: return@mapNotNull null
            e.copy(foodId = f.id, kcal = p * g / 100, kcalSource = "food")
        } else {
            var changed = false
            val items = e.items.map { i ->
                if (i.kcal != null || i.grams <= 0) return@map i
                val f = find(i.foodId, i.name) ?: return@map i
                val p = data.per100(f) ?: return@map i
                changed = true
                i.copy(foodId = f.id, kcal = p * i.grams / 100)
            }
            if (!changed) null else e.copy(items = items, kcal = mealKcal(items))
        }
    }

    /** Sum of the items that have a value; null when none do yet. */
    fun mealKcal(items: List<Item>): Double? = items.mapNotNull { it.kcal }.takeIf { it.isNotEmpty() }?.sum()

    const val KCAL_PER_KG = 7700.0

    fun per100(f: Food, byId: Map<String, Food>, seen: Set<String>): Double? {
        if (!f.recipe) return f.kcalPer100
        if (f.id in seen || f.items.isEmpty()) return null
        val total = recipeKcal(f, byId, seen + f.id) ?: return null
        val w = recipeWeight(f)
        return if (w > 0) total * 100 / w else null
    }

    fun recipeWeight(f: Food) = f.finishedWeight ?: f.items.sumOf { it.grams }

    fun itemKcal(i: Item, byId: Map<String, Food>, seen: Set<String> = emptySet()): Double? {
        val food = i.foodId?.let { byId[it] } ?: return i.kcal
        return per100(food, byId, seen)?.let { it * i.grams / 100 }
    }

    fun recipeKcal(f: Food, byId: Map<String, Food>, seen: Set<String> = setOf(f.id)): Double? {
        var t = 0.0
        for (i in f.items) t += itemKcal(i, byId, seen) ?: return null
        return t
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

/** Arithmetic the way the sheet allowed it in a cell: "199-59", "2*1/2", "120/5", "(80+95)*0.5". */
object Expr {
    fun eval(s: String): Double? {
        val t = s.trim().removePrefix("=").replace(',', '.').replace('x', '*').replace('×', '*').replace(" ", "")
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

fun num(x: Double, dp: Int = 0): String =
    if (dp == 0 || x == x.roundToInt().toDouble()) x.roundToInt().toString() else "%.${dp}f".format(x).trimEnd('0').trimEnd('.')

fun kcal(x: Double?) = x?.let { "%,d".format(it.roundToInt()) } ?: "?"

/**
 * Turns a typed or spoken list into meal items: "cannellini cassoulet 227 g, sausage 57 g. cabbage 157 g" or
 * "spicy chicken burger, large fries, 3 and 1/2 nuggets". Splits on commas, semicolons, new lines and full stops,
 * picks out "227 g" and "450 kcal", and links each name to one of your foods when it clearly matches.
 */
object ListParser {
    private val gramsRe = Regex("""(\d+(?:[.,]\d+)?)\s*(?:g|gr|grams?)\b""", RegexOption.IGNORE_CASE)
    private val kcalRe = Regex("""(\d+(?:[.,]\d+)?)\s*(?:kcal|cal|calories)\b""", RegexOption.IGNORE_CASE)

    fun parse(text: String, data: Data): List<Item> =
        text.split(Regex("""[,;\n]|\.(?!\d)""")).map { it.trim() }.filter { it.isNotEmpty() }.map { part ->
            val g = gramsRe.find(part)?.groupValues?.get(1)?.replace(',', '.')?.toDouble()
            val k = kcalRe.find(part)?.groupValues?.get(1)?.replace(',', '.')?.toDouble()
            val name = part.replace(gramsRe, " ").replace(kcalRe, " ").replace(Regex("""\s+"""), " ").trim()
                .removeSuffix(" of").removePrefix("of ").trim().ifEmpty { "?" }
            val f = match(name, data)
            val per100 = f?.let { data.per100(it) }
            Item(f?.id, f?.name ?: name, g ?: 0.0, "", k ?: if (g != null && per100 != null) per100 * g / 100 else null)
        }

    /** Exact name, then singular/plural, then the most used food whose name contains every word. */
    fun match(name: String, data: Data): Food? {
        val n = name.lowercase().trim()
        if (n == "?") return null
        data.foodByName[n]?.let { return it }
        data.foodByName[n.removeSuffix("s")]?.let { return it }
        data.foodByName[n + "s"]?.let { return it }
        val words = n.split(" ").filter { it.length > 2 }
        if (words.isEmpty()) return null
        return data.foods.filter { f -> !f.archived && words.all { w -> f.name.lowercase().contains(w) } }
            .maxWithOrNull(compareBy<Food> { data.usage[it.id]?.first ?: 0 }.thenByDescending { -it.name.length })
    }
}
