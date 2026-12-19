package app.gutbuster

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

val Amber = Color(0xFFB7791F)
private val DayFmt = DateTimeFormatter.ofPattern("EEE d MMM")

fun dayLabel(d: LocalDate, today: LocalDate = LocalDate.now()) = when (d) {
    today -> "Today"; today.minusDays(1) -> "Yesterday"; today.plusDays(1) -> "Tomorrow"; else -> d.format(DayFmt)
}

@Composable
fun DayBar(day: LocalDate, setDay: (LocalDate) -> Unit, allowFuture: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ setDay(day.minusDays(1)) }) { Text("‹", fontSize = 26.sp) }
        Text(dayLabel(day), Modifier.weight(1f).clickable { setDay(LocalDate.now()) }, style = MaterialTheme.typography.titleLarge,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        TextButton({ setDay(day.plusDays(1)) }, enabled = allowFuture || day.isBefore(LocalDate.now())) { Text("›", fontSize = 26.sp) }
    }
}

@Composable
fun TodayScreen(data: Data, day: LocalDate, setDay: (LocalDate) -> Unit, save: (List<Any>) -> Unit, delete: (Any) -> Unit, nav: Nav) {
    val entries = data.entriesByDate[day].orEmpty()
    val eaten = entries.sumOf { it.kcal ?: 0.0 }
    val target = Calc.target(data, day)
    val moved = data.dayExercise(day)
    val pending = entries.count { it.pending }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("today"), contentPadding = PaddingValues(bottom = 88.dp)) {
            item { DayBar(day, setDay) }
            item {
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(kcal(eaten), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                            Text(" kcal eaten", Modifier.padding(bottom = 6.dp))
                        }
                        if (target != null) {
                            val left = target.kcal - eaten
                            LinearProgressIndicator(progress = { (eaten / target.kcal).toFloat().coerceIn(0f, 1f) },
                                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                color = if (left < 0) Amber else MaterialTheme.colorScheme.primary)
                            Text(if (left >= 0) "${kcal(left)} left of ${kcal(target.kcal)}" else "${kcal(-left)} over ${kcal(target.kcal)}",
                                fontWeight = FontWeight.SemiBold)
                            Text(if (target.how == "learned") "Target learned from your intake and weight trend" else "Target from height, weight, age and exercise",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else Text("Add your profile in More to see a target", style = MaterialTheme.typography.bodySmall)
                        if (moved > 0) Text("🏃 ${kcal(moved)} kcal exercise", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
                        if (pending > 0) Text("$pending to fill in: the total is missing them", Modifier.padding(top = 4.dp), color = Amber,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item { DayNoteRow(data, day, save, delete) }
            items(entries, key = { it.id }) { e -> EntryRow(e) { nav.open(Page.AddEntry(day, e)) } }
            if (entries.isEmpty()) item { Text("Nothing logged.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        ExtendedFloatingActionButton({ nav.open(Page.AddEntry(day)) }, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Text("＋ Add food") }
    }
}

@Composable
fun EntryRow(e: Entry, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(if (e.meal) e.items.joinToString(", ") { it.name } else null,
                e.grams?.let { "${num(it, 1)} g" }, e.notes.ifBlank { null }).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when {
            e.kcal == null -> Text("fill in", color = Amber, fontWeight = FontWeight.SemiBold)
            e.pending -> Text("${kcal(e.kcal)} + ?", color = Amber, fontWeight = FontWeight.SemiBold)
            else -> Text(kcal(e.kcal), fontWeight = FontWeight.SemiBold)
        }
    }
    HorizontalDivider()
}

@Composable
fun DayNoteRow(data: Data, day: LocalDate, save: (List<Any>) -> Unit, delete: (Any) -> Unit) {
    val note = data.note(day)
    var editing by remember(day) { mutableStateOf(false) }
    var text by remember(day, note) { mutableStateOf(note?.text ?: "") }
    if (editing) Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(text, { text = it }, Modifier.weight(1f), label = { Text("Day note") }, singleLine = true)
        TextButton({
            if (text.isBlank()) note?.let(delete) else save(listOf(note?.copy(text = text.trim()) ?: DayNote(date = day, text = text.trim())))
            editing = false
        }) { Text("Save") }
    } else Text(note?.let { "📝 ${it.text}" } ?: "＋ day note", Modifier.fillMaxWidth().clickable { editing = true }.padding(vertical = 6.dp),
        color = if (note == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyMedium)
}

/** Foods to offer for [q]: recently used when empty, otherwise name matches (starts-with first), most used first. */
fun suggestions(data: Data, q: String, recipesOnly: Boolean = false, limit: Int = 40): List<Food> {
    val live = data.foods.filter { !it.archived && (!recipesOnly || it.recipe) }
    val t = q.trim().lowercase()
    if (t.isEmpty()) return data.usage.entries.sortedByDescending { it.value.second.createdAt }.mapNotNull { data.foodById[it.key] }
        .filter { it in live }.take(limit)
    val use = { f: Food -> data.usage[f.id]?.first ?: 0 }
    return live.filter { it.name.lowercase().contains(t) }
        .sortedWith(compareBy<Food> { !it.name.lowercase().startsWith(t) }.thenByDescending(use).thenBy { it.name.length }).take(limit)
}

@Composable
fun FormTop(title: String, cancel: () -> Unit, action: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(cancel) { Text("‹ Back") }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        action()
    }
}

@Composable
fun AmountField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, suffix: String = "") {
    val v = Expr.eval(value)
    OutlinedTextField(value, onChange, modifier, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        isError = value.isNotBlank() && v == null,
        supportingText = { if (value.isNotBlank() && Expr.keep(value).isNotEmpty() && v != null) Text("= ${num(v, 1)}$suffix") })
}

@Composable
fun EntryForm(data: Data, date0: LocalDate, entry: Entry?, preset: String?, save: (Entry) -> Unit, delete: (Entry) -> Unit, cancel: () -> Unit) {
    var food by remember { mutableStateOf((entry?.foodId ?: preset)?.let { data.foodById[it] }) }
    var name by remember { mutableStateOf(entry?.name ?: food?.name ?: "") }
    var oneOff by remember { mutableStateOf(entry != null && entry.foodId == null) }
    var query by remember { mutableStateOf("") }
    var grams by remember { mutableStateOf(entry?.let { it.gramsText.ifBlank { it.grams?.let { g -> num(g, 1) } ?: "" } } ?: "") }
    var kcalText by remember { mutableStateOf(entry?.takeIf { it.foodId == null }?.kcal?.let { num(it) } ?: "") }
    var notes by remember { mutableStateOf(entry?.notes ?: "") }
    var date by remember { mutableStateOf(entry?.date ?: date0) }
    var meal by remember { mutableStateOf<String?>(if (entry?.meal == true) "" else null) }
    val f = food
    meal?.let { list -> return MealForm(data, date0, entry, name, list, save, delete, cancel) }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        FormTop(if (entry == null) "Add food" else "Edit entry", cancel)
        if (f == null && !oneOff) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().testTag("search"), label = { Text("Search your foods") }, singleLine = true)
            LazyColumn(Modifier.weight(1f)) {
                if (query.isBlank()) item { Text("Recent", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge) }
                items(suggestions(data, query), key = { it.id }) { s ->
                    val last = data.usage[s.id]?.second
                    Row(Modifier.fillMaxWidth().clickable {
                        food = s; name = s.name
                        grams = last?.let { it.gramsText.ifBlank { it.grams?.let { g -> num(g, 1) } ?: "" } } ?: ""
                    }.padding(vertical = 10.dp)) {
                        Text((if (s.recipe) "🍲 " else "") + s.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(last?.grams?.let { "${num(it)} g · " }.orEmpty() + "${kcal(data.per100(s))}/100g",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    HorizontalDivider()
                }
                item {
                    Column(Modifier.padding(vertical = 12.dp)) {
                        OutlinedButton({ oneOff = true; name = query.trim() }, Modifier.fillMaxWidth()) {
                            Text(if (query.isBlank()) "One-off: type the kcal yourself" else "Log \"${query.trim()}\" as a one-off")
                        }
                        Text("For packets and quick estimates. Leave the kcal empty to fill it in later.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val isList = query.contains(',') || ListParser.parse(query, data).size > 1
                        OutlinedButton({ if (isList) { meal = query } else { name = query.trim(); meal = "" } },
                            Modifier.fillMaxWidth().padding(top = 8.dp).testTag("meal")) {
                            Text(if (isList) "Log this list as one meal" else "Several things or a restaurant meal")
                        }
                        Text("Type a list like \"cassoulet 227 g, sausage 57 g, cabbage 157 g\", or list the dishes you had out with a guess for each.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (f != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.titleMedium)
                        Text("${kcal(data.per100(f))} kcal / 100 g" + if (f.recipe) " · recipe" else "", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton({ food = null; query = "" }) { Text("Change") }
                }
            } else {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("What") }, singleLine = true)
                if (entry == null) TextButton({ oneOff = false }) { Text("Search my foods instead") }
            }
            AmountField("Grams", grams, { grams = it }, Modifier.fillMaxWidth().testTag("grams"), " g")
            if (f == null) AmountField("kcal (empty = fill in later)", kcalText, { kcalText = it }, Modifier.fillMaxWidth())
            OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, singleLine = true)
            DayBar(date, { date = it })
            val g = Expr.eval(grams)
            val k = if (f != null) g?.let { gg -> data.per100(f)?.let { it * gg / 100 } } else Expr.eval(kcalText)
            Text(if (k != null) "${kcal(k)} kcal" else if (f != null) "Enter grams" else "No kcal yet: shows as \"fill in\"",
                Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.headlineSmall)
            val ok = if (f != null) k != null else name.isNotBlank()
            Button({
                val base = entry ?: Entry(date = date, name = name)
                save(base.copy(date = date, name = f?.name ?: name.trim(), foodId = f?.id, grams = g, gramsText = Expr.keep(grams),
                    kcal = k, kcalSource = if (f != null) "food" else if (k != null) "given" else "pending", notes = notes.trim()))
            }, Modifier.fillMaxWidth().testTag("save"), enabled = ok) { Text("Save") }
            if (entry != null) Row(Modifier.padding(top = 8.dp)) {
                if (entry.date != LocalDate.now()) OutlinedButton({ save(entry.copy(id = newId(), date = LocalDate.now(), createdAt = System.currentTimeMillis())) },
                    Modifier.weight(1f)) { Text("Log again today") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton({ delete(entry) }, Modifier.weight(1f)) { Text("Delete") }
            }
            if (entry != null && f != null && entry.kcal != null && k != null && abs(entry.kcal - k) >= 1)
                Text("Saving updates the kcal from ${kcal(entry.kcal)} to ${kcal(k)} (the food has changed since).",
                    Modifier.padding(top = 8.dp), color = Amber, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** One log entry made of several things: a restaurant dinner (dishes with estimates) or a plate of weighed foods. */
@Composable
fun MealForm(data: Data, date0: LocalDate, entry: Entry?, name0: String, list0: String, save: (Entry) -> Unit, delete: (Entry) -> Unit, cancel: () -> Unit) {
    val start = entry?.items ?: ListParser.parse(list0, data)
    var name by remember { mutableStateOf(entry?.name ?: name0.ifBlank { if (list0.isNotBlank()) "meal" else "" }) }
    val items = remember { mutableStateListOf(*start.toTypedArray()) }
    val grams = remember { mutableStateListOf(*start.map { if (it.grams > 0) num(it.grams, 1) else "" }.toTypedArray()) }
    val kcals = remember { mutableStateListOf(*start.map { i -> if (i.foodId == null) i.kcal?.let { num(it) } ?: "" else "" }.toTypedArray()) }
    var listText by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf(entry?.notes ?: "") }
    var date by remember { mutableStateOf(entry?.date ?: date0) }
    var picking by remember { mutableIntStateOf(-1) }

    fun built(i: Int): Item {
        val it = items[i]; val g = Expr.eval(grams[i]) ?: 0.0
        val f = it.foodId?.let { id -> data.foodById[id] }
        val k = if (f != null) data.per100(f)?.takeIf { g > 0 }?.let { p -> p * g / 100 } else Expr.eval(kcals[i])
        return it.copy(grams = g, kcal = k)
    }
    fun add(list: List<Item>) { list.forEach { items += it; grams += if (it.grams > 0) num(it.grams, 1) else ""; kcals += if (it.foodId == null) it.kcal?.let { k -> num(k) } ?: "" else "" } }
    val all = items.indices.map { built(it) }
    val total = Calc.mealKcal(all)

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("mealform"), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            FormTop(if (entry == null) "Add a meal" else "Edit meal", cancel)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("mealname"), label = { Text("Name (e.g. dinner at Brea)") }, singleLine = true)
            Text("${kcal(total ?: 0.0)} kcal" + if (all.any { it.kcal == null }) " so far: ${all.count { it.kcal == null }} still to fill in" else "",
                Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.headlineSmall,
                color = if (all.any { it.kcal == null }) Amber else MaterialTheme.colorScheme.onSurface)
        }
        itemsIndexed(items) { i, it ->
            val b = all[i]
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { picking = i }) {
                        Text(it.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (it.foodId != null) "${kcal(data.foodById[it.foodId]?.let { f -> data.per100(f) })} kcal/100g · tap to change"
                            else "estimate · tap to link one of your foods", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton({ items.removeAt(i); grams.removeAt(i); kcals.removeAt(i); picking = -1 }) { Text("✕") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AmountField("g", grams[i], { v -> grams[i] = v }, Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    if (it.foodId == null) AmountField("kcal", kcals[i], { v -> kcals[i] = v }, Modifier.weight(1f).testTag("kcal$i"))
                    else Text(if (b.kcal == null) "enter grams" else "${kcal(b.kcal)} kcal", Modifier.weight(1f),
                        color = if (b.kcal == null) Amber else MaterialTheme.colorScheme.onSurface)
                }
                if (picking == i) FoodPicker(data, null, pick = { f -> items[i] = items[i].copy(foodId = f.id, name = f.name); kcals[i] = ""; picking = -1 },
                    cancel = { picking = -1 }, start = it.name, extra = if (it.foodId != null) ({
                        TextButton({ items[i] = items[i].copy(foodId = null); picking = -1 }) { Text("Make it an estimate instead") } }) else null)
                HorizontalDivider(Modifier.padding(top = 4.dp))
            }
        }
        item {
            if (picking == -2) FoodPicker(data, null, pick = { f -> add(listOf(Item(f.id, f.name, 0.0))); picking = -1 }, cancel = { picking = -1 })
            Row(Modifier.padding(top = 8.dp)) {
                OutlinedButton({ picking = -2 }, Modifier.weight(1f)) { Text("＋ From my foods") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton({ add(listOf(Item(null, "dish", 0.0))); picking = items.lastIndex }, Modifier.weight(1f)) { Text("＋ Dish (estimate)") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(listText, { listText = it }, Modifier.weight(1f).testTag("list"), label = { Text("Or type a list: rice 200 g, ribs 73 g") })
                TextButton({ add(ListParser.parse(listText, data)); listText = "" }, enabled = listText.isNotBlank()) { Text("Add") }
            }
            OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, singleLine = true)
            DayBar(date, { date = it })
            Button({
                val base = entry ?: Entry(date = date, name = name)
                save(base.copy(date = date, name = name.trim(), foodId = null, grams = null, gramsText = "", items = all, kcal = Calc.mealKcal(all),
                    kcalSource = "meal", notes = notes.trim()))
            }, Modifier.fillMaxWidth().testTag("save"), enabled = name.isNotBlank() && items.isNotEmpty()) { Text("Save") }
            if (entry != null) Row(Modifier.padding(top = 8.dp)) {
                if (entry.date != LocalDate.now()) OutlinedButton({ save(entry.copy(id = newId(), date = LocalDate.now(), createdAt = System.currentTimeMillis())) },
                    Modifier.weight(1f)) { Text("Log again today") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton({ delete(entry) }, Modifier.weight(1f)) { Text("Delete") }
            }
        }
    }
}
