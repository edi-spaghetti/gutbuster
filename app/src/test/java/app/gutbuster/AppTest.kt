package app.gutbuster

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate

class FakeRepo(start: List<Any> = emptyList()) : Repository {
    private val rows = LinkedHashMap<String, Pair<String, JSONObject>>()
    private val flow = MutableStateFlow(Data())
    override val data: StateFlow<Data> get() = flow
    init { put(start) }
    private fun reload() { flow.value = Json.data(rows.values.toList()) }
    override fun put(items: List<Any>) { items.forEach { val (k, j) = Json.encode(it); rows[j.getString("id")] = k to j }; reload() }
    override fun delete(item: Any) { rows.remove(Json.id(item)); reload() }
    override fun replaceAll(items: List<Any>) { rows.clear(); put(items) }
}

@RunWith(RobolectricTestRunner::class)
class AppTest {
    @get:Rule val compose = createComposeRule()
    private val today = LocalDate.now()

    private fun sample(): List<Any> {
        val oats = Food("oats", "porridge oats", 375.0, notes = "tesco")
        val milk = Food("milk", "whole milk", 66.0)
        val porridge = Food("porridge", "porridge", recipe = true, items = listOf(Item("oats", "porridge oats", 50.0), Item("milk", "whole milk", 250.0)),
            steps = listOf(Step("Simmer the oats in the milk", listOf(0, 1)), Step("Stir until thick")), source = "https://example.com/x")
        return listOf(Profile(182.0, LocalDate.of(1990, 1, 1)), oats, milk, porridge,
            Entry(date = today, name = "whole milk", foodId = "milk", grams = 200.0, kcal = 132.0, kcalSource = "food"),
            Entry(date = today, name = "dinner at a friend's", kcal = null, notes = "ask for recipe"),
            Entry(date = today.minusDays(1), name = "porridge oats", foodId = "oats", grams = 140.0, gramsText = "199-59", kcal = 525.0, kcalSource = "food"),
            Weight(date = today.minusDays(10), kg = 68.4), Weight(date = today, kg = 68.0),
            Exercise(date = today, kind = "run", intensity = 2, minutes = 30.0, kcal = 320.0, km = 5.0),
            DayNote(date = today, text = "pizza party"))
    }

    @Test fun everyRecordSurvivesABackupRoundTrip() {
        val repo = FakeRepo(sample())
        val text = Json.backup(repo.data.value, null)
        val back = FakeRepo(Json.parseBackup(text).items).data.value
        assertEquals(repo.data.value.copy(), back.copy())
        assertEquals(listOf(0, 1), back.foodById["porridge"]!!.steps[0].items)
        assertEquals("199-59", back.entries.first { it.foodId == "oats" }.gramsText)
        assertTrue(back.entries.any { it.pending })
    }

    @Test fun importingTwiceAddsNothingTheSecondTime() {
        val repo = FakeRepo(sample())
        val p = Json.parseBackup(Json.backup(repo.data.value, null))
        assertTrue(Json.newOnly(p, repo.data.value).isEmpty())
        assertEquals(p.items.size, Json.newOnly(p, Data()).size)
    }

    @Test fun oldFilesWithoutNewFieldsStillLoad() {
        val j = JSONObject("""{"format":"gutbuster-backup","version":1,"foods":[{"id":"a","name":"apple"},
            {"id":"r","name":"r","items":[{"foodId":"a","name":"apple","grams":100}]}],
            "entries":[{"id":"e","date":"2026-12-01","name":"apple","kcal":52}],"profile":[{"id":"profile"}]}""")
        val d = FakeRepo(Json.parseBackup(j.toString()).items).data.value
        assertTrue(d.foodById["r"]!!.recipe)
        assertEquals("given", d.entries.single().kcalSource)
        assertEquals(1.2, d.profile!!.activityFactor, 0.0)
    }

    /** Runs only on the developer's machine, against the converted sheet (never committed). */
    @Test fun theConvertedSheetLoadsAndMatchesItsTotals() {
        val f = File("../private/gutbuster-import.json")
        assumeTrue(f.exists())
        val d = FakeRepo(Json.parseBackup(f.readText()).items).data.value
        assertTrue(d.entries.size > 500)
        val incomplete = d.foods.filter { it.recipe && d.per100(it) == null }
        assertTrue("incomplete recipes: ${incomplete.map { it.name }}", incomplete.isEmpty())
        val l = Calc.learned(d, LocalDate.of(2026, 12, 13))
        println("learned on 13 Dec: $l; formula ${Calc.formulaTarget(d, LocalDate.of(2026, 12, 13))}")
        assertNotNull(l)
    }

