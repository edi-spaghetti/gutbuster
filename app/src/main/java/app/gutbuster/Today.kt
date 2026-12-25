package app.gutbuster

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

val Amber = Color(0xFFB7791F)
private val DayFmt = DateTimeFormatter.ofPattern("EEE d MMM")
val Labels = listOf("breakfast", "lunch", "dinner", "snack")

fun dayLabel(d: LocalDate, today: LocalDate = LocalDate.now()) = when (d) {
    today -> "Today"; today.minusDays(1) -> "Yesterday"; today.plusDays(1) -> "Tomorrow"; else -> d.format(DayFmt)
}

/** How a food is shown in lists: an icon for its kind, and where a restaurant dish is from. */
fun foodLabel(f: Food) = (if (f.product) "🏷️ " else Kind.icon(f.kind)) + f.name + if (f.kind == Kind.RESTAURANT && f.place.isNotBlank()) " · ${f.place}" else ""

@Composable
fun DayBar(day: LocalDate, setDay: (LocalDate) -> Unit, allowFuture: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton({ setDay(day.minusDays(1)) }) { Text("‹", fontSize = 26.sp) }
        Text(dayLabel(day), Modifier.weight(1f).clickable { setDay(LocalDate.now()) }, style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center)
        TextButton({ setDay(day.plusDays(1)) }, enabled = allowFuture || day.isBefore(LocalDate.now())) { Text("›", fontSize = 26.sp) }
    }
}

