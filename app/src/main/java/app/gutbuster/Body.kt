package app.gutbuster

import app.common.updater.UpdateSection
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun WeightScreen(data: Data, save: (List<Any>) -> Unit, delete: (Any) -> Unit) {
    var editing by remember { mutableStateOf<Weight?>(null) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var kg by remember { mutableStateOf("") }
    val today = LocalDate.now()
    val trend = Calc.trend(data.weights, today)
    val recent = data.weights.filter { !it.date.isBefore(today.minusDays(28)) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text("Weight", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
            if (trend.isNotEmpty()) {
                val slope = if (recent.size >= 2) Calc.slopePerDay(recent) * 7 else null
                Text("Trend ${num(trend.last().second, 1)} kg" + (slope?.let { " · ${if (it >= 0) "+" else ""}${num(it, 2)} kg/week over 4 weeks" } ?: ""),
                    fontWeight = FontWeight.SemiBold)
                WeightChart(data.weights, trend, Modifier.fillMaxWidth().height(200.dp).padding(vertical = 8.dp))
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    DayBar(date, { date = it })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AmountField("kg", kg, { kg = it }, Modifier.weight(1f).testTag("kg"))
                        Spacer(Modifier.width(8.dp))
                        Button({
                            Expr.eval(kg)?.let { v -> save(listOf(editing?.copy(date = date, kg = v) ?: Weight(date = date, kg = v))) }
                            kg = ""; editing = null; date = LocalDate.now()
                        }, enabled = Expr.eval(kg)?.let { it in 20.0..400.0 } == true) { Text(if (editing == null) "Add" else "Update") }
                    }
                    if (editing != null) Row {
                        TextButton({ editing = null; kg = ""; date = LocalDate.now() }) { Text("Cancel edit") }
                        TextButton({ editing?.let(delete); editing = null; kg = "" }) { Text("Delete this weigh-in") }
                    }
                }
            }
        }
        items(data.weights.reversed(), key = { it.id }) { w ->
            Row(Modifier.fillMaxWidth().clickable { editing = w; date = w.date; kg = num(w.kg, 1) }.padding(vertical = 10.dp)) {
                Text(dayLabel(w.date) + if (w.date.year != today.year) " ${w.date.year}" else "", Modifier.weight(1f))
                Text("${num(w.kg, 1)} kg", fontWeight = FontWeight.SemiBold)
            }
            HorizontalDivider()
        }
    }
}

