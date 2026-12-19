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

/** Clicks through semantics, so a button half off the small test screen still works. */
fun SemanticsNodeInteraction.tap() = performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)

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
        val butter = Food("butter", "butter", 744.0)
        val porridge = Food("porridge", "porridge", kind = Kind.RECIPE, items = listOf(Item("oats", "porridge oats", 50.0), Item("milk", "whole milk", 250.0)),
            steps = listOf(Step("Simmer the oats in the milk", listOf(0, 1)), Step("Stir until thick")), source = "https://example.com/x", finishedWeight = 280.0,
            variations = listOf(Variation("rich", "with butter", listOf(Item("oats", "porridge oats", 50.0), Item("milk", "whole milk", 250.0), Item("butter", "butter", 10.0)))))
        return listOf(Profile(182.0, LocalDate.of(1990, 1, 1)), oats, milk, butter, porridge,
            Entry.one(today, "whole milk", "milk", 200.0, 132.0, createdAt = 1),
            Entry.one(today, "dinner at a friend's", notes = "ask for recipe", createdAt = 2),
            Entry.one(today.minusDays(1), "porridge oats", "oats", 140.0, 525.0, gramsText = "199-59"),
            Weight(date = today.minusDays(10), kg = 68.4), Weight(date = today, kg = 68.0),
            Exercise(date = today, kind = "run", intensity = 2, minutes = 30.0, kcal = 320.0, km = 5.0),
            DayNote(date = today, text = "pizza party"))
    }

    @Test fun everyRecordSurvivesABackupRoundTrip() {
        val repo = FakeRepo(sample() + Entry(date = today, items = listOf(Item("porridge", "porridge", 300.0, "", 400.0, "rich")), label = "second breakfast", place = "home"))
        val text = Json.backup(repo.data.value, null)
        val back = FakeRepo(Json.parseBackup(text).items).data.value
        assertEquals(repo.data.value.copy(), back.copy())
        assertEquals(listOf(0, 1), back.foodById["porridge"]!!.steps[0].items)
        assertEquals("with butter", back.foodById["porridge"]!!.variations.single().name)
        assertEquals("199-59", back.entries.first { it.items.single().foodId == "oats" }.items.single().gramsText)
        assertEquals("rich", back.entries.single { it.label == "second breakfast" }.items.single().variation)
        assertTrue(back.entries.any { it.pending })
    }

    @Test fun importingTwiceAddsNothingTheSecondTime() {
        val repo = FakeRepo(sample())
        val p = Json.parseBackup(Json.backup(repo.data.value, null))
        assertTrue(Json.newOnly(p, repo.data.value).isEmpty())
        assertEquals(p.items.size, Json.newOnly(p, Data()).size)
    }

    /** Data written by v0.1 and v0.2 (and the converted sheet) must load as the same foods and meals. */
    @Test fun oldFilesStillLoad() {
        val j = JSONObject("""{"format":"gutbuster-backup","version":1,"foods":[{"id":"a","name":"apple","kcalPer100":52},
            {"id":"r","name":"r","items":[{"foodId":"a","name":"apple","grams":100}]},
            {"id":"i","name":"pear","recipe":false,"items":[],"kcalPer100":57}],
            "entries":[{"id":"e","date":"2026-12-01","name":"apple","foodId":"a","grams":150,"gramsText":"","kcal":78,"kcalSource":"food","createdAt":5},
              {"id":"p","date":"2026-12-01","name":"dinner at Brea","kcal":null,"kcalSource":"pending"},
              {"id":"m","date":"2026-12-02","name":"burger meal","foodId":null,"grams":null,"kcal":740,"kcalSource":"meal",
               "items":[{"foodId":null,"name":"burger","grams":0,"gramsText":"","kcal":530},{"foodId":"a","name":"apple","grams":100,"gramsText":"","kcal":52}]}],
            "profile":[{"id":"profile"}]}""")
        val d = FakeRepo(Json.parseBackup(j.toString()).items).data.value
        assertEquals(Kind.RECIPE, d.foodById["r"]!!.kind); assertEquals(Kind.INGREDIENT, d.foodById["i"]!!.kind); assertEquals(Kind.INGREDIENT, d.foodById["a"]!!.kind)
        val e = d.entries.single { it.id == "e" }
        assertEquals(listOf(Item("a", "apple", 150.0, "", 78.0)), e.items); assertEquals("apple", e.title); assertEquals(78.0, e.kcal!!, 0.0)
        val p = d.entries.single { it.id == "p" }
        assertTrue(p.pending); assertEquals("dinner at Brea", p.title)
        val m = d.entries.single { it.id == "m" }
        assertEquals("burger meal", m.name); assertEquals(582.0, m.kcal!!, 0.0); assertEquals(2, m.items.size)
        assertEquals(1.2, d.profile!!.activityFactor, 0.0)
    }

    /** Runs only on the developer's machine, against the converted sheet (never committed). */
    @Test fun theConvertedSheetLoadsAndMatchesItsTotals() {
        val f = File("../private/gutbuster-import.json")
        assumeTrue(f.exists())
        val d = FakeRepo(Json.parseBackup(f.readText()).items).data.value
        assertTrue(d.entries.size > 500)
        val incomplete = d.foods.filter { it.made && d.per100(it) == null }
        assertTrue("incomplete recipes: ${incomplete.map { it.name }}", incomplete.isEmpty())
        val l = Calc.learned(d, LocalDate.of(2026, 12, 13))
        println("learned on 13 Dec: $l; formula ${Calc.formulaTarget(d, LocalDate.of(2026, 12, 13))}")
        assertNotNull(l)
    }

    @Test fun todayShowsTotalsAndLoggingAFoodUpdatesThem() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onAllNodesWithText("132")[0].assertExists()
        compose.onNodeWithText("1 to fill in: the total is missing them").assertExists()
        compose.onNodeWithText("📝 pizza party").assertExists()
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithText("breakfast").tap()
        compose.onNodeWithTag("search").performTextInput("oats")
        compose.onNodeWithText("porridge oats", substring = true).tap()
        compose.onNodeWithTag("amount0").assertTextContains("199-59")   // last amount used comes back
        compose.onNodeWithTag("amount0").performTextClearance()
        compose.onNodeWithTag("amount0").performTextInput("80")
        compose.onAllNodesWithText("300 kcal")[0].assertExists()
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("save"))
        compose.onNodeWithTag("save").tap()
        compose.onNodeWithText("432").assertExists()
        val e = repo.data.value.entries.first { it.date == today && it.items.single().foodId == "oats" }
        assertEquals(300.0, e.kcal!!, 1e-9)
        assertEquals("breakfast", e.label)
        compose.onNodeWithTag("today").performScrollToNode(hasText("BREAKFAST"))
    }

    @Test fun anEstimateWithoutKcalIsSavedToFillInLater() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithTag("search").performTextInput("pad thai")
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("estimate"))
        compose.onNodeWithTag("estimate").tap()
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("save"))
        compose.onNodeWithTag("save").tap()
        assertTrue(repo.data.value.entries.any { it.title == "pad thai" && it.pending })
        compose.onNodeWithText("2 to fill in: the total is missing them").assertExists()
    }

    @Test fun aSentenceOrListIsLoggedAsOneMeal() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithTag("search").performTextInput("oats 80 g, milk 200 g, steak frites 900 kcal for dinner")
        compose.onNodeWithTag("addlist").tap()
        compose.onNodeWithText("1,332 kcal").assertExists()      // 300 + 132 + 900
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("mealname"))
        compose.onNodeWithTag("mealname").performTextInput("dinner at Brea")
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("save"))
        compose.onNodeWithTag("save").tap()
        val e = repo.data.value.entries.single { it.name == "dinner at Brea" }
        assertEquals(listOf("porridge oats", "whole milk", "steak frites"), e.items.map { it.name })
        assertEquals("dinner", e.label)
        assertEquals(1332.0, e.kcal!!, 1e-9)
        compose.onNodeWithTag("today").performScrollToNode(hasText("dinner at Brea"))
        compose.onNodeWithText("dinner at Brea").tap()
        compose.onNodeWithText("Edit log").assertExists()
    }

    /** A restaurant dish is broken down into your own ingredients, saved under the place, and offered there next time. */
    @Test fun aRestaurantDishIsEstimatedOnceAndReused() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithTag("place").performTextInput("Brea")
        compose.onNodeWithTag("search").performTextInput("oat bake")
        compose.onNodeWithTag("mealform").performScrollToNode(hasText("＋ New dish at Brea"))
        compose.onNodeWithText("＋ New dish at Brea").tap()
        compose.onNodeWithTag("addpart").tap()
        compose.onNodeWithTag("pick").performTextInput("oats")
        compose.onNodeWithText("porridge oats", substring = true).tap()
        compose.onNodeWithTag("part0").performTextInput("100")
        compose.onNodeWithText("Published kcal (chains), as a check").assertExists()
        compose.onNodeWithTag("madetotal").assertTextContains("375 kcal in all", substring = true)
        compose.onNodeWithTag("savefood").tap()
        val dish = repo.data.value.foods.single { it.name == "oat bake" }
        assertEquals(Kind.RESTAURANT, dish.kind); assertEquals("Brea", dish.place)
        assertEquals(3, compose.onAllNodesWithText("375 kcal").fetchSemanticsNodes().size)   // added as 1 portion: total, its row, and "Dishes at Brea"
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("save"))
        compose.onNodeWithTag("save").tap()
        assertEquals("Brea", repo.data.value.entries.single { it.place == "Brea" }.place)
        // next visit: the dish is offered at Brea
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithText("Brea").tap()
        compose.onNodeWithText("375 kcal").assertExists()             // offered under "Dishes at Brea"
        compose.onNodeWithText("＋ oat bake").tap()
        assertEquals(3, compose.onAllNodesWithText("375 kcal").fetchSemanticsNodes().size)   // + the meal total and its row
    }

    @Test fun recipeScalesCooksAndHasVariations() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("🍲 porridge").tap()
        compose.onNodeWithText("Weighed after cooking: 280 g from 300 g raw (7% water lost)").assertExists()
        compose.onNodeWithText("with butter").tap()
        compose.onNodeWithTag("foodview").performScrollToNode(hasText("butter  (changed)"))
        compose.onNodeWithText("standard").tap()
        compose.onNodeWithText("×2").tap()
        compose.onNodeWithTag("foodview").performScrollToNode(hasText("100 g"))
        compose.onNodeWithText("Cook step by step").tap()
        compose.onNodeWithText("Simmer the oats in the milk").assertExists()
        compose.onNodeWithText("porridge oats 100 g").assertExists()
        compose.onNodeWithText("whole milk 500 g").assertExists()
    }

    @Test fun aVariationSwapsAnIngredient() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("🍲 porridge").tap()
        compose.onNodeWithText("＋ variation").tap()
        compose.onNodeWithTag("varname").performTextInput("with oat milk")
        compose.onNodeWithText("whole milk").tap()        // tap a part to swap it
        compose.onNodeWithTag("pick").performTextInput("butter")
        compose.onNodeWithText("butter  ·  744/100g").tap()
        compose.onNodeWithTag("savevariation").tap()
        val v = repo.data.value.foodById["porridge"]!!.variations.single { it.name == "with oat milk" }
        assertEquals(listOf("oats", "butter"), v.items.map { it.foodId })
        assertEquals(250.0, v.items[1].grams, 0.0)
    }

    @Test fun editingALoggedRecipeMakesVersionTwo() {
        val repo = FakeRepo(sample() + Entry.one(today, "porridge", "porridge", 200.0, 300.0))
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("🍲 porridge").tap()
        compose.onNodeWithText("Edit").tap()
        compose.onNodeWithText("Already in your log", substring = true).assertExists()
        compose.onNodeWithTag("cooked").performTextClearance()
        compose.onNodeWithTag("cooked").performTextInput("250")
        compose.onNodeWithTag("savefood").tap()
        val fs = repo.data.value.foods
        assertTrue(fs.filter { it.name.startsWith("porridge") }.toString(), fs.single { it.id == "porridge" }.let { it.archived && it.name == "porridge v1" && it.finishedWeight == 280.0 })
        assertEquals(250.0, fs.single { it.name == "porridge v2" }.finishedWeight!!, 0.0)
        compose.onNodeWithText("porridge v2").assertExists()           // the view moves to the new version
        assertEquals(300.0, repo.data.value.entries.single { it.title == "porridge" }.kcal!!, 0.0)   // past meal unchanged
    }

    @Test fun newIngredientCanBeAddedFromFoods() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("＋ New").tap()
        compose.onNodeWithText("Ingredient").tap()
        compose.onNodeWithTag("name").performTextInput("kimchi")
        compose.onNodeWithTag("per100").performTextInput("15")
        compose.onNodeWithTag("savefood").tap()
        assertEquals(15.0, repo.data.value.foods.single { it.name == "kimchi" }.kcalPer100!!, 0.0)
    }

    @Test fun anItemWithAWeightIsWorkedOutWhenItsFoodExists() {
        val repo = FakeRepo(sample() + Entry.one(today, "kimchi", grams = 100.0))
        compose.setContent { AppUi(repo) }
        compose.waitForIdle()
        assertTrue(repo.data.value.entries.single { it.title == "kimchi" }.pending)
        repo.put(listOf(Food(name = "kimchi", kcalPer100 = 15.0)))
        compose.waitForIdle()
        assertEquals(15.0, repo.data.value.entries.single { it.title == "kimchi" }.kcal!!, 1e-9)
    }

    /** Developer-only: the sheet import plus the 18-19 Dec file, after the app's fill-in pass. */
    @Test fun theLatestDaysFillInFromFoods() {
        val a = File("../private/gutbuster-import.json"); val b = File("../private/gutbuster-2026-12-18-19.json")
        assumeTrue(a.exists() && b.exists())
        val repo = FakeRepo(Json.parseBackup(a.readText()).items + Json.parseBackup(b.readText()).items)
        repo.put(Calc.fillIns(repo.data.value))
        val d = repo.data.value
        listOf("2026-12-17", "2026-12-18", "2026-12-19").map { LocalDate.parse(it) }.forEach { day ->
            println("$day ${kcal(d.dayKcal(day))}: " + d.entriesByDate[day].orEmpty().joinToString { "${it.title}=${kcal(it.kcal)}${if (it.pending) "(pending)" else ""}" })
        }
        assertFalse(d.entries.single { it.title == "coconut water" && it.date == LocalDate.parse("2026-12-17") }.pending)
        assertFalse(d.entries.single { it.title == "ham sandwich" && it.date == LocalDate.parse("2026-12-18") }.pending)
    }
}