    @Test fun todayShowsTotalsAndAddingAFoodUpdatesThem() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onAllNodesWithText("132")[0].assertExists()
        compose.onNodeWithText("1 to fill in: the total is missing them").assertExists()
        compose.onNodeWithText("📝 pizza party").assertExists()
        compose.onNodeWithText("＋ Add food").performClick()
        compose.onNodeWithTag("search").performTextInput("oats")
        compose.onNodeWithText("porridge oats", substring = true).performClick()
        compose.onNodeWithTag("grams").assertTextContains("199-59")   // last amount used comes back
        compose.onNodeWithTag("grams").performTextClearance()
        compose.onNodeWithTag("grams").performTextInput("80")
        compose.onNodeWithText("300 kcal").assertExists()
        compose.onNodeWithTag("save").performScrollTo().performClick()
        compose.onNodeWithText("432").assertExists()
        val e = repo.data.value.entries.first { it.date == today && it.foodId == "oats" }
        assertEquals(300.0, e.kcal!!, 1e-9)
        assertEquals("food", e.kcalSource)
    }

    @Test fun oneOffWithoutKcalIsSavedToFillInLater() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("＋ Add food").performClick()
        compose.onNodeWithTag("search").performTextInput("pad thai")
        compose.onNodeWithText("Log \"pad thai\" as a one-off").performClick()
        compose.onNodeWithTag("save").performScrollTo().performClick()
        assertTrue(repo.data.value.entries.any { it.name == "pad thai" && it.pending })
        compose.onNodeWithText("2 to fill in: the total is missing them").assertExists()
    }

    @Test fun recipeScalesAndCooksStepByStep() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("Foods").performClick()
        compose.onNodeWithText("🍲 porridge").performClick()
        compose.onNodeWithText("×2").performClick()
        compose.onNodeWithText("100 g").assertExists()
        compose.onNodeWithText("Cook step by step").performClick()
        compose.onNodeWithText("Simmer the oats in the milk").assertExists()
        compose.onNodeWithText("porridge oats 100 g").assertExists()
        compose.onNodeWithText("whole milk 500 g").assertExists()
    }

    @Test fun newIngredientCanBeAddedFromFoods() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("Foods").performClick()
        compose.onNodeWithText("＋ Ingredient").performClick()
        compose.onNodeWithTag("name").performTextInput("kimchi")
        compose.onNodeWithTag("per100").performTextInput("15")
        compose.onNodeWithText("Save").performClick()
        assertEquals(15.0, repo.data.value.foods.single { it.name == "kimchi" }.kcalPer100!!, 0.0)
    }

    @Test fun aTypedListIsLoggedAsOneMealThatOpensToItsItems() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("＋ Add food").performClick()
        compose.onNodeWithTag("search").performTextInput("oats 80 g, milk 200 g, steak frites 900 kcal")
        compose.onNodeWithText("Log this list as one meal").performScrollTo().performClick()
        compose.onNodeWithTag("mealname").performTextClearance()
        compose.onNodeWithTag("mealname").performTextInput("dinner at Brea")
        compose.onNodeWithText("1,332 kcal").assertExists()      // 300 + 132 + 900
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("save"))
        compose.onNodeWithTag("save").performClick()
        val e = repo.data.value.entries.single { it.name == "dinner at Brea" }
        assertEquals(listOf("porridge oats", "whole milk", "steak frites"), e.items.map { it.name })
        assertEquals(1332.0, e.kcal!!, 1e-9)
        compose.onNodeWithText("dinner at Brea").performClick()
        compose.onNodeWithText("Edit meal").assertExists()
        compose.onNodeWithTag("mealform").performScrollToNode(hasText("steak frites"))
    }

    @Test fun anEntryWithAWeightIsWorkedOutWhenItsFoodExists() {
        val repo = FakeRepo(sample() + Entry(date = today, name = "kimchi", grams = 100.0))
        compose.setContent { AppUi(repo) }
        compose.waitForIdle()
        assertTrue(repo.data.value.entries.single { it.name == "kimchi" }.pending)
        repo.put(listOf(Food(name = "kimchi", kcalPer100 = 15.0)))
        compose.waitForIdle()
        assertEquals(15.0, repo.data.value.entries.single { it.name == "kimchi" }.kcal!!, 1e-9)
    }

    /** Developer-only: the sheet import plus the 18-19 Dec file, after the app's fill-in pass. */
    @Test fun theLatestDaysFillInFromFoods() {
        val a = File("../private/gutbuster-import.json"); val b = File("../private/gutbuster-2026-12-18-19.json")
        assumeTrue(a.exists() && b.exists())
        val repo = FakeRepo(Json.parseBackup(a.readText()).items + Json.parseBackup(b.readText()).items)
        repo.put(Calc.fillIns(repo.data.value))
        val d = repo.data.value
        listOf("2026-12-17", "2026-12-18", "2026-12-19").map { LocalDate.parse(it) }.forEach { day ->
            println("$day ${kcal(d.dayKcal(day))}: " + d.entriesByDate[day].orEmpty().joinToString { "${it.name}=${kcal(it.kcal)}${if (it.pending) "(pending)" else ""}" })
        }
        assertFalse(d.entries.single { it.name == "coconut water" && it.date == LocalDate.parse("2026-12-17") }.pending)
        assertFalse(d.entries.single { it.name == "ham sandwich" && it.date == LocalDate.parse("2026-12-18") }.pending)
    }
}