@Composable
fun WeightChart(ws: List<Weight>, trend: List<Pair<LocalDate, Double>>, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outlineVariant
    val from = trend.first().first.coerceAtLeast(trend.last().first.minusDays(180))
    val shownT = trend.filter { !it.first.isBefore(from) }
    val shownW = ws.filter { !it.date.isBefore(from) }
    val lo = (shownW.map { it.kg } + shownT.map { it.second }).min() - 0.5
    val hi = (shownW.map { it.kg } + shownT.map { it.second }).max() + 0.5
    val span = ChronoUnit.DAYS.between(from, shownT.last().first).coerceAtLeast(1).toFloat()
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            fun x(d: LocalDate) = ChronoUnit.DAYS.between(from, d) / span * size.width
            fun y(kg: Double) = ((hi - kg) / (hi - lo)).toFloat() * size.height
            var k = kotlin.math.ceil(lo)
            while (k < hi) { drawLine(grid, Offset(0f, y(k)), Offset(size.width, y(k))); k += 1.0 }
            shownW.forEach { drawCircle(dot, 3.dp.toPx(), Offset(x(it.date), y(it.kg))) }
            val p = Path()
            shownT.forEachIndexed { i, (d, v) -> if (i == 0) p.moveTo(x(d), y(v)) else p.lineTo(x(d), y(v)) }
            drawPath(p, line, style = Stroke(3.dp.toPx()))
        }
        Text("${num(hi - 0.5, 1)}", Modifier.align(Alignment.TopStart), style = MaterialTheme.typography.labelSmall)
        Text("${num(lo + 0.5, 1)}", Modifier.align(Alignment.BottomStart), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
fun ExerciseScreen(data: Data, save: (List<Any>) -> Unit, delete: (Any) -> Unit) {
    var editing by remember { mutableStateOf<Exercise?>(null) }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var kind by remember { mutableStateOf("walk") }
    var minutes by remember { mutableStateOf("") }
    var km by remember { mutableStateOf("") }
    var kc by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    fun reset() { editing = null; date = LocalDate.now(); kind = "walk"; minutes = ""; km = ""; kc = ""; notes = "" }
    val today = LocalDate.now()
    val week = data.exercises.filter { !it.date.isBefore(today.minusDays(6)) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text("Exercise", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
            Text("Last 7 days: ${kcal(week.sumOf { it.kcal ?: 0.0 })} kcal · ${num(week.sumOf { it.km ?: 0.0 }, 1)} km · ${week.size} sessions",
                style = MaterialTheme.typography.bodyMedium)
            Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(12.dp)) {
                    DayBar(date, { date = it })
                    Row { listOf("walk", "run", "other").forEach { k -> FilterChip(kind == k, { kind = k }, { Text(k) }, Modifier.padding(end = 6.dp)) } }
                    Row {
                        AmountField("minutes", minutes, { minutes = it }, Modifier.weight(1f))
                        Spacer(Modifier.width(6.dp))
                        AmountField("km", km, { km = it }, Modifier.weight(1f))
                        Spacer(Modifier.width(6.dp))
                        AmountField("kcal", kc, { kc = it }, Modifier.weight(1f).testTag("exkcal"))
                    }
                    OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, singleLine = true)
                    Row {
                        Button({
                            val e = (editing ?: Exercise(date = date)).copy(date = date, kind = kind, intensity = if (kind == "run") 2 else 1,
                                minutes = Expr.eval(minutes), km = Expr.eval(km), kcal = Expr.eval(kc), notes = notes.trim())
                            save(listOf(e)); reset()
                        }, enabled = Expr.eval(kc) != null || Expr.eval(minutes) != null) { Text(if (editing == null) "Add" else "Update") }
                        if (editing != null) {
                            TextButton(::reset) { Text("Cancel") }
                            TextButton({ editing?.let(delete); reset() }) { Text("Delete") }
                        }
                    }
                }
            }
        }
        items(data.exercises, key = { it.id }) { e ->
            Row(Modifier.fillMaxWidth().clickable {
                editing = e; date = e.date; kind = e.kind; minutes = e.minutes?.let { num(it) } ?: ""; km = e.km?.let { num(it, 2) } ?: ""
                kc = e.kcal?.let { num(it) } ?: ""; notes = e.notes
            }.padding(vertical = 10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("${dayLabel(e.date)} · ${e.kind}")
                    val sub = listOfNotNull(e.minutes?.let { "${num(it)} min" }, e.km?.let { "${num(it, 2)} km" }, e.notes.ifBlank { null }).joinToString(" · ")
                    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(kcal(e.kcal), fontWeight = FontWeight.SemiBold)
            }
            HorizontalDivider()
        }
    }
}

