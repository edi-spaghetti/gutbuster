package app.gutbuster

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.LocalDate

private const val RATIOS = "ratios"
private const val PRODUCTS = "products"
private const val PLACES = "places"
private val Filters = listOf("All" to null, "Ingredients" to Kind.INGREDIENT, "Products" to PRODUCTS, "Recipes" to Kind.RECIPE, "Dishes" to Kind.DISH,
    "Restaurants" to Kind.RESTAURANT, "Places" to PLACES, "Ratios" to RATIOS)

@Composable
fun FoodsScreen(data: Data, nav: Nav) {
    var q by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val kind = Filters[filter].second
    val words = Search.words(q)
    val shown = data.foods.filter { f ->
        (kind == null || f.kind == kind || kind == PRODUCTS && f.product) && words.all { Search.key(f).contains(it) } && (!f.archived || q.isNotBlank())
    }.let { l -> if (kind == Kind.RESTAURANT) l.sortedWith(compareBy({ it.place.lowercase() }, { it.name.lowercase() })) else l }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Search ${data.foods.count { !it.archived }} foods") }, singleLine = true)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Filters.forEachIndexed { i, (s, _) -> FilterChip(filter == i, { filter = i }, { Text(s) }, Modifier.padding(end = 6.dp)) }
        }
        if (kind == RATIOS) { RatioList(data, words, nav); return@Column }
        if (kind == PLACES) { PlaceList(data, words, nav); return@Column }
        if (!adding) OutlinedButton({ adding = true }, Modifier.fillMaxWidth()) { Text("＋ New") }
        else Row {
            listOf(Kind.INGREDIENT, Kind.RECIPE, Kind.DISH, Kind.RESTAURANT).forEach { k ->
                OutlinedButton({ adding = false; nav.open(Page.EditFood(Food(name = q.trim(), kind = k, makes = if (k == Kind.RESTAURANT) 1.0 else null))) },
                    Modifier.weight(1f).padding(end = 4.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(Kind.label(k).replace("Restaurant dish", "Restaurant"), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        // each filter keeps its own scroll position, kept while a food is open
        val listState = rememberSaveable(filter, saver = androidx.compose.foundation.lazy.LazyListState.Saver) { androidx.compose.foundation.lazy.LazyListState() }
        LazyColumn(Modifier.weight(1f).testTag("foods"), state = listState) {
            items(shown, key = { it.id }) { f ->
                Row(Modifier.fillMaxWidth().clickable { nav.open(if (f.made) Page.ViewFood(f.id) else Page.EditFood(f)) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (f.kind == Kind.RESTAURANT) Logo(data.website(f.place), 24.dp, Modifier.padding(end = 8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(foodLabel(f) + if (f.archived) " (hidden)" else "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val used = data.usage[f.id]?.count ?: 0
                        val sub = listOfNotNull(
                            if (f.made) "${f.items.size} parts" + (if (f.variations.isNotEmpty()) " · ${f.variations.size} variations" else "") +
                                (if (f.steps.isNotEmpty()) " · ${f.steps.size} steps" else "") else null,
                            if (f.kind == Kind.RECIPE && f.finishedWeight == null) "not weighed" else null,
                            if (f.product && !Search.norm(f.name).contains(Search.norm(f.brand))) f.brand else null,
                            if (used > 0) "logged $used×" else null, f.notes.ifBlank { null }).joinToString(" · ")
                        if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val p = data.per100(f)
                    Text(if (p == null) "incomplete" else "${kcal(p)}/100g", color = if (p == null) Amber else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium)
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun ColumnScope.RatioList(data: Data, words: List<String>, nav: Nav) {
    OutlinedButton({ nav.open(Page.EditRatio(Ratio(name = words.joinToString(" "), parts = emptyList()))) }, Modifier.fillMaxWidth()) { Text("＋ New ratio") }
    Text("What makes a thing that thing, by weight. Recipes that follow one show their own proportions beside it.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(Modifier.weight(1f).testTag("ratios")) {
        items(data.ratios.filter { r -> words.all { (r.name + " " + r.text()).lowercase().contains(it) } }, key = { it.id }) { r ->
            val n = data.foods.count { it.ratio == r.id && !it.archived }
            Column(Modifier.fillMaxWidth().clickable { nav.open(Page.EditRatio(r)) }.padding(vertical = 10.dp)) {
                Row { Text(r.name, Modifier.weight(1f)); if (n > 0) Text(if (n == 1) "1 recipe" else "$n recipes", style = MaterialTheme.typography.bodySmall) }
                Text(r.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
        }
    }
}

class RatioDraft(r: Ratio) {
    var name by mutableStateOf(r.name)
    var parts by mutableStateOf(r.parts.joinToString(", ") { "${it.role} ${num(it.parts, 2)}" })
    var notes by mutableStateOf(r.notes)
}

@Composable
fun RatioForm(data: Data, page: Page.EditRatio, save: (Ratio) -> Unit, delete: (Ratio) -> Unit, nav: Nav) {
    val r = page.ratio
    val d = page.draft ?: RatioDraft(r).also { page.draft = it }
    val parts = Ratio.parse(d.parts)
    val existing = data.ratioById.containsKey(r.id)
    val users = data.foods.filter { it.ratio == r.id }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        FormTop(if (existing) "Ratio" else "New ratio", nav.close) {
            TextButton({ save(r.copy(name = d.name.trim(), parts = parts!!, notes = d.notes.trim())) }, Modifier.testTag("saveratio"),
                enabled = d.name.isNotBlank() && parts != null) { Text("Save") }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                OutlinedTextField(d.name, { d.name = it }, Modifier.fillMaxWidth().testTag("rationame"), label = { Text("Name (pancake)") }, singleLine = true)
                OutlinedTextField(d.parts, { d.parts = it }, Modifier.fillMaxWidth().testTag("ratioparts"), label = { Text("Parts by weight (flour 2, liquid 2, egg 1, fat ½)") },
                    isError = d.parts.isNotBlank() && parts == null)
                if (parts != null) Text(Ratio(name = "", parts = parts).text(), style = MaterialTheme.typography.bodySmall)
                Text("Roles are matched to each ingredient's role (set on the ingredient), or set per part in a recipe.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(d.notes, { d.notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes (source, what changes it)") })
                if (users.isNotEmpty()) Text("Recipes following it", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            }
            items(users) { u ->
                val c = Calc.ratioCheck(data, u)
                Column(Modifier.fillMaxWidth().clickable { nav.open(Page.ViewFood(u.id)) }.padding(vertical = 8.dp)) {
                    Text(foodLabel(u) + " ›")
                    if (c != null) Text(c.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                if (existing && users.isEmpty()) OutlinedButton({ delete(r) }, Modifier.fillMaxWidth().padding(top = 16.dp)) { Text("Delete") }
            }
        }
    }
}

/** The ratio line of a recipe: its own proportions next to the ratio's, and what's extra. */
@Composable
fun RatioLine(c: Calc.RatioCheck?) {
    if (c == null) return
    Text("Ratio: ${c.ratio.name} ${c.ratio.text()}", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge)
    Text("This: ${c.text()}" + (if (c.missing.isNotEmpty()) " · no ${c.missing.joinToString()}" else "") +
        (if (c.extras.isNotEmpty()) " · extras: ${c.extras.joinToString()}" else ""), Modifier.testTag("ratioline"), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** An editable list of components (ingredients, recipes, dishes), with amounts in grams or portions. */
class Components(start: List<Item>) {
    val items = mutableStateListOf(*start.toTypedArray())
    val texts = mutableStateListOf(*start.map { it.gramsText.ifBlank { num(it.grams, 1) } }.toTypedArray())
    /** Per row, what Draft with AI said about it; null when added by hand. */
    val guesses = mutableStateListOf<Guess?>(*arrayOfNulls(start.size))
    var picking by mutableIntStateOf(-1)   // -1 none, -2 adding, else swapping that row

    /** [text] the amount it was drafted with: while it is unchanged the amount is still the model's; [kcal100] for one not linked to a food. */
    data class Guess(val text: String, val estimated: Boolean, val note: String, val kcal100: Double?)

    fun add(f: Food) { items += Item(f.id, f.name, 0.0); texts += ""; guesses += null; picking = -1 }
    fun add(i: Item, text: String, guess: Guess? = null) { items += i; texts += text; guesses += guess }
    fun clear() { items.clear(); texts.clear(); guesses.clear(); picking = -1 }
    fun removeAt(i: Int) { items.removeAt(i); texts.removeAt(i); guesses.removeAt(i); picking = -1 }
    /** A row not linked to a food counts the kcal per 100 g the model gave it. */
    fun withKcal(i: Int, it: Item): Item = if (it.foodId == null) guesses.getOrNull(i)?.kcal100?.let { k -> it.copy(kcal = k * it.grams / 100) } ?: it else it
    fun swap(i: Int, f: Food) { items[i] = items[i].copy(foodId = f.id, name = f.name, variation = null, kcal = null, role = null); picking = -1 }
    /** Next role for a part: its food's own, then each of the ratio's, then "extra". */
    fun cycleRole(i: Int, roles: List<String>, own: String) {
        val order = listOf<String?>(null) + (roles + "extra").filter { it != own.ifEmpty { "extra" } }
        items[i] = items[i].copy(role = order[(order.indexOf(items[i].role).coerceAtLeast(0) + 1) % order.size])
    }
    fun build(data: Data): List<Item> = items.mapIndexed { i, it ->
        val f = it.foodId?.let { id -> data.foodById[id] }
        withKcal(i, it.copy(grams = Amount.grams(texts[i], f, it.variation) ?: it.grams, gramsText = Expr.keep(texts[i])))
    }
}

@Composable
fun ComponentList(data: Data, c: Components, selfId: String, nav: Nav, base: List<Item>? = null, roles: List<String>? = null) {
    Column {
        c.items.forEachIndexed { i, it ->
            val f = it.foodId?.let { id -> data.foodById[id] }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { c.picking = if (c.picking == i) -1 else i }) {
                    Text(f?.let { x -> foodLabel(x) } ?: it.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val k = Calc.itemKcal(c.withKcal(i, it.copy(grams = Amount.grams(c.texts[i], f, it.variation) ?: it.grams)), data.foodById)
                    val changed = base != null && base.none { b -> b.foodId == it.foodId && b.name == it.name && b.grams == (Amount.grams(c.texts[i], f, it.variation) ?: it.grams) }
                    val guess = c.guesses.getOrNull(i)?.takeIf { g -> g.estimated && g.text == c.texts[i] }
                    Text((if (k == null) "no kcal value" else "${kcal(k)} kcal") + (if (f == null) " · estimate" else "") + (if (changed) " · changed" else "") +
                        (guess?.let { g -> " · AI guess" + if (g.note.isNotBlank()) ": ${g.note}" else "" } ?: ""),
                        Modifier.testTag("partinfo$i"), style = MaterialTheme.typography.bodySmall,
                        color = if (k == null || changed || guess != null) Amber else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (roles != null) {
                    val role = Calc.roleOf(it, data.foodById).let { r -> if (r in roles) r else "extra" }
                    TextButton({ c.cycleRole(i, roles, f?.role ?: "") }, Modifier.testTag("role$i"), contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Text(role, style = MaterialTheme.typography.labelSmall, color = if (role == "extra") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                    }
                }
                AmountField("g", c.texts[i], { v -> c.texts[i] = v }, Modifier.width(110.dp).testTag("part$i"), " g", f, it.variation)
                TextButton({ c.removeAt(i) }) { Text("✕") }
            }
            if (f == null && c.guesses.getOrNull(i) != null) Row {
                TextButton({ c.picking = i }, Modifier.testTag("linkpart$i")) { Text("Link one of my foods") }
                TextButton({ nav.open(Page.EditFood(Food(name = it.name, kcalPer100 = c.guesses[i]?.kcal100)) { nf -> if (i < c.items.size) c.swap(i, nf) }) },
                    Modifier.testTag("newpart$i")) { Text("＋ Save as ingredient") }
            }
            if (c.picking == i) FoodPicker(data, selfId, pick = { nf -> c.swap(i, nf) }, cancel = { c.picking = -1 }, start = if (f == null) it.name else "",
                title = "Swap ${it.name} for")
        }
        if (c.picking == -2) FoodPicker(data, selfId, pick = { c.add(it) }, cancel = { c.picking = -1 },
            create = { q -> nav.open(Page.EditFood(Food(name = q)) { f -> c.add(f) }) })
        else OutlinedButton({ c.picking = -2 }, Modifier.fillMaxWidth().testTag("addpart")) { Text("＋ Add ingredient, recipe or dish") }
        if (base != null) base.filter { b -> c.items.none { it.foodId == b.foodId && it.name == b.name } }.forEach { b ->
            Text("Left out: ${b.name}", style = MaterialTheme.typography.bodySmall, color = Amber)
        }
    }
}

/** Ingredient portions typed as "1 slice = 36 g; egg = 60". */
fun parsePortions(s: String): List<Portion>? = s.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map { p ->
    val (n, g) = p.split('=').map { it.trim() }.takeIf { it.size == 2 } ?: return null
    Portion(n.replace(Regex("""^\d+\s*"""), "").trim().ifEmpty { return null }, Expr.eval(g.removeSuffix("g").trim()) ?: return null)
}
fun showPortions(l: List<Portion>) = l.joinToString("; ") { "1 ${it.name} = ${num(it.grams, 1)} g" }

/** The editor's state, kept on its page so it survives opening a new ingredient on top. */
class FoodDraft(food: Food) {
    var kind by mutableStateOf(food.kind)
    var name by mutableStateOf(food.name)
    var per100 by mutableStateOf(food.kcalPer100?.let { num(it, 1) } ?: "")
    var portions by mutableStateOf(showPortions(food.portions))
    var notes by mutableStateOf(food.notes)
    var source by mutableStateOf(food.source)
    var place by mutableStateOf(food.place)
    var finished by mutableStateOf(food.finishedWeight?.let { num(it, 1) } ?: "")
    var makes by mutableStateOf(food.makes?.let { num(it, 2) } ?: "")
    var stated by mutableStateOf(food.statedKcal?.let { num(it) } ?: "")
    val parts = Components(food.items)
    var role by mutableStateOf(food.role)
    var ratio by mutableStateOf(food.ratio)
    var fill by mutableStateOf("")
    val steps = mutableStateListOf(*food.steps.toTypedArray())
    var product by mutableStateOf(food.brand.isNotBlank())
    var brand by mutableStateOf(food.brand)
    var barcode by mutableStateOf(food.barcode)
    var nutrients by mutableStateOf(food.nutrients)
    /** Open Food Facts lookup: the query asked (null = none), what came back, or what went wrong. */
    var asked by mutableStateOf<String?>(null)
    var found by mutableStateOf<List<OffProduct>?>(null)
    var lookupError by mutableStateOf("")
    /** Draft with AI: open, what was typed, the photo (JPEG), drafting now, what went wrong, and the model that drafted it. */
    var aiOpen by mutableStateOf(false)
    var aiText by mutableStateOf("")
    var aiPhoto by mutableStateOf<ByteArray?>(null)
    var aiBusy by mutableStateOf(false)
    var aiError by mutableStateOf("")
    var aiDrafted by mutableStateOf<AiReader.Draft?>(null)
    /** Looking up a chain's published figures: the dish and place asked (null = not now), what came back, what went wrong. */
    var pubAsked by mutableStateOf<Pair<String, String>?>(null)
    var pubFound by mutableStateOf<AiReader.Published?>(null)
    var pubError by mutableStateOf("")
    /** The chain's website, found with its figures: saved on its place, for the logo. */
    var website by mutableStateOf("")

    /** Puts a draft in the form: its ingredients replace the list, and it fills the name, cooked weight and portions left empty. */
    fun useDraft(data: Data, dr: AiReader.Draft) {
        parts.clear()
        dr.items.forEach { di ->
            val f = AiReader.draftFood(di, data)
            val text = num(di.grams, 1)
            parts.add(if (f != null) Item(f.id, f.name, di.grams) else Item(null, di.food, di.grams), text,
                Components.Guess(text, di.estimated, di.note, di.kcal100))
        }
        if (name.isBlank()) name = dr.name
        if (kind == Kind.RECIPE && finished.isBlank()) dr.cookedGrams?.let { finished = num(it, 1) }
        if (makes.isBlank()) dr.portions?.let { makes = num(it, 1) }
        aiDrafted = dr; aiOpen = false
    }
    /** The lookup is for a barcode just scanned: a single match fills in a new product by itself. */
    var scanned by mutableStateOf(false)

    fun use(p: OffProduct) {
        name = p.fullName; brand = p.brand.ifBlank { brand }; barcode = p.code; source = p.url; nutrients = p.nutrients
        p.kcal100?.let { per100 = num(it, 1) }
        val have = parsePortions(portions).orEmpty()
        portions = showPortions(have + p.portions().filter { n -> have.none { it.name.equals(n.name, true) } })
        found = null; asked = null
    }
}

fun nutrientLine(n: Map<String, Double>) = n.entries.joinToString(" · ") { (k, v) -> "$k ${num(v, 1)} g" }

@Composable
fun FoodForm(data: Data, page: Page.EditFood, actions: Actions, save: (List<Food>) -> Unit, delete: (Food) -> Unit, nav: Nav) {
    val food = page.food
    val d = page.draft ?: FoodDraft(food).also { page.draft = it }
    val existing = data.foodById.containsKey(food.id)
    val made = d.kind != Kind.INGREDIENT

    fun build(): Food = food.copy(kind = d.kind, name = d.name.trim(), kcalPer100 = if (made) null else Expr.eval(d.per100), notes = d.notes.trim(),
        source = d.source.trim(), place = if (d.kind == Kind.RESTAURANT) d.place.trim() else "", portions = parsePortions(d.portions) ?: food.portions,
        items = if (made) d.parts.build(data) else emptyList(), finishedWeight = if (made) Expr.eval(d.finished) else null,
        makes = Expr.eval(d.makes), statedKcal = if (d.kind == Kind.RESTAURANT) Expr.eval(d.stated) else null, steps = d.steps.toList(),
        role = if (made) "" else d.role, ratio = if (made && d.kind != Kind.RESTAURANT) d.ratio else null,
        brand = if (!made && d.product) d.brand.trim() else "", barcode = if (!made && d.product) d.barcode.trim() else "",
        nutrients = if (!made) d.nutrients else emptyMap())
    fun removeItem(i: Int) {
        d.parts.removeAt(i)
        d.steps.indices.forEach { s -> d.steps[s] = d.steps[s].copy(items = d.steps[s].items.filter { it != i }.map { if (it > i) it - 1 else it }) }
    }
    val ok = d.name.isNotBlank() && (made || Expr.eval(d.per100) != null) && parsePortions(d.portions) != null &&
        (d.kind != Kind.RESTAURANT || d.place.isNotBlank()) && (made || !d.product || d.brand.isNotBlank())
    d.asked?.let { q ->
        LaunchedEffect(q) {
            d.lookupError = ""
            try { d.found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { actions.offSearch(q) } }
            catch (e: Exception) { d.found = emptyList(); d.lookupError = "Couldn't reach Open Food Facts (${e.message})" }
            d.found?.singleOrNull()?.takeIf { d.scanned && d.name.isBlank() }?.let { d.use(it) }
            d.scanned = false
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
    FormTop(if (existing) "Edit" else "New " + Kind.label(d.kind).lowercase(), nav.close) {
        TextButton({ save(Calc.saveMade(data, build())) }, Modifier.testTag("savefood"), enabled = ok) { Text("Save") }
    }
    LazyColumn(Modifier.weight(1f).testTag("foodform"), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            if (made) LazyRow {
                items(Kind.made) { k -> FilterChip(d.kind == k, { d.kind = k }, { Text(Kind.label(k)) }, Modifier.padding(end = 6.dp)) }
            }
            OutlinedTextField(d.name, { d.name = it }, Modifier.fillMaxWidth().testTag("name"), label = { Text("Name") }, singleLine = true)
            if (existing && !made) PastMealsLink(data, food, nav)
            if (d.kind == Kind.RESTAURANT) {
                OutlinedTextField(d.place, { d.place = it }, Modifier.fillMaxWidth().testTag("dishplace"),
                    label = { Text("Restaurant or shop") }, singleLine = true, isError = d.place.isBlank())
                PlaceLink(data, d.place, actions)
            }
            if (!made) {
                Row(Modifier.padding(top = 6.dp)) {
                    FilterChip(!d.product, { d.product = false }, { Text("Produce") }, Modifier.padding(end = 6.dp).testTag("produce"))
                    FilterChip(d.product, { d.product = true }, { Text("Named product") }, Modifier.testTag("product"))
                }
                Text(if (d.product) "A branded thing you buy (Tyrrell's crisps, Jason's ciabatta): exact values from the pack or Open Food Facts."
                    else "Generic: apples, butter, whole milk. Any brand will do.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (d.product) {
                    OutlinedTextField(d.brand, { d.brand = it }, Modifier.fillMaxWidth().testTag("brand"), label = { Text("Brand") }, singleLine = true,
                        isError = d.brand.isBlank())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(d.barcode, { d.barcode = it }, Modifier.weight(1f).testTag("barcode"), label = { Text("Barcode (optional)") }, singleLine = true)
                        actions.scan?.let { scan ->
                            TextButton({ scan { code -> if (code != null) { d.barcode = code; d.found = null; d.scanned = true; d.asked = code } } },
                                Modifier.testTag("scanbarcode")) { Text("📷 Scan") }
                        }
                    }
                    Barcodes.food(data, d.barcode)?.takeIf { it.id != food.id && Calc.baseName(it.name) != Calc.baseName(food.name) }?.let { other ->
                        Text("That barcode is already saved as ${other.name}.", style = MaterialTheme.typography.bodySmall, color = Amber)
                    }
                    val q = d.barcode.trim().ifBlank { listOf(d.brand.trim(), d.name.trim()).filter { it.isNotBlank() }
                        .let { l -> if (l.size == 2 && Search.norm(l[1]).contains(Search.norm(l[0]))) l[1] else l.joinToString(" ") } }
                    OutlinedButton({ d.found = null; d.asked = q }, Modifier.fillMaxWidth().testTag("lookup"), enabled = q.isNotBlank() && (d.asked == null || d.found != null)) {
                        Text(if (d.asked != null && d.found == null) "Looking up…" else "Look up on Open Food Facts")
                    }
                    d.found?.let { res ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Column(Modifier.padding(8.dp)) {
                                if (d.lookupError.isNotBlank()) Text(d.lookupError, color = Amber, style = MaterialTheme.typography.bodySmall)
                                else if (res.isEmpty()) Text("Nothing found for \"${d.asked}\". Type the values off the pack.", style = MaterialTheme.typography.bodySmall)
                                res.forEach { p ->
                                    Column(Modifier.fillMaxWidth().clickable { d.use(p) }.padding(vertical = 8.dp)) {
                                        Text(p.fullName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(listOfNotNull(p.quantity.ifBlank { null }, p.kcal100?.let { "${kcal(it)} kcal/100g" } ?: "no kcal", p.code).joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    HorizontalDivider()
                                }
                                TextButton({ d.found = null; d.asked = null }) { Text("Close") }
                            }
                        }
                    }
                }
                AmountField("kcal per 100 g", d.per100, { d.per100 = it }, Modifier.fillMaxWidth().testTag("per100"))
                if (data.roles.isNotEmpty()) {
                    Text("Part it plays in ratios", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge)
                    LazyRow {
                        item { FilterChip(d.role.isEmpty(), { d.role = "" }, { Text("none") }, Modifier.padding(end = 6.dp)) }
                        items(data.roles) { r -> FilterChip(d.role == r, { d.role = r }, { Text(r) }, Modifier.padding(end = 6.dp).testTag("ingrole-$r")) }
                    }
                }
                OutlinedTextField(d.portions, { d.portions = it }, Modifier.fillMaxWidth(), label = { Text("Portions (1 slice = 36 g; 1 egg = 60 g)") },
                    isError = parsePortions(d.portions) == null)
            }
            if (!made && d.nutrients.isNotEmpty()) Text("Per 100 g: " + nutrientLine(d.nutrients), Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!made && d.product && d.source.isNotBlank()) Text("From " + d.source, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            OutlinedTextField(d.notes, { d.notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes (shop, how it's sold...)") })
            if (existing && made && data.inHistory(food.id)) Text("Already in your log: changing what's in it saves a new version " +
                "(${Calc.baseName(d.name)} v${Calc.versionOf(food.name) + 1}), and past meals keep this one.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (made) {
            item {
                val ratio = d.ratio?.let { data.ratioById[it] }
                if (d.kind != Kind.RESTAURANT && data.ratios.isNotEmpty()) {
                    Text("Follows a ratio", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
                    LazyRow {
                        item { FilterChip(d.ratio == null, { d.ratio = null }, { Text("none") }, Modifier.padding(end = 6.dp)) }
                        items(data.ratios) { r -> FilterChip(d.ratio == r.id, { d.ratio = r.id }, { Text(r.name) }, Modifier.padding(end = 6.dp).testTag("ratio-${r.name}")) }
                    }
                    if (ratio != null) {
                        Text(ratio.text(), style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AmountField("Batch size, g", d.fill, { d.fill = it }, Modifier.weight(1f).testTag("filltotal"), " g")
                            TextButton({
                                Expr.eval(d.fill)?.let { t -> Calc.fromRatio(data, ratio, t).forEach { i -> d.parts.add(i, num(i.grams, 1)) } }
                            }, Modifier.testTag("fillratio"), enabled = Expr.eval(d.fill) != null) { Text("Add in ratio") }
                        }
                    }
                }
                if (d.kind == Kind.RESTAURANT) PublishedFigures(d, actions)
                if (actions.draft != null) DraftWithAi(data, d, actions)
                Text(when {
                    d.kind != Kind.RESTAURANT -> "Made of"
                    Expr.eval(d.stated) != null -> "What's on the plate (optional: a check on the published kcal)"
                    else -> "What's on the plate (your best guess)"
                }, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
                ComponentList(data, d.parts, food.id, nav, roles = ratio?.roles)
                if (ratio != null) RatioLine(Calc.ratioCheck(data, build(), items = d.parts.build(data)))
                val b = build()
                val raw = Calc.rawWeight(b)
                val withSelf = data.foodById + (b.id to b)
                val total = Calc.madeKcal(b, withSelf)
                val p = Calc.per100(b, withSelf, emptySet())
                if (d.kind != Kind.RESTAURANT) {
                    AmountField("Weighed after cooking, g (e.g. 2350-1200 for the pot)", d.finished, { d.finished = it },
                        Modifier.fillMaxWidth().padding(top = 8.dp).testTag("cooked"), " g")
                    val w = b.finishedWeight
                    Text(when {
                        w == null -> "Not weighed: ${num(raw)} g raw, so kcal/100 g assumes no water was lost in cooking"
                        w < raw -> "${num(raw - w)} g of water lost in cooking (${num((raw - w) * 100 / raw)}% of ${num(raw)} g raw)"
                        else -> "${num(w - raw)} g heavier than the ${num(raw)} g raw (water taken up)"
                    }, style = MaterialTheme.typography.bodySmall, color = if (w == null && d.kind == Kind.RECIPE) Amber else MaterialTheme.colorScheme.onSurfaceVariant)
                    AmountField("Makes how many portions (optional)", d.makes, { d.makes = it }, Modifier.fillMaxWidth())
                }
                val s = b.statedKcal
                Text(when {
                    s != null -> "${kcal(s)} kcal a portion (published)" + if (Calc.weightKnown(b)) " · ${num(Calc.weight(b))} g · ${kcal(p)} kcal / 100 g" else ""
                    p == null -> if (d.kind == Kind.RESTAURANT && b.items.isEmpty()) "No kcal yet: give the published kcal, or what's on the plate"
                        else "Incomplete: something has no kcal value"
                    else -> "${kcal(total)} kcal in all · ${kcal(p)} kcal / 100 g" + (Calc.portion(b)?.let { pw -> " · ${kcal(p * pw / 100)} a portion" } ?: "")
                }, Modifier.padding(vertical = 8.dp).testTag("madetotal"), fontWeight = FontWeight.SemiBold,
                    color = if (p == null) Amber else MaterialTheme.colorScheme.onSurface)
                if (s != null && total != null && b.items.isNotEmpty()) Text("Your breakdown: ${kcal(total)} kcal, ${if (total >= s) "+" else "-"}${kcal(kotlin.math.abs(total - s))} on the published figure",
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(d.source, { d.source = it }, Modifier.fillMaxWidth(), label = { Text("Source (link, book, video...)") }, singleLine = true)
                Text("Steps", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
            }
            itemsIndexed(d.steps) { s, st ->
                StepEditor(s, st, d.parts.items.map { it.name }, actions,
                    change = { d.steps[s] = it }, remove = { d.steps.removeAt(s) },
                    up = if (s > 0) ({ val t = d.steps[s]; d.steps[s] = d.steps[s - 1]; d.steps[s - 1] = t }) else null)
            }
            item { OutlinedButton({ d.steps.add(Step("")) }, Modifier.fillMaxWidth()) { Text("＋ Add step") } }
        }
        item {
            if (existing) {
                val users = data.usersOf(food.id)
                val meals = data.mealsWith(food.id).size
                var asking by remember { mutableStateOf(false) }
                Spacer(Modifier.height(24.dp))
                OutlinedButton({ if (users.isEmpty() && meals == 0) delete(food) else asking = true }, Modifier.fillMaxWidth().testTag("deletefood")) { Text("Delete") }
                OutlinedButton({ save(listOf(food.copy(archived = !food.archived))) }, Modifier.fillMaxWidth().testTag("hidefood")) {
                    Text(if (food.archived) "Show in search again" else "Hide from search (keep it)")
                }
                Text("Logged meals keep their kcal whatever happens to the food.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (asking) AlertDialog({ asking = false },
                    title = { Text("Delete ${food.name}?") },
                    text = { Text(listOfNotNull(
                        if (meals > 0) "It's in ${plural(meals, "meal")}: they keep its name and kcal, but won't be linked to it any more." else null,
                        if (users.isNotEmpty()) "${users.joinToString { it.name }} keep${if (users.size == 1) "s" else ""} it as a fixed estimate, with the same kcal." else null,
                    ).joinToString("\n\n")) },
                    confirmButton = { TextButton({ asking = false; delete(food) }, Modifier.testTag("confirmdelete")) { Text("Delete") } },
                    dismissButton = { TextButton({ asking = false }) { Text("Cancel") } })
            }
        }
    }}
}

@Composable
fun FoodPicker(data: Data, exclude: String?, pick: (Food) -> Unit, cancel: () -> Unit, start: String = "", title: String = "Find ingredient, recipe or dish",
               create: ((String) -> Unit)? = null) {
    var q by remember { mutableStateOf(start) }
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(q, { q = it }, Modifier.weight(1f).testTag("pick"), label = { Text(title) }, singleLine = true)
                TextButton(cancel) { Text("Cancel") }
            }
            val skip = { f: Food -> exclude != null && data.contains(f, exclude) }
            val words = Search.words(q).filter { it.length > 2 }
            val found = suggestions(data, q, 8, skip).ifEmpty { if (words.isEmpty()) emptyList() else
                data.foods.filter { f -> !f.archived && !skip(f) && words.any { Search.key(f).contains(it) } }.take(8) }
            found.forEach { f ->
                Text(foodLabel(f) + "  ·  ${kcal(data.per100(f))}/100g", Modifier.fillMaxWidth().clickable { pick(f) }.padding(vertical = 8.dp))
            }
            if (create != null && q.isNotBlank()) TextButton({ create(q.trim()) }) { Text("＋ New ingredient \"${q.trim()}\"") }
        }
    }
}

@Composable
fun StepEditor(n: Int, st: Step, itemNames: List<String>, actions: Actions, change: (Step) -> Unit, remove: () -> Unit, up: (() -> Unit)?) {
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Step ${n + 1}", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                if (up != null) TextButton(up) { Text("↑") }
                TextButton(remove) { Text("✕") }
            }
            OutlinedTextField(st.text, { change(st.copy(text = it)) }, Modifier.fillMaxWidth(), label = { Text("What to do") })
            if (itemNames.isNotEmpty()) {
                Text("Uses", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium)
                LazyRow {
                    itemsIndexed(itemNames) { i, nm ->
                        FilterChip(i in st.items, { change(st.copy(items = if (i in st.items) st.items - i else (st.items + i).sorted())) },
                            { Text(nm) }, Modifier.padding(end = 4.dp))
                    }
                }
            }
            StepImage(st.image, actions.imageDir, Modifier.fillMaxWidth().height(160.dp))
            Row {
                TextButton({ actions.pickImage { change(st.copy(image = it)) } }) { Text(if (st.image == null) "＋ Picture" else "Change picture") }
                if (st.image != null) TextButton({ change(st.copy(image = null)) }) { Text("Remove picture") }
            }
        }
    }
}

@Composable
fun StepImage(name: String?, dir: File?, modifier: Modifier) {
    if (name == null || dir == null) return
    val bmp = remember(name) {
        runCatching {
            val f = File(dir, name)
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 900) s *= 2
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
        }.getOrNull()
    }
    if (bmp != null) Image(bmp, null, modifier.clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
}

/** A recipe, dish or restaurant dish: what it's made of, its kcal, variations, steps, and what's in it down to the ingredients. */
@Composable
fun FoodView(data: Data, f: Food, nav: Nav) {
    var factor by remember { mutableDoubleStateOf(1.0) }
    var base by remember { mutableIntStateOf(-1) }
    var have by remember { mutableStateOf("") }
    var vid by remember { mutableStateOf<String?>(null) }
    var raw by remember { mutableStateOf(false) }
    val v = f.variation(vid)
    val items = f.itemsFor(vid)
    val p = data.per100(f, vid)
    val total = Calc.madeKcal(f, data.foodById, variation = vid)
    val weight = Calc.weight(f, vid)
    val rawW = Calc.rawWeight(f, vid)
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
    FormTop(f.name, nav.close) { TextButton({ nav.open(Page.EditFood(f)) }) { Text("Edit") } }
    LazyColumn(Modifier.weight(1f).testTag("foodview"), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (f.kind == Kind.RESTAURANT) Logo(data.website(f.place), 28.dp, Modifier.padding(end = 8.dp))
                Text(Kind.label(f.kind) + if (f.place.isNotBlank()) " · ${f.place}" else "", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (f.archived) data.foodById[data.latest(f.id)]?.takeIf { it.id != f.id }?.let { n ->
                Text("Older version, kept for past meals. Newest: ${n.name} ›", Modifier.clickable { nav.open(Page.ViewFood(n.id)) }.padding(vertical = 4.dp), color = Amber)
            }
            Text(when {
                Calc.published(f) -> "${kcal(f.statedKcal)} kcal a portion (published)" + if (Calc.weightKnown(f)) " · ${num(weight)} g · ${kcal(p)} kcal / 100 g" else ""
                p == null -> "Incomplete: something has no kcal value"
                else -> "${kcal(p)} kcal / 100 g · ${kcal(total)} kcal in ${num(weight)} g"
            }, fontWeight = FontWeight.SemiBold, color = if (p == null) Amber else MaterialTheme.colorScheme.onSurface)
            if (f.kind != Kind.RESTAURANT) Text(when (val w = f.weighedFor(vid)) {
                null -> "Not weighed after cooking: assumes no water lost"
                else -> "Weighed after cooking: ${num(w)} g from ${num(rawW)} g raw" + if (w < rawW) " (${num((rawW - w) * 100 / rawW)}% water lost)" else ""
            }, style = MaterialTheme.typography.bodySmall, color = if (f.weighedFor(vid) == null && f.kind == Kind.RECIPE) Amber else MaterialTheme.colorScheme.onSurfaceVariant)
            if (!Calc.published(f)) Calc.portion(f, vid)?.let { pw -> if (p != null) Text("A portion: ${num(pw)} g, ${kcal(p * pw / 100)} kcal", style = MaterialTheme.typography.bodySmall) }
            if (Calc.published(f) && f.items.isNotEmpty()) total?.let { t -> Text("Your breakdown: ${kcal(t)} kcal", style = MaterialTheme.typography.bodySmall) }
            RatioLine(Calc.ratioCheck(data, f, vid))
            if (f.notes.isNotBlank()) Text(f.notes, style = MaterialTheme.typography.bodySmall)
            if (f.source.isNotBlank()) Text("Source: ${f.source}", style = MaterialTheme.typography.bodySmall)
            if (f.made && f.kind != Kind.RESTAURANT) {
                Text("Variations", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                LazyRow {
                    item { FilterChip(vid == null, { vid = null }, { Text("standard") }, Modifier.padding(end = 6.dp)) }
                    items(f.variations) { x -> FilterChip(vid == x.id, { vid = x.id }, { Text(x.name) }, Modifier.padding(end = 6.dp)) }
                    item { AssistChip({ nav.open(Page.EditVariation(f.id, null)) }, { Text("＋ variation") }) }
                }
                if (v != null) TextButton({ nav.open(Page.EditVariation(f.id, v.id)) }) { Text("Edit \"${v.name}\"") }
            }
            Row(Modifier.padding(vertical = 8.dp)) {
                if (f.kind != Kind.RESTAURANT) {
                    Button({ nav.open(Page.Cook(f.id, factor, vid)) }, Modifier.weight(1f)) { Text(if (f.steps.isEmpty()) "Cook (checklist)" else "Cook step by step") }
                    Spacer(Modifier.width(8.dp))
                }
                OutlinedButton({ nav.open(Page.Meal(LocalDate.now(), food = f.id)) }, Modifier.weight(1f)) { Text("Log some") }
            }
            PastMealsLink(data, f, nav)
            if (f.kind != Kind.RESTAURANT) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Scale ", style = MaterialTheme.typography.titleMedium)
                    listOf(0.5, 1.0, 2.0).forEach { x -> FilterChip(factor == x && base < 0, { factor = x; base = -1; have = "" }, { Text("×${num(x, 1)}") }, Modifier.padding(end = 6.dp)) }
                    if (factor !in listOf(0.5, 1.0, 2.0)) Text("×${num(factor, 2)}", fontWeight = FontWeight.SemiBold)
                }
                Text("Or tap an ingredient to scale to the amount you have.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(if (f.kind == Kind.RESTAURANT) "On the plate" else "Made of", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
        }
        itemsIndexed(items) { i, it ->
            val sub = it.foodId?.let { id -> data.foodById[id] }
            val swapped = v != null && f.items.none { b -> b.foodId == it.foodId && b.grams == it.grams }
            Column(Modifier.fillMaxWidth().clickable { if (sub?.made == true) nav.open(Page.ViewFood(sub.id)) else { base = i; have = "" } }.padding(vertical = 8.dp)) {
                Row {
                    Text((sub?.let { s -> foodLabel(s) } ?: it.name) + if (swapped) "  (changed)" else "", Modifier.weight(1f),
                        color = if (swapped) Amber else MaterialTheme.colorScheme.onSurface)
                    Text("${num(it.grams * factor, 1)} g", fontWeight = FontWeight.SemiBold)
                    Text("  " + kcal(Calc.itemKcal(it, data.foodById)?.times(factor)), Modifier.width(64.dp), textAlign = TextAlign.End,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (base == i) AmountField("I have (g)", have, { x ->
                    have = x
                    Expr.eval(x)?.let { g -> if (it.grams > 0) factor = g / it.grams }
                }, Modifier.fillMaxWidth())
            }
            HorizontalDivider()
        }
        item {
            if (v != null) f.items.filter { b -> items.none { it.foodId == b.foodId && it.name == b.name } }.forEach { b ->
                Text("Left out: ${b.name}", style = MaterialTheme.typography.bodySmall, color = Amber)
            }
            TextButton({ raw = !raw }) { Text(if (raw) "Hide raw ingredients" else "All raw ingredients in 100 g") }
            if (raw) Breakdown(data, f, 100.0, vid)
            val users = data.usersOf(f.id)
            if (users.isNotEmpty()) {
                Text("Used in", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                users.forEach { u -> Text(foodLabel(u) + " ›", Modifier.fillMaxWidth().clickable { nav.open(Page.ViewFood(u.id)) }.padding(vertical = 6.dp)) }
            }
        }
        if (f.steps.isNotEmpty()) item {
            Text("Steps", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            f.steps.forEachIndexed { i, s -> Text("${i + 1}. ${s.text}", Modifier.padding(vertical = 4.dp)) }
        }
    }
}
}

/** A variation: the standard list with swaps, changed amounts, additions or removals, and its own cooked weight. */
class VariationDraft(f: Food, v: Variation?) {
    val id = v?.id ?: newId()
    var name by mutableStateOf(v?.name ?: "")
    var finished by mutableStateOf((v?.finishedWeight)?.let { num(it, 1) } ?: "")
    val parts = Components(v?.items ?: f.items)
}

@Composable
fun VariationForm(data: Data, f: Food, page: Page.EditVariation, save: (List<Food>) -> Unit, nav: Nav) {
    val v = f.variation(page.variation)
    val d = page.draft ?: VariationDraft(f, v).also { page.draft = it }
    fun built() = Variation(d.id, d.name.trim(), d.parts.build(data), Expr.eval(d.finished))
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
    FormTop(if (v == null) "New variation" else "Edit variation", nav.close) {
        TextButton({
            val vs = if (v == null) f.variations + built() else f.variations.map { if (it.id == v.id) built() else it }
            save(Calc.saveMade(data, f.copy(variations = vs)))
        }, Modifier.testTag("savevariation"), enabled = d.name.isNotBlank()) { Text("Save") }
    }
    LazyColumn(Modifier.weight(1f).testTag("variationform"), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            Text("${f.name}, made differently. Swap, change or remove parts below; the standard recipe stays as it is.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(d.name, { d.name = it }, Modifier.fillMaxWidth().testTag("varname"), label = { Text("Name (e.g. with butter)") }, singleLine = true)
            Text("Tap a part to swap it", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
            ComponentList(data, d.parts, f.id, nav, base = f.items, roles = f.ratio?.let { data.ratioById[it] }?.roles)
            RatioLine(Calc.ratioCheck(data, f, items = d.parts.build(data)))
            AmountField("Weighed after cooking, g (empty = as the standard: ${f.finishedWeight?.let { num(it) } ?: "not weighed"})", d.finished, { d.finished = it },
                Modifier.fillMaxWidth().padding(top = 8.dp), " g")
            val b = f.copy(variations = listOf(built()))
            val p = Calc.per100(b, data.foodById, emptySet(), b.variations[0].id)
            Text(if (p == null) "Incomplete" else "${kcal(p)} kcal / 100 g (standard ${kcal(data.per100(f))})", Modifier.padding(vertical = 8.dp),
                fontWeight = FontWeight.SemiBold)
            if (v != null) OutlinedButton({ save(Calc.saveMade(data, f.copy(variations = f.variations.filter { it.id != v.id }))) }, Modifier.fillMaxWidth()) {
                Text("Delete this variation")
            }
        }
    }
}
}

@Composable
fun CookView(data: Data, f: Food, factor: Double, variation: String?, actions: Actions, close: () -> Unit) {
    val done = remember { mutableStateListOf<Int>() }
    val items = f.itemsFor(variation)
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { FormTop(f.name + (f.variation(variation)?.let { " (${it.name})" } ?: "") + if (factor != 1.0) " ×${num(factor, 2)}" else "", close) }
        if (f.steps.isEmpty()) {
            item { Text("No steps yet: edit the recipe to add them. Ingredients:", Modifier.padding(vertical = 8.dp)) }
            itemsIndexed(items) { i, it ->
                Row(Modifier.fillMaxWidth().clickable { if (i in done) done.remove(i) else done.add(i) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(i in done, null)
                    Text("${it.name}  ${num(it.grams * factor, 1)} g")
                }
            }
        }
        itemsIndexed(f.steps) { i, s ->
            val isDone = i in done
            Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(bottom = 12.dp)) {
                    StepImage(s.image, actions.imageDir, Modifier.fillMaxWidth().aspectRatio(1f))
                    Column(Modifier.padding(horizontal = 14.dp)) {
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}", Modifier.padding(end = 10.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold)
                            Text(s.text, style = MaterialTheme.typography.bodyLarge,
                                color = if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                        }
                        val its = s.items.mapNotNull { items.getOrNull(it) }
                        if (its.isNotEmpty()) LazyRow(Modifier.padding(top = 8.dp)) {
                            items(its) { it ->
                                AssistChip({}, { Text("${it.name} ${num(it.grams * factor, 1)} g") }, Modifier.padding(end = 6.dp))
                            }
                        }
                        Row(Modifier.clickable { if (isDone) done.remove(i) else done.add(i) }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(isDone, null); Text("Done")
                        }
                    }
                }
            }
        }
    }
}

/** Draft with AI: the ingredients and their raw weights from a list, a photo or both, put in the form as guesses to check. */
@Composable
fun DraftWithAi(data: Data, d: FoodDraft, actions: Actions) {
    val draft = actions.draft ?: return
    if (d.aiBusy) LaunchedEffect(Unit) {
        d.aiError = ""
        try {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { draft(d.aiText.trim(), d.aiPhoto, d.kind, AiReader.foodList(data)) }
            if (r.items.isEmpty()) d.aiError = "The AI found no ingredients in that" else d.useDraft(data, r)
        } catch (e: Exception) { d.aiError = "Couldn't draft it (${e.message})" }
        d.aiBusy = false
    }
    Column(Modifier.padding(top = 12.dp)) {
        if (!d.aiOpen && !d.aiBusy) OutlinedButton({ d.aiOpen = true }, Modifier.fillMaxWidth().testTag("draftai")) { Text("✨ Draft with AI from a list or photo") }
        else Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(10.dp)) {
                Text("Draft with AI", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(d.aiText, { d.aiText = it }, Modifier.fillMaxWidth().testTag("drafttext"), enabled = !d.aiBusy,
                    label = { Text("Ingredients, with any amounts you know") }, placeholder = { Text("1 kg chicken wings, a daikon, ginger, 4 tbsp soy sauce") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (d.aiPhoto != null) {
                        Text("Photo added", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton({ d.aiPhoto = null }, enabled = !d.aiBusy) { Text("Remove") }
                    } else {
                        TextButton({ actions.takePhoto { b -> if (b != null) d.aiPhoto = b } }, Modifier.testTag("takephoto")) { Text("📷 Take photo") }
                        TextButton({ actions.choosePhoto { b -> if (b != null) d.aiPhoto = b } }, Modifier.testTag("choosephoto")) { Text("🖼 Choose photo") }
                    }
                }
                if (d.aiBusy) {
                    Text("Drafting… usually 5 to 15 s", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
                } else Row {
                    Button({ d.aiBusy = true }, Modifier.weight(1f).testTag("dodraft"), enabled = d.aiText.isNotBlank() || d.aiPhoto != null) {
                        Text(if (d.parts.items.isEmpty()) "Draft" else "Draft (replaces the ${d.parts.items.size} listed)", maxLines = 1)
                    }
                    TextButton({ d.aiOpen = false }) { Text("Close") }
                }
                if (d.aiError.isNotBlank()) Text(d.aiError, color = Amber, style = MaterialTheme.typography.bodySmall)
            }
        }
        d.aiDrafted?.let { dr ->
            Text("Drafted by AI: amounts marked \"AI guess\" are estimates, so change any you know." +
                (if (d.kind == Kind.RECIPE && dr.cookedGrams != null) " The cooked weight is a guess too: weigh the dish if you can." else ""),
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = Amber)
        }
    }
}

/** A chain's published kcal for a restaurant dish (and its weight, if given): typed in, or found on the web by the AI. */
@Composable
fun PublishedFigures(d: FoodDraft, actions: Actions) {
    Text("Published by the chain", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
    Text("Chains publish the kcal of what they sell. With that, you log it as 1 portion: no weighing.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row {
        AmountField("kcal a portion", d.stated, { d.stated = it }, Modifier.weight(1f).testTag("statedkcal"), " kcal")
        Spacer(Modifier.width(8.dp))
        AmountField("Its weight, g (if given)", d.finished, { d.finished = it }, Modifier.weight(1f).testTag("portionweight"), " g")
    }
    val look = actions.published ?: return
    val dish = d.name.trim(); val place = d.place.trim()
    OutlinedButton({ d.pubFound = null; d.pubError = ""; d.pubAsked = dish to place }, Modifier.fillMaxWidth().testTag("lookuppublished"),
        enabled = dish.isNotBlank() && place.isNotBlank() && d.pubAsked == null) {
        Text(if (d.pubAsked != null) "Searching the web…" else "🔍 Look up ${place.ifBlank { "the chain" }}'s figures")
    }
    d.pubAsked?.let { (n, p) ->
        LaunchedEffect(n to p) {
            try { d.pubFound = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { look(n, p) } }
            catch (e: Exception) { d.pubError = "Couldn't look it up: ${e.message}" }
            d.pubAsked = null
        }
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
        Text("Usually 10 to 20 s", style = MaterialTheme.typography.bodySmall)
    }
    if (d.pubError.isNotBlank()) Text(d.pubError, style = MaterialTheme.typography.bodySmall, color = Amber)
    d.pubFound?.let { r ->
        Card(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("publishedfound")) {
            Column(Modifier.padding(12.dp)) {
                if (r.found) {
                    Text("${r.name.ifBlank { dish }}: ${kcal(r.kcal)} kcal" + (r.grams?.let { " · ${num(it)} g" } ?: ""), fontWeight = FontWeight.SemiBold)
                    if (r.note.isNotBlank()) Text(r.note, style = MaterialTheme.typography.bodySmall)
                    if (r.source.isNotBlank()) Text(r.source, Modifier.clickable { actions.openUrl(r.source) }, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row {
                        Button({
                            d.stated = num(r.kcal!!, 1); r.grams?.let { d.finished = num(it, 1) }
                            if (r.source.isNotBlank()) d.source = r.source
                            d.website = r.website; d.pubFound = null
                        }, Modifier.testTag("usepublished")) { Text("Use these") }
                        TextButton({ d.pubFound = null }) { Text("Close") }
                    }
                } else {
                    Text("No published figure found" + if (r.note.isNotBlank()) ": ${r.note}" else ".", style = MaterialTheme.typography.bodySmall)
                    TextButton({ d.pubFound = null }) { Text("Close") }
                }
            }
        }
    }
}