@Composable
fun TodayScreen(data: Data, day: LocalDate, setDay: (LocalDate) -> Unit, save: (List<Any>) -> Unit, delete: (Any) -> Unit, nav: Nav) {
    val entries = data.entriesByDate[day].orEmpty().sortedBy { it.createdAt }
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
            items(entries, key = { it.id }) { e ->
                // the chain's logo: where the meal was, or the restaurant dish in it
                val site = data.website(e.place).ifBlank {
                    e.items.firstNotNullOfOrNull { i -> i.foodId?.let { data.foodById[it] }?.takeIf { it.kind == Kind.RESTAURANT }?.let { data.website(it.place).ifBlank { null } } }.orEmpty()
                }
                EntryRow(e, site) { nav.open(Page.Meal(day, e)) }
            }
            if (entries.isEmpty()) item { Text("Nothing logged.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        ExtendedFloatingActionButton({ nav.open(Page.Meal(day)) }, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Text("＋ Log food") }
    }
}

@Composable
fun EntryRow(e: Entry, website: String = "", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo(website, 28.dp, Modifier.padding(end = 10.dp))
        Column(Modifier.weight(1f)) {
            if (e.label.isNotBlank() || e.place.isNotBlank())
                Text(listOf(e.label, e.place).filter { it.isNotBlank() }.joinToString(" · ").uppercase(), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            Text(e.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val one = e.items.singleOrNull()
            val sub = listOfNotNull(
                if (e.name.isNotBlank()) e.items.joinToString(", ") { it.name } else null,
                one?.takeIf { it.grams != 0.0 }?.let { it.gramsText.ifBlank { "${num(it.grams, 1)} g" } },
                e.notes.ifBlank { null }).joinToString(" · ")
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
fun suggestions(data: Data, q: String, limit: Int = 40, exclude: (Food) -> Boolean = { false }): List<Food> {
    val live = data.foods.filter { !it.archived && !exclude(it) }
    val t = q.trim().lowercase()
    if (t.isEmpty()) return data.usage.entries.sortedByDescending { it.value.at }.mapNotNull { data.foodById[it.key] }
        .filter { it in live }.take(limit)
    val use = { f: Food -> data.usage[f.id]?.count ?: 0 }
    val words = Search.words(t)
    return live.filter { f -> val n = Search.key(f); words.all { n.contains(it) } }
        .sortedWith(compareBy<Food> { !Search.startsWith(it, t) }.thenByDescending(use).thenBy { it.name.length }).take(limit)
}

@Composable
fun FormTop(title: String, cancel: () -> Unit, action: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(cancel) { Text("‹ Back") }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        action()
    }
}

/** A field for an amount: sums like 199-59 are worked out, and with a [food], portions like "2 slices" or "½ pie". */
@Composable
fun AmountField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, suffix: String = "",
                food: Food? = null, variation: String? = null) {
    val v = if (food != null) Amount.grams(value, food, variation) else Expr.eval(value)
    OutlinedTextField(value, onChange, modifier, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
        isError = value.isNotBlank() && v == null,
        supportingText = { if (value.isNotBlank() && Expr.keep(value).isNotEmpty() && v != null) Text("= ${num(v, 1)}$suffix") })
}

/** Everything typed into the log form so far; kept on its page so it survives opening another page (a new food) on top. */
class MealDraft(data: Data, val entry: Entry?, date0: LocalDate, preset: Food?) {
    val items = mutableStateListOf<Item>()
    val amounts = mutableStateListOf<String>()
    val kcals = mutableStateListOf<String>()
    var name by mutableStateOf(entry?.name ?: "")
    var label by mutableStateOf(entry?.label ?: "")
    var place by mutableStateOf(entry?.place ?: "")
    var notes by mutableStateOf(entry?.notes ?: "")
    var date by mutableStateOf(entry?.date ?: date0)
    var query by mutableStateOf("")
    var open by mutableIntStateOf(-1)
    var picking by mutableIntStateOf(-1)
    /** Read with AI: the text being read, what went wrong, and what it found when that spans several meals. */
    var aiAsked by mutableStateOf<String?>(null)
    var aiError by mutableStateOf("")
    var aiFound by mutableStateOf<List<AiReader.Found>?>(null)
    /** What it is doing after the reading: looking up new foods. */
    var aiStage by mutableStateOf("")
    /** Per item, what Read with AI made of it (what was said, a brand, a new variation, its plate); null when typed or picked. */
    val hints = mutableStateListOf<AiReader.Hint?>()
    /** Items ticked to combine into one dish; null when not combining. */
    var combining by mutableStateOf<Set<Int>?>(null)

    init { entry?.items?.forEach { add(it) }; preset?.let { addFood(data, it) } }

    fun add(i: Item, hint: AiReader.Hint? = null) {
        items += i; amounts += i.gramsText.ifBlank { if (i.grams != 0.0) num(i.grams, 1) else "" }
        kcals += if (i.foodId == null) i.kcal?.let { num(it) } ?: "" else ""
        hints += hint
    }

    /** Hints for a plate of two foods or more that is not a dish yet: "pancakes with maple syrup" -> its items. */
    fun plates(): Map<String, List<Int>> = hints.indices.filter { hints[it]?.dish?.isNotBlank() == true }.groupBy { hints[it]!!.dish }.filterValues { it.size > 1 }

    /** The ticked items become one item of the dish [f] made from them, weighing what they weighed together. */
    fun combine(f: Food, picked: Collection<Int>, grams: Double) {
        val at = picked.min()
        picked.sortedDescending().forEach { items.removeAt(it); amounts.removeAt(it); kcals.removeAt(it); hints.removeAt(it) }
        items.add(at, Item(f.id, f.name, grams)); amounts.add(at, num(grams, 1)); kcals.add(at, ""); hints.add(at, null)
        combining = null; open = -1; picking = -1
    }

    /** A food with no amount yet (a restaurant dish starts at one portion), and the standard recipe. */
    fun addFood(data: Data, f: Food) {
        items += Item(f.id, f.name, 0.0)
        amounts += if (f.kind == Kind.RESTAURANT) "1 portion" else ""
        kcals += ""
        hints += null
    }

    fun remove(i: Int) { items.removeAt(i); amounts.removeAt(i); kcals.removeAt(i); hints.removeAt(i); open = -1; picking = -1; combining = null }

    fun link(i: Int, f: Food?) {
        items[i] = if (f == null) items[i].copy(foodId = null, variation = null, kcal = null) else items[i].copy(foodId = f.id, name = f.name, variation = null, kcal = null)
        if (f != null) kcals[i] = ""
    }

    /** An item as it will be saved. An unchanged item keeps the kcal it was logged with. */
    fun built(data: Data, i: Int): Item {
        val it = items[i]
        val f = it.foodId?.let { id -> data.foodById[id] }
        val g = Amount.grams(amounts[i], f, it.variation) ?: 0.0
        val k = when {
            f == null -> Expr.eval(kcals[i])
            it.kcal != null && g == it.grams -> it.kcal
            else -> data.per100(f, it.variation)?.takeIf { g > 0 }?.let { p -> p * g / 100 }
        }
        return it.copy(grams = g, gramsText = Expr.keep(amounts[i]), kcal = k)
    }
}

@Composable
fun MealForm(data: Data, page: Page.Meal, actions: Actions, save: (Entry) -> Unit, delete: (Entry) -> Unit, nav: Nav,
             saveMany: (List<Entry>) -> Unit = {}, saveFoods: (List<Food>) -> Unit = {}) {
    val d = page.draft ?: MealDraft(data, page.entry, page.date, page.food?.let { data.foodById[it] }).also { page.draft = it }
    val entry = d.entry
    val all = d.items.indices.map { d.built(data, it) }
    val total = Calc.mealKcal(all)
    val missing = all.count { it.kcal == null }
    val q = d.query.trim()
    // What was typed, read as a list and searched: off the main thread, and only once typing pauses, so the keyboard
    // stays quick however long the list gets (each keystroke used to re-read the whole list against every food)
    val look by produceState<Look?>(null, q, data) {
        if (q.isEmpty()) { value = null; return@produceState }
        kotlinx.coroutines.delay(150)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Look(q, ListParser.parseMeal(q, data), suggestions(data, q, 8)) }
    }

    d.aiAsked?.let { text ->
        LaunchedEffect(text) {
            d.aiError = ""
            try {
                val io = kotlinx.coroutines.Dispatchers.IO
                val lines = kotlinx.coroutines.withContext(io) { actions.readText!!(text, AiReader.foodList(data)) }
                // foods it found that you haven't saved, and weights for one piece, are saved first, so the log links to them
                d.aiStage = "Looking up new foods…"
                val prep = kotlinx.coroutines.withContext(io) { AiReader.prepare(lines, data, actions.offSearch) }
                if (prep.foods.isNotEmpty()) saveFoods(prep.foods)
                val found = AiReader.items(lines, prep.on(data), prep.added)
                val meals = found.map { it.meal }.filter { it != "-" }.distinct()
                if (found.isEmpty()) d.aiError = "No food found in that"
                else if (meals.size <= 1) {
                    if (d.label.isBlank()) meals.firstOrNull()?.let { d.label = it }
                    found.forEach { d.add(it.item, it.hint) }; d.query = ""
                } else { d.aiFound = found; d.query = "" }
            } catch (e: Exception) { d.aiError = "Couldn't read it: ${e.message}" }
            d.aiAsked = null; d.aiStage = ""
        }
    }
    /** A scanned barcode: the product you saved with it, or a new product looked up on Open Food Facts. Either way, open for the amount. */
    fun scanned(code: String) {
        val f = Barcodes.food(data, code)
        if (f != null) { d.addFood(data, f); d.open = d.items.lastIndex; return }
        val blank = Food(name = "")
        nav.open(Page.EditFood(blank) { saved -> d.addFood(data, saved); d.open = d.items.lastIndex }.also { p ->
            p.draft = FoodDraft(blank).apply { product = true; barcode = code; scanned = true; asked = code }
        })
    }
    // Read everything when Save is pressed, not when the button was last drawn: the top bar's Save kept an old copy of
    // the items (a +1 piece tap didn't redraw it), so it saved the grams from before
    val nowData by rememberUpdatedState(data)
    val nowSave by rememberUpdatedState(save)
    fun saveIt() = nowSave((entry ?: Entry(date = d.date)).copy(date = d.date, items = d.items.indices.map { d.built(nowData, it) },
        name = d.name.trim(), label = d.label.trim(), place = d.place.trim(), notes = d.notes.trim()))
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
    FormTop(if (entry == null) "Log food" else "Edit log", nav.close) {
        TextButton(::saveIt, enabled = all.isNotEmpty()) { Text("Save") }
    }
    LazyColumn(Modifier.weight(1f).testTag("mealform"), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            LazyRow {
                items(Labels) { l -> FilterChip(d.label == l, { d.label = if (d.label == l) "" else l }, { Text(l) }, Modifier.padding(end = 6.dp)) }
                if (d.label.isNotBlank() && d.label !in Labels) item { FilterChip(true, { d.label = "" }, { Text(d.label) }) }
            }
            OutlinedTextField(d.place, { d.place = it }, Modifier.fillMaxWidth().testTag("place"), label = { Text("Where (optional: a restaurant, a shop)") }, singleLine = true)
            PlaceLink(data, d.place, actions)
            if (d.place.isBlank() && data.placeNames.isNotEmpty()) LazyRow {
                items(data.placeNames.take(8)) { p -> AssistChip({ d.place = p }, { Text(p) }, Modifier.padding(end = 6.dp)) }
            }
            Text("${kcal(total ?: 0.0)} kcal" + if (missing > 0) " so far: $missing still to fill in" else "",
                Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.headlineSmall,
                color = if (missing > 0) Amber else MaterialTheme.colorScheme.onSurface)
        }
        d.aiFound?.let { found -> item { AiMeals(found, d, saveMany) } }
        items(all.size) { i -> if (i < d.items.size) MealItemRow(data, d, i, d.built(data, i), nav) }
        item { CombineBar(data, d, all, nav) }
        item {
            val here = data.foods.filter { it.kind == Kind.RESTAURANT && !it.archived && it.place.trim().equals(d.place.trim(), true) && d.place.isNotBlank() }
            if (here.isNotEmpty()) {
                Text("Dishes at ${d.place.trim()}", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                here.forEach { f ->
                    Row(Modifier.fillMaxWidth().clickable { d.addFood(data, f) }.padding(vertical = 8.dp)) {
                        Text("＋ " + f.name, Modifier.weight(1f))
                        Text("${kcal(Calc.portion(f)?.let { p -> data.per100(f)?.times(p)?.div(100) })} kcal", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            OutlinedTextField(d.query, { d.query = it }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("search"),
                label = { Text(if (d.items.isEmpty()) "What did you have? Search, or type a list" else "Add more") })
            actions.scan?.let { scan ->
                if (q.isEmpty()) OutlinedButton({ scan { code -> code?.let(::scanned) } }, Modifier.fillMaxWidth().padding(top = 6.dp).testTag("scan")) {
                    Text("📷 Scan a barcode")
                }
            }
        }
        if (q.isNotEmpty()) {
            val l = look?.takeIf { it.q == q }
            item {
                if (l != null && l.isList) OutlinedButton({
                    if (d.label.isBlank()) l.parsed.label?.let { d.label = it }
                    l.parsed.items.forEach { d.add(it) }; d.query = ""
                }, Modifier.fillMaxWidth().testTag("addlist")) {
                    Text("Add ${l.parsed.items.size} " + if (l.parsed.items.size == 1) "thing" else "things: " + l.parsed.items.joinToString(", ") { it.name }, maxLines = 2)
                }
                if (actions.readText != null) AiButton(d, q)
            }
            // the last results stay up while the next are worked out, so the list doesn't flicker
            items(look?.found.orEmpty(), key = { it.id }) { f -> FoodRow(data, f) { d.addFood(data, f); d.query = "" } }
            item {
                Row(Modifier.padding(vertical = 4.dp)) {
                    OutlinedButton({ d.add(Item(null, q, 0.0)); d.query = ""; d.open = d.items.lastIndex }, Modifier.weight(1f).testTag("estimate")) {
                        Text("\"$q\" as an estimate", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row {
                    val nf = if (d.place.isNotBlank()) Food(name = q, kind = Kind.RESTAURANT, place = d.place.trim(), makes = 1.0) else Food(name = q)
                    OutlinedButton({ nav.open(Page.EditFood(nf) { f -> d.addFood(data, f); d.query = "" }) }, Modifier.weight(1f)) {
                        Text(if (d.place.isNotBlank()) "＋ New dish at ${d.place.trim()}" else "＋ New ingredient \"$q\"", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else if (d.aiAsked != null || d.aiError.isNotBlank()) {
            item { AiButton(d, d.aiAsked ?: "") }
        } else if (d.items.isEmpty()) {
            item { Text("Recent", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge) }
            items(suggestions(data, "", 12), key = { it.id }) { f -> FoodRow(data, f) { d.addFood(data, f) } }
        }
        item {
            OutlinedTextField(d.name, { d.name = it }, Modifier.fillMaxWidth().padding(top = 12.dp).testTag("mealname"),
                label = { Text("Name (optional, e.g. dinner at Brea)") }, singleLine = true)
            OutlinedTextField(d.notes, { d.notes = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, singleLine = true)
            DayBar(d.date, { d.date = it })
            Button(::saveIt, Modifier.fillMaxWidth().testTag("save"), enabled = all.isNotEmpty()) { Text("Save") }
            if (entry != null) Row(Modifier.padding(top = 8.dp)) {
                if (entry.date != LocalDate.now()) OutlinedButton({ save(entry.copy(id = newId(), date = LocalDate.now(), createdAt = System.currentTimeMillis())) },
                    Modifier.weight(1f)) { Text("Log again today") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton({ delete(entry) }, Modifier.weight(1f)) { Text("Delete") }
            }
        }
    }
}
}

/** What the typed text [q] was read as: a list of things, and the foods it finds. */
class Look(val q: String, val parsed: ListParser.Parsed, val found: List<Food>) {
    val isList = parsed.items.size > 1 || Regex("""\d\s*(g|kcal)\b|\s\d+(?:[.,]\d+)?\s*$""").containsMatchIn(q)
}

@Composable
fun FoodRow(data: Data, f: Food, onClick: () -> Unit) {
    val last = data.usage[f.id]?.item
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        Text(foodLabel(f), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(last?.let { "${it.gramsText.ifBlank { num(it.grams) + " g" }} · " }.orEmpty() + "${kcal(data.per100(f))}/100g",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider()
}

/** One thing in a meal: its amount, its kcal, and opened up, its variation and what is in it. */
@Composable
fun MealItemRow(data: Data, d: MealDraft, i: Int, b: Item, nav: Nav) {
    val cur = d.items[i]
    val f = cur.foodId?.let { id -> data.foodById[id] }
    val hint = d.hints.getOrNull(i)
    Column(Modifier.padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            d.combining?.let { picked ->
                Checkbox(i in picked, { on -> d.combining = if (on) picked + i else picked - i }, Modifier.testTag("pick$i"))
            }
            Column(Modifier.weight(1f).clickable { d.open = if (d.open == i) -1 else i }) {
                Text((f?.let { foodLabel(it) } ?: cur.name) + (f?.variation(cur.variation)?.let { " (${it.name})" } ?: ""), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (f != null) "${kcal(data.per100(f, cur.variation))} kcal/100g" + if (f.archived) " · older version" else ""
                    else "estimate", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton({ d.remove(i) }) { Text("✕") }
        }
        HintLine(f, cur, hint)?.let { t ->
            Text(t, Modifier.fillMaxWidth().clickable { d.open = i }.padding(bottom = 2.dp), style = MaterialTheme.typography.bodySmall, color = Amber)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            AmountField("g", d.amounts[i], { v -> d.amounts[i] = v },
                Modifier.weight(1f).testTag("amount$i"), " g", f, cur.variation)
            Spacer(Modifier.width(8.dp))
            if (f == null) AmountField("kcal", d.kcals[i], { v -> d.kcals[i] = v }, Modifier.weight(1f).testTag("kcal$i"))
            else Text(if (b.kcal == null) "enter amount" else "${kcal(b.kcal)} kcal", Modifier.weight(1f),
                color = if (b.kcal == null) Amber else MaterialTheme.colorScheme.onSurface)
        }
        if (f != null) PieceChips(f, cur.variation, i) { g ->
            // a piece adds its weight to the grams: the amount is always grams
            d.amounts[i] = num((Amount.grams(d.amounts[i], f, cur.variation) ?: 0.0) + g, 1)
        }
        if (d.open == i) Column(Modifier.padding(start = 8.dp, bottom = 8.dp)) {
            if (f != null) {
                if (f.variations.isNotEmpty()) LazyRow {
                    item { FilterChip(cur.variation == null, { d.items[i] = cur.copy(variation = null, kcal = null) }, { Text("standard") }, Modifier.padding(end = 6.dp)) }
                    items(f.variations) { v -> FilterChip(cur.variation == v.id, { d.items[i] = cur.copy(variation = v.id, kcal = null) }, { Text(v.name) }, Modifier.padding(end = 6.dp)) }
                }
                if (f.made && b.grams > 0) Breakdown(data, f, b.grams, cur.variation)
            }
            Row {
                TextButton({ d.picking = if (d.picking == i) -1 else i }) { Text(if (f == null) "Link one of my foods" else "Change food") }
                if (f != null) TextButton({ d.link(i, null) }) { Text("Make it an estimate") }
            }
            ItemFixes(data, d, i, f, hint, nav)
            if (d.picking == i) FoodPicker(data, null, pick = { nf -> d.link(i, nf); d.picking = -1 }, cancel = { d.picking = -1 }, start = cur.name)
        }
        HorizontalDivider(Modifier.padding(top = 4.dp))
    }
}

/** Shortcuts for a food's pieces: "+1 slice · 36 g" adds 36 g. Only weights that are known. */
@Composable
fun PieceChips(f: Food, variation: String?, i: Int, add: (Double) -> Unit) {
    val pieces = f.portions.filter { it.grams > 0 }.map { it.name to it.grams } +
        listOfNotNull(Calc.portion(f, variation)?.takeIf { Calc.weightKnown(f, variation) && f.portions.none { p -> p.name == "portion" } }?.let { "portion" to it })
    if (pieces.isEmpty()) return
    LazyRow(Modifier.testTag("pieces$i")) {
        items(pieces) { (name, g) -> AssistChip({ add(g) }, { Text("+1 $name · ${num(g, 1)} g") }, Modifier.padding(end = 6.dp)) }
    }
}

/** Works backwards from an amount of something made to the raw ingredients in it. */
@Composable
fun Breakdown(data: Data, f: Food, grams: Double, variation: String?) {
    val parts = Calc.breakdown(data, f, grams, variation)
    Column(Modifier.padding(vertical = 4.dp)) {
        Text("What's in ${num(grams)} g (raw weights)", style = MaterialTheme.typography.labelLarge)
        parts.forEach { p ->
            Row {
                Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${num(p.grams, 1)} g", style = MaterialTheme.typography.bodySmall)
                Text(kcal(p.kcal), Modifier.width(56.dp), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End,
                    color = if (p.kcal == null) Amber else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** "Read with AI", then while it reads a progress bar, and what went wrong if it did. */
@Composable
fun AiButton(d: MealDraft, q: String) {
    Column(Modifier.padding(vertical = 4.dp)) {
        if (d.aiAsked != null) {
            Text(d.aiStage.ifBlank { "Reading with AI…" }, style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
        } else if (q.isNotBlank()) OutlinedButton({ d.aiAsked = q }, Modifier.fillMaxWidth().testTag("airead")) { Text("✨ Read with AI") }
        if (d.aiError.isNotBlank()) Text(d.aiError, color = Amber, style = MaterialTheme.typography.bodySmall)
    }
}

/** What the reader found when it spans several meals: save each as its own meal, or put them all in this one. */
@Composable
fun AiMeals(found: List<AiReader.Found>, d: MealDraft, saveMany: (List<Entry>) -> Unit) {
    val meals = found.groupBy({ it.meal }, { it.item })
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("Found ${plural(found.size, "thing")} in ${meals.size} meals", fontWeight = FontWeight.SemiBold)
            meals.forEach { (m, items) ->
                Text("${if (m == "-") "other" else m}: " + items.joinToString(", ") { (if (it.foodId == null) "? " else "") + it.name },
                    Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall)
            }
            if (found.any { it.item.foodId == null }) Text("? = not one of your foods yet: it saves as an estimate to fill in.",
                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = Amber)
            Row(Modifier.padding(top = 8.dp)) {
                if (d.items.isEmpty()) Button({
                    saveMany(meals.map { (m, items) -> Entry(date = d.date, items = items, label = if (m == "-") "" else m, place = d.place.trim()) })
                }, Modifier.weight(1f).testTag("aisavemany")) { Text("Save as ${meals.size} meals") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton({ found.forEach { d.add(it.item, it.hint) }; d.aiFound = null }, Modifier.weight(1f).testTag("aiaddall")) { Text("All in this meal") }
            }
            TextButton({ d.aiFound = null }) { Text("Discard") }
        }
    }
}

/** The line under an item from Read with AI when there is something to decide: a brand, a new variation, a new food. */
fun HintLine(f: Food?, cur: Item, hint: AiReader.Hint?): String? {
    if (hint == null) return null
    val said = if (hint.said.equals(cur.name, true)) "" else "\"${hint.said}\": "
    return when {
        hint.unweighed.isNotBlank() && cur.grams == 0.0 -> "${hint.unweighed} said: enter the grams"
        f == null -> "Not one of your foods yet: tap to link one or make it"
        hint.added.isNotBlank() -> "New food saved (${if (hint.added == "AI estimate") "kcal is an AI estimate: check the pack" else hint.added})"
        hint.brand.isNotBlank() && !f.product -> said + "${hint.brand} said; make it a named product?"
        hint.newVariation.isNotBlank() && cur.variation == null -> said + "new variation \"${hint.newVariation}\"?"
        else -> null
    }
}

/** Ways to put an item right: make it a named product, a new variation, a new food. */
@Composable
fun ItemFixes(data: Data, d: MealDraft, i: Int, f: Food?, hint: AiReader.Hint?, nav: Nav) {
    val cur = d.items[i]
    val said = hint?.said?.takeIf { it.isNotBlank() } ?: cur.name
    // what was put right no longer needs a hint; the plate it was part of still counts
    fun settled() { d.hints[i] = d.hints[i]?.copy(brand = "", newVariation = "") }
    fun linkTo(saved: Food) { if (i < d.items.size) { d.link(i, saved); settled() } }
    Row {
        if (f == null) {
            TextButton({ nav.open(newProduct(Food(name = said), hint?.brand.orEmpty(), ::linkTo)) }, Modifier.testTag("newproduct$i")) { Text("＋ Named product") }
            TextButton({ nav.open(Page.EditFood(Food(name = said), ::linkTo)) }, Modifier.testTag("newproduce$i")) { Text("＋ Produce") }
        } else if (f.kind == Kind.INGREDIENT && !f.product) {
            val name = if (hint != null && hint.brand.isNotBlank()) said else f.name
            TextButton({ nav.open(newProduct(Food(name = name, kcalPer100 = f.kcalPer100, portions = f.portions), hint?.brand.orEmpty(), ::linkTo)) },
                Modifier.testTag("makeproduct$i")) { Text("Make it a named product") }
        } else if (f.made && f.kind != Kind.RESTAURANT) {
            TextButton({
                nav.open(Page.EditVariation(f.id, null) { foodId, vid ->
                    if (i < d.items.size) { val nf = data.foodById[foodId]; d.items[i] = d.items[i].copy(foodId = foodId, name = nf?.name ?: d.items[i].name, variation = vid, kcal = null); settled() }
                }.also { p -> p.draft = VariationDraft(f, null).apply { name = hint?.newVariation.orEmpty() } })
            }, Modifier.testTag("newvariation$i")) { Text("＋ New variation") }
        }
    }
}

/** A new named product to look up on Open Food Facts straight away. */
fun newProduct(food: Food, brand: String, then: (Food) -> Unit) = Page.EditFood(food, then).also { p ->
    p.draft = FoodDraft(food).apply { product = true; this.brand = brand; asked = food.name }
}

/** Combine items into one dish: a plate Read with AI spotted, or items you tick. */
@Composable
fun CombineBar(data: Data, d: MealDraft, all: List<Item>, nav: Nav) {
    fun make(picked: Collection<Int>, name: String) {
        val parts = picked.sorted().map { all[it] }
        if (parts.any { it.foodId == null }) return
        val grams = parts.sumOf { it.grams }
        val dish = Food(name = name, kind = Kind.DISH, items = parts.map { Item(it.foodId, it.name, it.grams, it.gramsText, variation = it.variation) })
        nav.open(Page.EditFood(dish) { saved -> d.combine(saved, picked.filter { it < d.items.size }, grams) })
    }
    Column(Modifier.padding(vertical = 4.dp)) {
        d.plates().forEach { (name, idx) ->
            val ready = idx.all { all.getOrNull(it)?.foodId != null }
            OutlinedButton({ make(idx, name) }, Modifier.fillMaxWidth().testTag("makeplate"), enabled = ready) {
                Text("Make \"$name\" a dish (${idx.size} items)", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!ready) Text("Link its items to your foods first", style = MaterialTheme.typography.bodySmall, color = Amber)
        }
        val picked = d.combining
        if (picked == null) {
            if (d.items.size > 1) TextButton({ d.combining = emptySet() }, Modifier.testTag("combine")) { Text("Combine items into a dish…") }
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            val names = picked.sorted().mapNotNull { all.getOrNull(it)?.name }
            val ready = picked.size > 1 && picked.all { all.getOrNull(it)?.foodId != null }
            Button({ make(picked, names.first() + " with " + names.drop(1).joinToString(" and ")) }, Modifier.weight(1f).testTag("makedish"), enabled = ready) {
                Text(if (picked.size < 2) "Tick 2 or more" else "Make a dish of ${picked.size}")
            }
            TextButton({ d.combining = null }) { Text("Cancel") }
        }
    }
}