@Composable
fun MoreScreen(data: Data, save: (List<Any>) -> Unit, actions: Actions) {
    val p0 = data.profile ?: Profile()
    var height by remember(p0) { mutableStateOf(p0.heightCm?.let { num(it, 1) } ?: "") }
    var dob by remember(p0) { mutableStateOf(p0.birthDate?.toString() ?: "") }
    var sex by remember(p0) { mutableStateOf(p0.sex) }
    var factor by remember(p0) { mutableDoubleStateOf(p0.activityFactor) }
    var mode by remember(p0) { mutableStateOf(p0.targetMode) }
    var goal by remember(p0) { mutableStateOf(p0.goalKcalPerDay.toString()) }
    var restoring by remember { mutableStateOf<File?>(null) }
    val today = LocalDate.now()
    val born = runCatching { LocalDate.parse(dob.trim()) }.getOrNull()
    val p = Profile(Expr.eval(height), born, sex, factor, mode, goal.trim().toIntOrNull() ?: 0)
    val changed = p != p0
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text("Your target", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge)
            val preview = data.copy(profile = p)
            val learned = Calc.learned(preview, today)
            val formula = Calc.formulaTarget(preview, today)
            Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.padding(12.dp)) {
                    if (learned != null) {
                        Text("Learned maintenance: ${kcal(learned.maintenance)} kcal/day", fontWeight = FontWeight.SemiBold)
                        Text("You ate ${kcal(learned.avgIntake)} a day on ${learned.intakeDays} complete days in the last 4 weeks, and your weight went " +
                            "${if (learned.kgPerWeek >= 0) "up" else "down"} ${num(abs(learned.kgPerWeek), 2)} kg a week (${learned.weighIns} weigh-ins). " +
                            "1 kg ≈ 7,700 kcal, so your body burns about ${kcal(learned.maintenance)}.", style = MaterialTheme.typography.bodySmall)
                    } else Text("Not enough data to learn your maintenance yet: it needs 2 weeks of complete days and 3 weigh-ins.",
                        style = MaterialTheme.typography.bodySmall)
                    if (formula != null) Text("Formula: ${kcal(formula)} kcal/day (BMR × ${num(factor, 3)} + recent exercise)", Modifier.padding(top = 6.dp))
                    if (learned != null && formula != null) Text("Difference: ${kcal(learned.maintenance - formula)}", style = MaterialTheme.typography.bodySmall)
                }
            }
            Row { listOf("adaptive" to "Use learned", "formula" to "Use formula").forEach { (k, s) -> FilterChip(mode == k, { mode = k }, { Text(s) }, Modifier.padding(end = 6.dp)) } }
            OutlinedTextField(goal, { goal = it }, Modifier.fillMaxWidth(), label = { Text("Adjust target by kcal/day (0 = maintain, -500 ≈ -0.5 kg/week)") }, singleLine = true)

            Text("Profile", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleLarge)
            AmountField("Height (cm)", height, { height = it }, Modifier.fillMaxWidth())
            OutlinedTextField(dob, { dob = it }, Modifier.fillMaxWidth(), label = { Text("Date of birth (YYYY-MM-DD)") }, singleLine = true,
                isError = dob.isNotBlank() && born == null)
            Row { listOf("male", "female").forEach { s -> FilterChip(sex == s, { sex = s }, { Text(s) }, Modifier.padding(end = 6.dp)) } }
            Text("Activity factor (formula only)", style = MaterialTheme.typography.labelLarge)
            Row { listOf(1.2, 1.375, 1.55, 1.725, 1.9).forEach { f -> FilterChip(factor == f, { factor = f }, { Text(num(f, 3)) }, Modifier.padding(end = 4.dp)) } }
            Button({ save(listOf(p)) }, Modifier.fillMaxWidth().padding(top = 8.dp), enabled = changed) { Text(if (changed) "Save profile" else "Saved") }

            UpdateSection(actions.updates)

            Text("Your data", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge)
            Text("${data.entries.size} logs · " + Kind.made.plus(Kind.INGREDIENT).joinToString(" · ") { k -> "${data.foods.count { it.kind == k && !it.archived }} ${Kind.label(k).lowercase()}s" } + " · " +
                "${data.ratios.size} ratios · ${data.weights.size} weigh-ins · ${data.exercises.size} exercise sessions", style = MaterialTheme.typography.bodySmall)
            Text("Everything lives only on this phone. Save a backup somewhere safe (Drive, email to yourself) now and then.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(actions.backup, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Save a full backup") }
            OutlinedButton(actions.import, Modifier.fillMaxWidth()) { Text("Import a backup or sheet export (adds what's missing)") }
            OutlinedButton(actions.exportCsv, Modifier.fillMaxWidth()) { Text("Export food log as CSV") }
            var replacing by remember { mutableStateOf(false) }
            if (!replacing) OutlinedButton({ replacing = true }, Modifier.fillMaxWidth()) { Text("Replace everything with a file…") }
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Wipe this phone's data and load a file? A copy is kept below.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Amber)
                TextButton({ replacing = false; actions.replaceAll() }) { Text("Choose file") }
                TextButton({ replacing = false }) { Text("No") }
            }
            Text("Automatic copies on this phone", Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium)
            actions.backupError().takeIf { it.isNotBlank() }?.let { Text("Last automatic backup failed: $it", color = Amber) }
        }
        items(actions.backups()) { f ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(f.name.removeSuffix(".json"), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                if (restoring == f) {
                    TextButton({ actions.restore(f); restoring = null }) { Text("Replace all data?", color = Amber) }
                    TextButton({ restoring = null }) { Text("No") }
                } else TextButton({ restoring = f }) { Text("Restore") }
            }
        }
    }
}
