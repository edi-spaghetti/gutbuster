package app.gutbuster

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.LocalDate

@Composable
fun FoodsScreen(data: Data, nav: Nav) {
    var q by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val shown = data.foods.filter { f ->
        (filter == 0 || (filter == 1) == f.recipe) && (q.isBlank() || f.name.lowercase().contains(q.trim().lowercase())) && (!f.archived || q.isNotBlank())
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Search ${data.foods.size} foods") }, singleLine = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf("All", "Recipes", "Ingredients").forEachIndexed { i, s ->
                FilterChip(filter == i, { filter = i }, { Text(s) }, Modifier.padding(end = 6.dp))
            }
            Spacer(Modifier.weight(1f))
        }
        Row {
            OutlinedButton({ nav.open(Page.EditFood(Food(name = q.trim()))) }, Modifier.weight(1f)) { Text("＋ Ingredient") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton({ nav.open(Page.EditFood(Food(name = q.trim(), recipe = true))) }, Modifier.weight(1f)) { Text("＋ Recipe") }
        }
        LazyColumn(Modifier.weight(1f).testTag("foods")) {
            items(shown, key = { it.id }) { f ->
                Row(Modifier.fillMaxWidth().clickable { nav.open(if (f.recipe) Page.ViewRecipe(f.id) else Page.EditFood(f)) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((if (f.recipe) "🍲 " else "") + f.name + if (f.archived) " (hidden)" else "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val used = data.usage[f.id]?.first ?: 0
                        val sub = listOfNotNull(if (f.recipe) "${f.items.size} ingredients" + if (f.steps.isNotEmpty()) " · ${f.steps.size} steps" else "" else null,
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

/** Where a food is used, so deleting it never silently breaks a recipe. */
fun usedIn(data: Data, f: Food) = data.foods.filter { r -> r.id != f.id && r.items.any { it.foodId == f.id } }

@Composable
fun FoodForm(data: Data, food: Food, actions: Actions, save: (Food) -> Unit, delete: (Food) -> Unit, cancel: () -> Unit) {
    var name by remember { mutableStateOf(food.name) }
    var per100 by remember { mutableStateOf(food.kcalPer100?.let { num(it, 1) } ?: "") }
    var notes by remember { mutableStateOf(food.notes) }
    var source by remember { mutableStateOf(food.source) }
    val items = remember { mutableStateListOf(*food.items.toTypedArray()) }
    val gramsText = remember { mutableStateListOf(*food.items.map { it.gramsText.ifBlank { num(it.grams, 1) } }.toTypedArray()) }
    var finished by remember { mutableStateOf(food.finishedWeight?.let { num(it, 1) } ?: "") }
    val steps = remember { mutableStateListOf(*food.steps.toTypedArray()) }
    var adding by remember { mutableStateOf(false) }
    val existing = data.foodById.containsKey(food.id)

    fun build(): Food {
        val its = items.mapIndexed { i, it -> it.copy(grams = Expr.eval(gramsText[i]) ?: it.grams, gramsText = Expr.keep(gramsText[i])) }
        return food.copy(name = name.trim(), kcalPer100 = if (food.recipe) null else Expr.eval(per100), notes = notes.trim(), source = source.trim(),
            items = its, finishedWeight = Expr.eval(finished), steps = steps.toList())
    }
    fun removeItem(i: Int) {
        items.removeAt(i); gramsText.removeAt(i)
        steps.indices.forEach { s -> steps[s] = steps[s].copy(items = steps[s].items.filter { it != i }.map { if (it > i) it - 1 else it }) }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            FormTop(when { !existing && food.recipe -> "New recipe"; !existing -> "New ingredient"; else -> "Edit" }, cancel) {
                TextButton({ save(build()) }, enabled = name.isNotBlank() && (food.recipe || Expr.eval(per100) != null)) { Text("Save") }
            }
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("name"), label = { Text("Name") }, singleLine = true)
            if (!food.recipe) AmountField("kcal per 100 g", per100, { per100 = it }, Modifier.fillMaxWidth().testTag("per100"))
            OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes (brand, shop...)") })
        }
        if (food.recipe) {
            item { Text("Ingredients", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium) }
            itemsIndexed(items) { i, it ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(it.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val k = Calc.itemKcal(it.copy(grams = Expr.eval(gramsText[i]) ?: it.grams), data.foodById)
                        Text(if (k == null) "no kcal value" else "${kcal(k)} kcal", style = MaterialTheme.typography.bodySmall,
                            color = if (k == null) Amber else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    AmountField("g", gramsText[i], { v -> gramsText[i] = v }, Modifier.width(120.dp))
                    TextButton({ removeItem(i) }) { Text("✕") }
                }
            }
            item {
                if (adding) FoodPicker(data, exclude = food.id, pick = { f ->
                    items.add(Item(f.id, f.name, 0.0)); gramsText.add(""); adding = false
                }, cancel = { adding = false })
                else OutlinedButton({ adding = true }, Modifier.fillMaxWidth()) { Text("＋ Add ingredient") }
                val b = build()
                val sum = b.items.sumOf { it.grams }
                AmountField("Cooked weight, g (empty = ${num(sum)} g, the total)", finished, { finished = it }, Modifier.fillMaxWidth().padding(top = 8.dp))
                val p = Calc.per100(b, data.foodById + (b.id to b), emptySet())
                val total = Calc.recipeKcal(b, data.foodById + (b.id to b))
                Text(if (p == null) "Incomplete: an ingredient has no kcal value" else "${kcal(total)} kcal in all · ${kcal(p)} kcal / 100 g",
                    Modifier.padding(vertical = 8.dp), fontWeight = FontWeight.SemiBold, color = if (p == null) Amber else MaterialTheme.colorScheme.onSurface)
                OutlinedTextField(source, { source = it }, Modifier.fillMaxWidth(), label = { Text("Source (link, book...)") }, singleLine = true)
                Text("Steps", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
            }
            itemsIndexed(steps) { s, st ->
                StepEditor(s, st, items.map { it.name }, actions,
                    change = { steps[s] = it }, remove = { steps.removeAt(s) },
                    up = if (s > 0) ({ val t = steps[s]; steps[s] = steps[s - 1]; steps[s - 1] = t }) else null)
            }
            item { OutlinedButton({ steps.add(Step("")) }, Modifier.fillMaxWidth()) { Text("＋ Add step") } }
        }
        item {
            if (existing) {
                val users = usedIn(data, food)
                Spacer(Modifier.height(24.dp))
                if (users.isEmpty()) OutlinedButton({ delete(food) }, Modifier.fillMaxWidth()) { Text("Delete") }
                else {
                    Text("Used in ${users.joinToString { it.name }}", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton({ save(build().copy(archived = !food.archived)) }, Modifier.fillMaxWidth()) {
                        Text(if (food.archived) "Show in search again" else "Hide from search")
                    }
                }
                Text("Log entries keep their kcal whatever happens to the food.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun FoodPicker(data: Data, exclude: String?, pick: (Food) -> Unit, cancel: () -> Unit, start: String = "", extra: (@Composable () -> Unit)? = null) {
    var q by remember { mutableStateOf(start) }
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(q, { q = it }, Modifier.weight(1f).testTag("pick"), label = { Text("Find ingredient or recipe") }, singleLine = true)
                TextButton(cancel) { Text("Cancel") }
            }
            extra?.invoke()
            val words = q.lowercase().split(" ").filter { it.length > 2 }
            val found = suggestions(data, q, limit = 8).ifEmpty { if (words.isEmpty()) emptyList() else
                data.foods.filter { f -> !f.archived && words.any { f.name.lowercase().contains(it) } }.take(8) }
            found.filter { it.id != exclude }.forEach { f ->
                Text((if (f.recipe) "🍲 " else "") + f.name + "  ·  ${kcal(data.per100(f))}/100g",
                    Modifier.fillMaxWidth().clickable { pick(f) }.padding(vertical = 8.dp))
            }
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

@Composable
fun RecipeView(data: Data, f: Food, actions: Actions, nav: Nav) {
    var factor by remember { mutableDoubleStateOf(1.0) }
    var base by remember { mutableIntStateOf(-1) }
    var have by remember { mutableStateOf("") }
    val p = data.per100(f)
    val total = Calc.recipeKcal(f, data.foodById)
    val weight = Calc.recipeWeight(f)
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item {
            FormTop(f.name, nav.close) { TextButton({ nav.open(Page.EditFood(f)) }) { Text("Edit") } }
            Text(if (p == null) "Incomplete: an ingredient has no kcal value" else "${kcal(p)} kcal / 100 g · ${kcal(total)} kcal in ${num(weight)} g" +
                if (f.finishedWeight != null) " cooked" else "", fontWeight = FontWeight.SemiBold, color = if (p == null) Amber else MaterialTheme.colorScheme.onSurface)
            if (f.notes.isNotBlank()) Text(f.notes, style = MaterialTheme.typography.bodySmall)
            if (f.source.isNotBlank()) Text("Source: ${f.source}", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.padding(vertical = 8.dp)) {
                Button({ nav.open(Page.Cook(f.id, factor)) }, Modifier.weight(1f)) { Text(if (f.steps.isEmpty()) "Cook (checklist)" else "Cook step by step") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton({ nav.open(Page.AddEntry(LocalDate.now(), food = f.id)) }, Modifier.weight(1f)) { Text("Log some") }
            }
            Text("Scale", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf(0.5, 1.0, 2.0).forEach { x -> FilterChip(factor == x && base < 0, { factor = x; base = -1; have = "" }, { Text("×${num(x, 1)}") }, Modifier.padding(end = 6.dp)) }
                if (factor != 1.0) Text("×${num(factor, 2)}", fontWeight = FontWeight.SemiBold)
            }
            Text("Or tap an ingredient to scale to the amount you have.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Ingredients", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
        }
        itemsIndexed(f.items) { i, it ->
            Column(Modifier.fillMaxWidth().clickable { base = i; have = "" }.padding(vertical = 8.dp)) {
                Row {
                    Text(it.name, Modifier.weight(1f))
                    Text("${num(it.grams * factor, 1)} g", fontWeight = FontWeight.SemiBold)
                    Text("  " + kcal(Calc.itemKcal(it, data.foodById)?.times(factor)), Modifier.width(64.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (base == i) AmountField("I have (g)", have, { v ->
                    have = v
                    Expr.eval(v)?.let { g -> if (it.grams > 0) factor = g / it.grams }
                }, Modifier.fillMaxWidth())
            }
            HorizontalDivider()
        }
        if (f.steps.isNotEmpty()) item {
            Text("Steps", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            f.steps.forEachIndexed { i, s -> Text("${i + 1}. ${s.text}", Modifier.padding(vertical = 4.dp)) }
        }
    }
}

@Composable
fun CookView(data: Data, f: Food, factor: Double, actions: Actions, close: () -> Unit) {
    val done = remember { mutableStateListOf<Int>() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { FormTop(f.name + if (factor != 1.0) " ×${num(factor, 2)}" else "", close) }
        if (f.steps.isEmpty()) {
            item { Text("No steps yet: edit the recipe to add them. Ingredients:", Modifier.padding(vertical = 8.dp)) }
            itemsIndexed(f.items) { i, it ->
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
                        val its = s.items.mapNotNull { f.items.getOrNull(it) }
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
