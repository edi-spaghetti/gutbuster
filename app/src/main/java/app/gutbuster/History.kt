package app.gutbuster

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter

/**
 * Item names follow their food: saving foods under new names renames them in the log and in the recipes that use them.
 * Kcal already logged are not touched (see [moveLogged] to work them out again).
 */
fun followRenames(data: Data, saved: List<Food>): List<Any> {
    // "Cassoulet" kept as "Cassoulet v1" when a new version is made is not a rename: past meals keep their name
    val names = saved.mapNotNull { f -> data.foodById[f.id]?.takeIf { Calc.baseName(it.name) != Calc.baseName(f.name) }?.let { f.id to f.name } }.toMap()
    if (names.isEmpty()) return saved
    fun fix(items: List<Item>) = items.map { i -> i.foodId?.let(names::get)?.let { i.copy(name = it) } ?: i }
    fun fix(f: Food) = f.copy(items = fix(f.items), variations = f.variations.map { it.copy(items = fix(it.items)) })
    val ids = saved.map { it.id }.toSet()
    return saved.map(::fix) +
        data.foods.filter { it.id !in ids }.mapNotNull { f -> fix(f).takeIf { it != f } } +
        data.entries.filter { e -> e.items.any { it.foodId in names } }.map { it.copy(items = fix(it.items)) }
}

/**
 * What changes when [f] is deleted: past meals keep its name and the kcal they were logged with, and recipes and
 * dishes made with it keep it as a fixed estimate (its kcal for that amount), so no total changes.
 */
fun unlinkFood(data: Data, f: Food): List<Any> {
    fun fix(items: List<Item>) = items.map { i ->
        if (i.foodId != f.id) i else i.copy(foodId = null, variation = null, kcal = i.kcal ?: data.per100(f, i.variation)?.let { it * i.grams / 100 })
    }
    return data.usersOf(f.id).map { u -> u.copy(items = fix(u.items), variations = u.variations.map { it.copy(items = fix(it.items)) }) } +
        data.mealsWith(f.id).map { it.copy(items = fix(it.items)) }
}

/** The logged meals with [id] in them, newest first. */
fun Data.mealsWith(id: String) = entries.filter { e -> e.items.any { it.foodId == id } }.sortedByDescending { it.date }

/** The kcal of [grams] of [to] (its [variation]), or null when it has no value yet. */
fun Data.kcalOf(to: Food, variation: String?, grams: Double) = per100(to, variation)?.let { it * grams / 100 }

/**
 * Past meals that were really something else: in the meals [entryIds], [from] becomes [to] (or its [variation]), same amount,
 * kcal worked out again from [to]. Moving a food to itself just works the kcal out again.
 */
fun moveLogged(data: Data, from: String, to: Food, variation: String?, entryIds: Set<String>): List<Entry> =
    data.entries.filter { it.id in entryIds }.map { e ->
        e.copy(items = e.items.map { i ->
            if (i.foodId != from) i else i.copy(foodId = to.id, name = to.name, variation = variation, kcal = data.kcalOf(to, variation, i.grams), role = null)
        })
    }

/** "In your log: 14 meals, last Mon 15 Dec" on a food's page, opening [MoveLogForm]. */
@Composable
fun PastMealsLink(data: Data, f: Food, nav: Nav) {
    val logged = data.mealsWith(f.id)
    if (logged.isNotEmpty()) Text("In your log: ${plural(logged.size, "meal")}, last ${dayLabel(logged.first().date)}. Move or recalculate past meals ›",
        Modifier.fillMaxWidth().clickable { nav.open(Page.MoveLog(f.id)) }.padding(vertical = 6.dp).testTag("pastmeals"),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
}

private val LongDay = DateTimeFormatter.ofPattern("EEE d MMM yyyy")

/** Every meal [f] was logged in, to move some or all of them to another food (a named product, a recipe, a variation). */
@Composable
fun MoveLogForm(data: Data, f: Food, save: (List<Entry>) -> Unit, nav: Nav) {
    val meals = remember(data) { data.mealsWith(f.id) }
    var picked by remember { mutableStateOf(meals.map { it.id }.toSet()) }
    var target by remember { mutableStateOf<Food?>(null) }
    var variation by remember { mutableStateOf<String?>(null) }
    val t = target
    fun grams(e: Entry) = e.items.filter { it.foodId == f.id }.sumOf { it.grams }
    fun now(e: Entry) = e.items.filter { it.foodId == f.id }.mapNotNull { it.kcal }.takeIf { it.isNotEmpty() }?.sum()
    fun after(e: Entry) = t?.let { data.kcalOf(it, variation, grams(e)) }
    val chosen = meals.filter { it.id in picked }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        FormTop("Past meals with ${f.name}", nav.close) {
            TextButton({ save(moveLogged(data, f.id, t!!, variation, picked)) }, Modifier.testTag("domove"), enabled = t != null && picked.isNotEmpty()) {
                Text(if (t?.id == f.id && variation == null) "Recalculate" else "Move")
            }
        }
        LazyColumn(Modifier.weight(1f).testTag("movelog"), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Text("Tick the meals that were really something else, e.g. a named product or a variation, and pick what. " +
                    "Amounts stay the same; kcal are worked out again from the new food. Pick ${f.name} itself to redo the kcal with its value now.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (t == null) FoodPicker(data, null, pick = { target = it; variation = null }, cancel = nav.close, start = f.name, title = "Move them to")
                else {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("→ " + foodLabel(t) + "  ·  ${kcal(data.per100(t, variation))}/100g", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        TextButton({ target = null }) { Text("Change") }
                    }
                    if (t.variations.isNotEmpty()) LazyRow {
                        item { FilterChip(variation == null, { variation = null }, { Text("standard") }, Modifier.padding(end = 6.dp)) }
                        items(t.variations) { v -> FilterChip(variation == v.id, { variation = v.id }, { Text(v.name) }, Modifier.padding(end = 6.dp)) }
                    }
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${chosen.size} of ${plural(meals.size, "meal")}" + (t?.let {
                        " · ${kcal(chosen.mapNotNull(::now).sum())} → ${kcal(chosen.mapNotNull(::after).sum())} kcal" } ?: ""),
                        Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton({ picked = meals.map { it.id }.toSet() }) { Text("All") }
                    TextButton({ picked = emptySet() }) { Text("None") }
                }
                HorizontalDivider()
            }
            items(meals, key = { it.id }) { e ->
                val on = e.id in picked
                Row(Modifier.fillMaxWidth().clickable { picked = if (on) picked - e.id else picked + e.id }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null)
                    Column(Modifier.weight(1f)) {
                        Text(LongDay.format(e.date) + if (e.place.isNotBlank()) " · ${e.place}" else "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (e.items.size > 1 || e.name.isNotBlank()) Text(e.title, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${num(grams(e))} g · ${kcal(now(e))}" + (if (t != null && on) " → ${kcal(after(e))}" else ""), style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
            }
        }
    }
}
