package app.gutbuster

import androidx.compose.ui.test.*
import app.common.updater.Release
import app.common.updater.UpdateUi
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
        val repo = FakeRepo(sample() + Entry(date = today, items = listOf(Item("porridge", "porridge", 300.0, "", 400.0, "rich", role = "liquid")), label = "second breakfast", place = "home") +
            Ratio("pk", "pancake", listOf(RatioPart("flour", 2.0), RatioPart("fat", 0.5)), "Ruhlman") + Food("fl", "flour", 342.0, role = "flour") +
            Food("pc", "pancakes", kind = Kind.RECIPE, ratio = "pk", items = listOf(Item("fl", "flour", 100.0))))
        val text = Json.backup(repo.data.value, null)
        val back = FakeRepo(Json.parseBackup(text).items).data.value
        assertEquals(repo.data.value.copy(), back.copy())
        assertEquals(listOf(0, 1), back.foodById["porridge"]!!.steps[0].items)
        assertEquals("with butter", back.foodById["porridge"]!!.variations.single().name)
        assertEquals("199-59", back.entries.first { it.items.single().foodId == "oats" }.items.single().gramsText)
        assertEquals("rich", back.entries.single { it.label == "second breakfast" }.items.single().variation)
        assertTrue(back.entries.any { it.pending })
        assertEquals("flour 2 : fat ½", back.ratioById["pk"]!!.text())
        assertEquals("pk", back.foodById["pc"]!!.ratio); assertEquals("flour", back.foodById["fl"]!!.role)
    }

    @Test fun productsAndPlacesSurviveABackupRoundTrip() {
        val crisps = Food("ty", "Tyrrell's Lightly Sea Salted", 500.0, brand = "Tyrrell's", barcode = "5060042640744",
            nutrients = mapOf("protein" to 7.4, "salt" to 0.36), portions = listOf(Portion("pack", 40.0)))
        val place = Place("pl", "Noodle Bar", "1 Some Street", "https://maps.app.goo.gl/abc", "Noodle Bar", "go early", "noodlebar.example")
        val repo = FakeRepo(sample() + crisps + place)
        val back = FakeRepo(Json.parseBackup(Json.backup(repo.data.value, null)).items).data.value
        assertEquals(crisps, back.foodById["ty"]); assertTrue(back.foodById["ty"]!!.product)
        assertEquals(place, back.places.single()); assertEquals(place, back.place("noodle bar "))
        assertFalse(back.foodById["milk"]!!.product)
    }

    /** Files from before products and places (v0.4-v0.9) load with every food as produce and no saved places. */
    @Test fun v3FilesLoadWithoutProductsOrPlaces() {
        val j = """{"format":"gutbuster-backup","version":3,"foods":[{"id":"a","name":"apple","kcalPer100":52,"kind":"ingredient","role":""},
            {"id":"d","name":"ramen","kind":"restaurant","place":"Noodle Bar","items":[{"foodId":"a","name":"apple","grams":100}],"makes":1}],
            "entries":[{"id":"e","date":"2026-12-01","items":[{"foodId":"d","name":"ramen","grams":100,"kcal":52}],"place":"Noodle Bar"}],"ratios":[]}"""
        val d = FakeRepo(Json.parseBackup(j).items).data.value
        assertEquals("", d.foodById["a"]!!.brand); assertTrue(d.foodById["a"]!!.nutrients.isEmpty()); assertTrue(d.places.isEmpty())
        assertEquals(listOf("Noodle Bar"), d.placeNames)
    }

    @Test fun openFoodFactsResultsAreRead() {
        val text = """{"products":[{"code":"5025125000198","brands":"Jason's","product_name":"Sourdough Wholemeal Ciabatta","quantity":"580 g",
            "serving_size":"1 slice (48 g)","nutriments":{"energy-kcal_100g":220,"proteins_100g":11.7,"fiber_100g":6.5,"salt_100g":1.925}},
            {"code":"1","brands":["xx:Tyrrells"],"product_name":"Tyrrells crisps","nutriments":{"energy-kj_100g":2092}},
            {"code":"2","product_name":""}]}"""
        val r = OpenFoodFacts.parseSearch(text)
        assertEquals(2, r.size)
        val j = r[0]
        assertEquals("Jason's Sourdough Wholemeal Ciabatta", j.fullName); assertEquals("Jason's", j.brand); assertEquals(220.0, j.kcal100!!, 0.0)
        assertEquals(listOf(Portion("slice", 48.0), Portion("pack", 580.0)), j.portions())
        assertEquals(mapOf("protein" to 11.7, "fibre" to 6.5, "salt" to 1.93), j.nutrients)
        assertEquals("Tyrrells crisps", r[1].fullName); assertEquals("Tyrrells", r[1].brand); assertEquals(500.0, r[1].kcal100!!, 0.1)
        assertNull(OpenFoodFacts.grams("6 x 25 g")); assertEquals(40.0, OpenFoodFacts.grams("40g")!!, 0.0)
    }

    /** A product is looked up on Open Food Facts and its name, brand, kcal and pack size filled in. */
    @Test fun aProductIsLookedUpAndFilledIn() {
        val repo = FakeRepo(sample())
        var asked = ""
        val off = OffProduct("5060042641789", "Hand-Cooked English Crisps Naked (No Salt)", "Tyrrell's", "150 g", "1 portion (30 g)", 503.0, mapOf("protein" to 7.0))
        compose.setContent { AppUi(repo, Actions(offSearch = { q -> asked = q; listOf(off) })) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("＋ New").tap()
        compose.onNodeWithText("Ingredient").tap()
        compose.onNodeWithTag("name").performTextInput("unsalted crisps")
        compose.onNodeWithTag("product").tap()
        compose.onNodeWithTag("brand").performTextInput("Tyrrell's")
        compose.onNodeWithTag("lookup").tap()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Tyrrell's Hand-Cooked English Crisps Naked (No Salt)").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("Tyrrell's unsalted crisps", asked)
        compose.onNodeWithText("Tyrrell's Hand-Cooked English Crisps Naked (No Salt)").tap()
        compose.onNodeWithTag("savefood").tap()
        val f = repo.data.value.foods.single { it.barcode == "5060042641789" }
        assertEquals("Tyrrell's Hand-Cooked English Crisps Naked (No Salt)", f.name); assertEquals("Tyrrell's", f.brand); assertEquals(503.0, f.kcalPer100!!, 0.0)
        assertEquals(listOf(Portion("serving", 30.0), Portion("pack", 150.0)), f.portions); assertEquals(mapOf("protein" to 7.0), f.nutrients)
        // found by the brand without its apostrophe, and in a typed list
        assertEquals(f.id, ListParser.match("tyrrells crisps", repo.data.value)?.id)
        assertEquals(f.id, ListParser.match("Tyrrell's crisps", repo.data.value)?.id)
    }

    /** A scanned barcode adds the product saved with it; an unknown one is looked up and saved as a new product, then added. */
    @Test fun aScannedBarcodeIsLogged() {
        val truffles = Food("lindt", "Lindt Lindor milk truffles", 625.0, brand = "Lindt", barcode = "0012345678905", portions = listOf(Portion("truffle", 12.5)))
        val repo = FakeRepo(sample() + truffles)
        val codes = ArrayDeque(listOf("012345678905", "5060042641789"))     // the UPC of the saved EAN, then one never seen
        var asked = ""
        val off = OffProduct("5060042641789", "Hand-Cooked English Crisps Naked (No Salt)", "Tyrrell's", "150 g", "1 portion (30 g)", 503.0, emptyMap())
        compose.setContent { AppUi(repo, Actions(scan = { done -> done(codes.removeFirst()) }, offSearch = { q -> asked = q; listOf(off) })) }
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithTag("scan").tap()
        compose.onNodeWithTag("amount0").performTextInput("2 truffles")
        assertEquals(2, compose.onAllNodesWithText("156 kcal").fetchSemanticsNodes().size)   // item and total: 25 g at 625
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("scan"))
        compose.onNodeWithTag("scan").tap()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Tyrrell's Hand-Cooked English Crisps Naked (No Salt)").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("5060042641789", asked)
        compose.onNodeWithTag("savefood").tap()
        val crisps = repo.data.value.foods.single { it.barcode == "5060042641789" }
        assertEquals("Tyrrell's", crisps.brand); assertEquals(503.0, crisps.kcalPer100!!, 0.0)
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("amount1"))
        compose.onNodeWithTag("amount1").performTextInput("30")
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("save"))
        compose.onNodeWithTag("save").tap()
        val e = repo.data.value.entries.single { e -> e.items.any { it.foodId == "lindt" } }
        assertEquals(listOf("lindt", crisps.id), e.items.map { it.foodId })
        assertEquals(156.25 + 150.9, e.kcal!!, 1e-6)
    }

    /** A recipe drafted with AI from a list and a photo: matched foods, guessed amounts marked, the rest saved as new ingredients. */
    @Test fun aRecipeIsDraftedWithAi() {
        val repo = FakeRepo(sample())
        var sent: Triple<String, Int, String>? = null
        val draft = { t: String, p: ByteArray?, k: String, _: List<String> ->
            sent = Triple(t, p?.size ?: 0, k)
            AiReader.Draft("milk braised daikon", listOf(AiReader.DraftItem("milk", 500.0, false, "", "whole milk", 66.0),
                AiReader.DraftItem("daikon", 600.0, true, "1 medium daikon", "", 18.0)), 900.0, 4.0, "test")
        }
        compose.setContent { AppUi(repo, Actions(draft = draft, choosePhoto = { done -> done(ByteArray(10)) })) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("＋ New").tap()
        compose.onNodeWithText("Recipe").tap()
        compose.onNodeWithTag("foodform").performScrollToNode(hasTestTag("draftai"))
        compose.onNodeWithTag("draftai").tap()
        compose.onNodeWithTag("drafttext").performTextInput("500 ml milk and a daikon")
        compose.onNodeWithTag("choosephoto").tap()
        compose.onNodeWithTag("dodraft").tap()
        compose.waitUntil(5000) { compose.onAllNodesWithTag("partinfo1", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(Triple("500 ml milk and a daikon", 10, "recipe"), sent)
        compose.onNodeWithTag("name").assertTextContains("milk braised daikon")
        compose.onNodeWithTag("partinfo1", useUnmergedTree = true).assertTextContains("AI guess: 1 medium daikon", substring = true)
        compose.onNodeWithTag("partinfo0", useUnmergedTree = true).assertTextEquals("330 kcal")
        compose.onNodeWithTag("madetotal").assertTextContains("438 kcal in all", substring = true)
        // the daikon becomes an ingredient of its own, with the model's kcal
        compose.onNodeWithTag("newpart1").tap()
        compose.onNodeWithTag("per100").assertTextContains("18", substring = true)
        compose.onNodeWithTag("savefood").tap()
        val daikon = repo.data.value.foods.single { it.name == "daikon" }
        compose.onNodeWithTag("savefood").tap()
        val r = repo.data.value.foods.single { it.name == "milk braised daikon" }
        assertEquals(listOf("milk" to 500.0, daikon.id to 600.0), r.items.map { it.foodId to it.grams })
        assertEquals(900.0, r.finishedWeight!!, 0.0); assertEquals(4.0, r.makes!!, 0.0)
    }

    /** A place shared from Google Maps after "Find on Maps" links to the place it was found for. */
    @Test fun aPlaceSharedFromMapsIsLinked() {
        val repo = FakeRepo(sample() + Entry(date = today, items = listOf(Item(null, "ramen", 0.0, "", 700.0)), place = "Noodle Bar"))
        val shared = MutableStateFlow<MapsLink.Shared?>(null)
        var searched = ""
        compose.setContent { AppUi(repo, Actions(shared = shared, clearShared = { shared.value = null }, mapsWaiting = { "Noodle Bar" }, findOnMaps = { searched = it })) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("Places").tap()
        compose.onNodeWithText("not on Maps").assertExists()
        compose.onNodeWithText("Noodle Bar").tap()
        compose.onNodeWithTag("findplace").tap()
        assertEquals("Noodle Bar", searched)
        assertNotNull(repo.data.value.place("Noodle Bar"))
        shared.value = MapsLink.parse("Noodle Bar\n10 High St, Townsville\nhttps://maps.app.goo.gl/xyz")
        compose.onNodeWithTag("linkwaiting").tap()
        val p = repo.data.value.place("Noodle Bar")!!
        assertEquals("https://maps.app.goo.gl/xyz", p.mapsUrl); assertEquals("10 High St, Townsville", p.address)
        compose.onNodeWithText("📍 linked").assertExists()
    }

    @Test fun renamingAPlaceRenamesItsMealsAndDishes() {
        val dish = Food("d", "tonkotsu", kind = Kind.RESTAURANT, place = "noodle bar", items = listOf(Item("oats", "porridge oats", 10.0)))
        val e = Entry(date = today, items = listOf(Item("d", "tonkotsu", 300.0, "", 500.0)), place = "Noodle Bar")
        val p = Place("p", "Noodle Bar")
        val data = FakeRepo(sample() + dish + e + p).data.value
        val out = renamePlace(data, "Noodle Bar", p.copy(name = "Noodle Bar Uptown"))
        assertEquals(3, out.size)
        assertTrue(out.filterIsInstance<Food>().single().place == "Noodle Bar Uptown")
        assertTrue(out.filterIsInstance<Entry>().single().place == "Noodle Bar Uptown")
        assertEquals(listOf(p), renamePlace(data, "Noodle Bar", p))
    }

    @Test fun renamingAFoodRenamesItInTheLogAndRecipes() {
        val data = FakeRepo(sample() + Entry(date = today, items = listOf(Item("oats", "porridge oats", 40.0, "", 150.0)))).data.value
        val oats = data.foodById["oats"]!!
        val out = followRenames(data, listOf(oats.copy(name = "Jordans porridge oats", brand = "Jordans")))
        val moved = out.filterIsInstance<Entry>().map { it.items.single() }
        assertEquals(2, moved.size); assertTrue(moved.all { it.name == "Jordans porridge oats" })
        assertEquals(setOf(150.0, 525.0), moved.map { it.kcal }.toSet())
        assertTrue(out.filterIsInstance<Food>().first { it.id == "porridge" }.items.any { it.name == "Jordans porridge oats" })
        assertEquals(listOf(oats), followRenames(data, listOf(oats)))
    }

    /** Some past meals of a generic food were really a named product: they are moved from the food's page. */
    @Test fun pastMealsAreMovedToANamedProduct() {
        val crisps = Food("cr", "crisps", 520.0)
        val tyrrells = Food("ty", "Tyrrell's lightly sea salted crisps", 500.0, brand = "Tyrrell's")
        val old = Entry("e1", today.minusDays(3), listOf(Item("cr", "crisps", 40.0, "", 208.0)))
        val keep = Entry("e2", today.minusDays(1), listOf(Item("cr", "crisps", 30.0, "", 156.0), Item("milk", "whole milk", 200.0, "", 132.0)))
        val repo = FakeRepo(sample() + crisps + tyrrells + old + keep)
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("crisps").tap()
        compose.onNodeWithTag("pastmeals").tap()
        compose.onNodeWithTag("pick").performTextReplacement("tyrrells")
        compose.onNodeWithText("Tyrrell's lightly sea salted crisps", substring = true).tap()
        compose.onNodeWithText("2 of 2 meals · 364 → 350 kcal").assertExists()
        compose.onNodeWithText("whole milk", substring = true).tap()
        compose.onNodeWithTag("domove").tap()
        val es = repo.data.value.entries.associateBy { it.id }
        assertEquals(Item("ty", "Tyrrell's lightly sea salted crisps", 40.0, "", 200.0), es["e1"]!!.items.single())
        assertEquals("cr", es["e2"]!!.items[0].foodId)
        assertEquals(132.0, es["e2"]!!.items[1].kcal)
    }

    @Test fun replaceAllWipesWhatWasThere() {
        val repo = FakeRepo(sample())
        val other = listOf(Food("x", "kimchi", 15.0), Ratio("r", "bread", listOf(RatioPart("flour", 5.0), RatioPart("liquid", 3.0))))
        repo.replaceAll(Json.parseBackup(Json.backup(Data(foods = listOf(other[0] as Food), ratios = listOf(other[1] as Ratio)), null)).items)
        assertEquals(listOf("kimchi"), repo.data.value.foods.map { it.name })
        assertEquals(1, repo.data.value.ratios.size); assertTrue(repo.data.value.entries.isEmpty())
    }

    /** A ratio is made in Foods > Ratios; a recipe picks it, fills a batch in that ratio, and shows its own proportions. */
    @Test fun aRecipeIsBuiltFromARatio() {
        val repo = FakeRepo(listOf(Food("fl", "flour", 342.0, role = "flour"), Food("mi", "milk", 66.0, role = "liquid")))
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("Ratios").tap()
        compose.onNodeWithText("＋ New ratio").tap()
        compose.onNodeWithTag("rationame").performTextInput("batter")
        compose.onNodeWithTag("ratioparts").performTextInput("flour 1, liquid 2")
        compose.onNodeWithTag("saveratio").tap()
        assertEquals("flour 1 : liquid 2", repo.data.value.ratios.single().text())
        compose.onNodeWithText("Recipes").tap()
        compose.onNodeWithText("＋ New").tap()
        compose.onNodeWithText("Recipe").tap()
        compose.onNodeWithTag("name").performTextInput("thin batter")
        compose.onNodeWithTag("ratio-batter").tap()
        compose.onNodeWithTag("filltotal").performTextInput("300")
        compose.onNodeWithTag("fillratio").tap()
        compose.onNodeWithTag("ratioline").assertTextContains("This: flour 1 : liquid 2", substring = true)
        compose.onNodeWithTag("role1").tap()   // milk: liquid -> flour
        compose.onNodeWithTag("ratioline").assertTextContains("This: flour 1 : liquid 0", substring = true)
        compose.onNodeWithTag("role1").tap()   // -> extra
        compose.onNodeWithTag("ratioline").assertTextContains("extras: milk", substring = true)
        compose.onNodeWithTag("role1").tap()   // -> back to the ingredient's own role
        compose.onNodeWithTag("savefood").tap()
        val r = repo.data.value.foods.single { it.name == "thin batter" }
        assertEquals(listOf(100.0, 200.0), r.items.map { it.grams })
        assertEquals(repo.data.value.ratios.single().id, r.ratio)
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

    @Test fun aNewerVersionIsOfferedAndInstalled() {
        val r = Release(99, "9.9", "Gutbuster-v9.9.apk", "00", "Better things")
        var installed: Release? = null
        val u = UpdateUi("Gutbuster", "0.6", check = { r }, install = { installed = it })
        compose.setContent { AppUi(FakeRepo(sample()), Actions(updates = u)) }
        compose.onNodeWithText("Gutbuster 9.9 is ready").assertExists()
        compose.onNodeWithText("Better things").assertExists()
        compose.onNodeWithText("Update").tap()
        compose.waitUntil(3000) { installed != null }
        assertEquals(r, installed)
        compose.onNodeWithText("Confirm the install", substring = true).assertExists()
    }

    @Test fun noBarWhenUpToDateOrUnreachable() {
        val u = UpdateUi("Gutbuster", "0.6", check = { throw java.io.IOException("offline") })
        compose.setContent { AppUi(FakeRepo(sample()), Actions(updates = u)) }
        compose.waitForIdle()
        compose.onNodeWithTag("updatebar").assertDoesNotExist()
        compose.onNodeWithText("More").tap()
        compose.onNodeWithText("Check for updates").performScrollTo().tap()
        compose.waitUntil(3000) { u.status.startsWith("Could not reach") }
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
        compose.waitUntil(5000) { compose.onAllNodesWithText("porridge oats", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("porridge oats", substring = true).tap()
        compose.onNodeWithTag("amount0").assert(!hasText("199-59", substring = true))   // starts blank, not at the last amount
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

    @Test fun bareNumbersAreGrams() {
        val data = FakeRepo(sample()).data.value
        val items = ListParser.parse("porridge oats 80, whole milk 12.5, steak 3 kcal", data)
        assertEquals(listOf(80.0, 12.5, 0.0), items.map { it.grams })
        assertEquals(listOf("porridge oats", "whole milk", "steak"), items.map { it.name })
        assertEquals(300.0, items[0].kcal!!, 1e-9)
    }

    @Test fun theAiReadersAnswerIsMatchedToMyFoods() {
        val data = FakeRepo(sample()).data.value
        val lines = AiReader.parse("""{"items": [{"food": "oats", "amount": 80, "unit": "g", "meal": "breakfast"},
            {"food": "milk", "amount": null, "unit": "-", "meal": "-"}, {"food": "porridge", "amount": 2, "unit": "portion", "meal": "-"},
            {"food": "beef shin ramen", "amount": 610, "unit": "g", "meal": "dinner"}], "secs": 20}""")
        val found = AiReader.items(lines, data)
        assertEquals(listOf("breakfast", "breakfast", "breakfast", "dinner"), found.map { it.meal })
        assertEquals(listOf("oats", "milk", "porridge", null), found.map { it.item.foodId })
        assertEquals(300.0, found[0].item.kcal!!, 1e-9)
        assertEquals(0.0, found[1].item.grams, 1e-9); assertEquals("", found[1].item.gramsText)   // milk: no amount said, none given
        // porridge has no weight for a portion and the reader gave none: left to fill in, in grams
        assertEquals(0.0, found[2].item.grams, 1e-9); assertEquals("", found[2].item.gramsText); assertEquals("2 portion", found[2].hint.unweighed)
        assertEquals(Item(null, "beef shin ramen", 610.0), found[3].item)
        assertThrows(IllegalStateException::class.java) { AiReader.parse("""{"error": "model: timed out"}""") }
    }

    private fun breakfastFoods() = listOf(
        Food("lc", "lindt chocolate", 667.0, brand = "Lindt"), Food("ct", "chocolate truffles", 539.0),
        Food("fl", "flour", 350.0), Food("pc", "pancakes", kind = Kind.RECIPE, items = listOf(Item("fl", "flour", 100.0)),
            variations = listOf(Variation("ban", "banana", listOf(Item("fl", "flour", 50.0))))),
        Food("ms", "maple syrup", 261.0), Food("cr", "crisps", 519.0), Food("bb", "bibimbap", kind = Kind.RECIPE, items = listOf(Item("fl", "flour", 100.0))),
        Food("bs", "beef stew", 110.0), Food("jl", "John Lewis classic panettone", 365.0, brand = "John Lewis"))

    @Test fun saidNamesAreMatchedWithProductsVariationsAndBrands() {
        val data = FakeRepo(breakfastFoods()).data.value
        fun d(s: String) = Matcher.decide(s, data).let { listOf(it.food?.id, it.variation, it.brand, it.newVariation) }
        assertEquals(listOf("lc", null, "", ""), d("Lindt chocolate truffles"))
        assertEquals(listOf("pc", null, "", "blueberry"), d("blueberry pancakes"))
        assertEquals(listOf("pc", "ban", "", ""), d("banana pancakes"))
        assertEquals(listOf("cr", null, "Tyrrell's", ""), d("Tyrrell's crisps"))
        assertEquals(listOf("jl", null, "", ""), d("panettone"))
        assertEquals(listOf("bb", null, "", "bacon and mussels"), d("bibimbap with bacon and mussels"))
        assertEquals(listOf(null, null, "", ""), d("beef shin ramen with egg"))
        assertEquals("cr", ListParser.match("tyrrells crisps", data)?.id)
    }

    /** The cloud reader names your food, its variation, a new kind or a brand; a name that is not one of your foods is ignored. */
    @Test fun theCloudReadersPicksAreUsed() {
        val data = FakeRepo(breakfastFoods()).data.value
        assertTrue(AiReader.foodList(data).containsAll(listOf("lindt chocolate [product, Lindt]", "pancakes [recipe; variations: banana]", "crisps [produce]")))
        val lines = AiReader.parse("""{"items": [
            {"food": "lindt truffles", "amount": 12.5, "unit": "g", "meal": "breakfast", "dish": "", "match": "lindt chocolate", "variation": "", "new_variation": "", "brand": "Lindt"},
            {"food": "banana pancakes", "amount": 88, "unit": "g", "meal": "-", "dish": "", "match": "pancakes", "variation": "Banana", "new_variation": "", "brand": ""},
            {"food": "blueberry pancakes", "amount": 88, "unit": "g", "meal": "-", "dish": "", "match": "pancakes", "variation": "", "new_variation": "blueberry", "brand": ""},
            {"food": "walkers crisps", "amount": 25, "unit": "g", "meal": "-", "dish": "", "match": "crisps", "variation": "", "new_variation": "", "brand": "Walkers"},
            {"food": "oat milk", "amount": 200, "unit": "ml", "meal": "-", "dish": "", "match": "oat milk", "variation": "", "new_variation": "", "brand": "Oatly"}]}""")
        val found = AiReader.items(lines, data)
        assertEquals(listOf("lc", "pc", "pc", "cr", null), found.map { it.item.foodId })
        assertEquals("ban", found[1].item.variation)
        assertEquals(listOf("", "", "blueberry", "", ""), found.map { it.hint.newVariation })
        assertEquals(listOf("", "", "", "Walkers", "Oatly"), found.map { it.hint.brand })
    }

    /** Read with AI, then put right in the form: a new variation for what was said, the plate made a dish, a brand made a product. */
    @Test fun aiItemsAreTurnedIntoAVariationADishAndAProduct() {
        val repo = FakeRepo(breakfastFoods())
        val reader = { _: String, _: List<String> -> listOf(AiReader.Line("blueberry pancakes", 88.0, "g", "breakfast", "pancakes with maple syrup"),
            AiReader.Line("maple syrup", 20.0, "g", "breakfast", "pancakes with maple syrup"), AiReader.Line("tyrrells crisps", 37.0, "g", "-")) }
        val product = OffProduct("5060", "Lightly Sea Salted Crisps", "Tyrrells", "150 g", "", 510.0, emptyMap())
        compose.setContent { AppUi(repo, Actions(readText = reader, offSearch = { listOf(product) })) }
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithTag("search").performTextInput("blueberry pancakes 88g with maple syrup and tyrrells crisps")
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("airead"))
        compose.onNodeWithTag("airead").tap()
        compose.waitUntil(5000) { compose.onAllNodesWithText("\"blueberry pancakes\": new variation \"blueberry\"?").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("mealform").performScrollToNode(hasText("\"tyrrells crisps\": Tyrrells said; make it a named product?"))
        // the pancakes become a blueberry variation
        compose.onNodeWithTag("mealform").performScrollToNode(hasText("\"blueberry pancakes\": new variation \"blueberry\"?"))
        compose.onNodeWithText("\"blueberry pancakes\": new variation \"blueberry\"?").tap()
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("newvariation0"))
        compose.onNodeWithTag("newvariation0").tap()
        compose.onNodeWithTag("varname").assertTextContains("blueberry")
        compose.onNodeWithTag("savevariation").tap()
        val pc = repo.data.value.foods.single { it.id == "pc" }
        val blue = pc.variations.single { it.name == "blueberry" }
        // the crisps become a Tyrrells product, looked up
        compose.onNodeWithTag("mealform").performScrollToNode(hasText("Tyrrells said", substring = true))
        compose.onNodeWithText("Tyrrells said", substring = true).tap()
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("makeproduct2"))
        compose.onNodeWithTag("makeproduct2").tap()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Lightly Sea Salted Crisps", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Lightly Sea Salted Crisps", substring = true)[0].tap()
        compose.onNodeWithTag("savefood").tap()
        val ty = repo.data.value.foods.single { it.brand == "Tyrrells" }
        // the pancakes and syrup become one dish
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("makeplate"))
        compose.onNodeWithTag("makeplate").tap()
        compose.onNodeWithTag("name").assertTextContains("pancakes with maple syrup")
        compose.onNodeWithTag("savefood").tap()
        val dish = repo.data.value.foods.single { it.kind == Kind.DISH }
        assertEquals(listOf("pc" to blue.id, "ms" to null), dish.items.map { it.foodId to it.variation })
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("save"))
        compose.onNodeWithTag("save").tap()
        val e = repo.data.value.entries.single()
        assertEquals(listOf(dish.id to 108.0, ty.id to 37.0), e.items.map { it.foodId to it.grams })
        assertEquals("breakfast", e.label)
    }

    /**
     * Foods a read finds that aren't yours yet are saved first (a product with Open Food Facts' figures, else the reader's
     * kcal), and a count said ("2 roses") is logged in grams, keeping the weight of one on the food.
     */
    @Test fun aReadSavesNewFoodsAndWeighsPieces() {
        val data = FakeRepo(sample() + Food("bread", "bread", 250.0)).data.value
        val lines = AiReader.parse("""{"items": [
            {"food": "cadbury roses", "amount": 2, "unit": "piece", "meal": "snack", "dish": "", "match": "", "variation": "", "new_variation": "", "brand": "Cadbury",
             "unit_grams": 8.5, "save_as": "cadbury roses", "kind": "product", "kcal_per_100g": 450},
            {"food": "candied lemon peel", "amount": 1, "unit": "piece", "meal": "snack", "dish": "", "match": "", "variation": "", "new_variation": "", "brand": "",
             "unit_grams": 20, "save_as": "candied lemon peel", "kind": "produce", "kcal_per_100g": 300},
            {"food": "toast", "amount": 2, "unit": "slice", "meal": "snack", "dish": "", "match": "bread", "variation": "", "new_variation": "", "brand": "",
             "unit_grams": 36, "save_as": "", "kind": "", "kcal_per_100g": null},
            {"food": "oats", "amount": 40, "unit": "g", "meal": "snack", "dish": "", "match": "porridge oats", "variation": "", "new_variation": "", "brand": "",
             "unit_grams": null, "save_as": "", "kind": "", "kcal_per_100g": null}]}""")
        val roses = OffProduct("123", "Roses", "Cadbury", "290 g", "", 497.0, mapOf("fat" to 23.0))
        val prep = AiReader.prepare(lines, data) { q -> if (q.contains("roses")) listOf(OffProduct("9", "Roses tin", "Other", "", "", null, emptyMap()), roses) else emptyList() }
        val byName = prep.foods.associateBy { it.name }
        assertEquals(setOf("cadbury roses", "candied lemon peel", "bread"), byName.keys)
        byName["cadbury roses"]!!.let { assertEquals(497.0, it.kcalPer100!!, 0.0); assertEquals("Cadbury", it.brand); assertEquals("123", it.barcode); assertTrue(it.product) }
        byName["candied lemon peel"]!!.let { assertEquals(300.0, it.kcalPer100!!, 0.0); assertFalse(it.product); assertTrue(it.notes.contains("estimate")) }
        assertTrue(Portion("piece", 8.5) in byName["cadbury roses"]!!.portions)   // and the pack, from Open Food Facts
        assertEquals(listOf(Portion("slice", 36.0)), byName["bread"]!!.portions)
        val found = AiReader.items(lines, prep.on(data), prep.added)
        assertEquals(listOf(17.0, 20.0, 72.0, 40.0), found.map { it.item.grams })
        assertEquals(listOf("", "", "", ""), found.map { it.item.gramsText })
        assertEquals(17 * 4.97, found[0].item.kcal!!, 1e-9)
        assertEquals(listOf("Open Food Facts", "AI estimate", "", ""), found.map { it.hint.added })
        // a second read of the same food uses the saved one and its piece weight
        val again = AiReader.prepare(listOf(AiReader.Line("cadbury roses", 3.0, "piece", "-", unitGrams = 9.0)), prep.on(data)) { emptyList() }
        assertTrue(again.foods.isEmpty())
        assertEquals(25.5, AiReader.items(listOf(AiReader.Line("cadbury roses", 3.0, "piece", "-")), prep.on(data)).single().item.grams, 1e-9)
    }

    /** In the form, Read with AI saves the new foods, and a food's pieces are shortcuts that add grams. */
    @Test fun readWithAiSavesNewFoodsAndPiecesAddGrams() {
        val repo = FakeRepo(sample())
        val reader = { _: String, _: List<String> -> listOf(AiReader.Line("candied lemon peel", 1.0, "piece", "snack", unitGrams = 20.0,
            saveAs = "candied lemon peel", kind = "produce", kcal100 = 300.0)) }
        compose.setContent { AppUi(repo, Actions(readText = reader)) }
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithTag("search").performTextInput("a large candied lemon peel")
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("airead"))
        compose.onNodeWithTag("airead").tap()
        compose.waitUntil(5000) { compose.onAllNodesWithText("60 kcal").fetchSemanticsNodes().isNotEmpty() }
        val peel = repo.data.value.foods.single { it.name == "candied lemon peel" }
        assertEquals(listOf(Portion("piece", 20.0)), peel.portions)
        compose.onNodeWithTag("amount0").assertTextContains("20")
        compose.onNodeWithText("+1 piece · 20 g").tap()
        compose.onNodeWithTag("amount0").assertTextContains("40")
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("save"))
        compose.onNodeWithTag("save").tap()
        assertEquals(listOf(peel.id to 40.0), repo.data.value.entries.single { it.label == "snack" }.items.map { it.foodId to it.grams })
    }

    /** A whole day said in one go is read on the home server and saved as one meal per meal it names. */
    @Test fun aDayReadWithAiIsSavedAsSeveralMeals() {
        val repo = FakeRepo(sample())
        val reader = { _: String, _: List<String> -> listOf(AiReader.Line("oats", 80.0, "g", "breakfast"), AiReader.Line("whole milk", 200.0, "ml", "-"),
            AiReader.Line("beef shin ramen", 610.0, "g", "dinner")) }
        compose.setContent { AppUi(repo, Actions(readText = reader)) }
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithTag("search").performTextInput("80g of oats and some milk for breakfast, ramen for dinner")
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("airead"))
        compose.onNodeWithTag("airead").tap()
        compose.waitUntil(5000) { compose.onAllNodesWithTag("aisavemany").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("dinner: ? beef shin ramen").assertExists()
        compose.onNodeWithTag("aisavemany").tap()
        val es = repo.data.value.entries.filter { it.date == today && it.label.isNotBlank() }.associateBy { it.label }
        assertEquals(432.0, es["breakfast"]!!.kcal!!, 1e-9)
        assertTrue(es["dinner"]!!.pending)
    }

    @Test fun oneMealReadWithAiGoesIntoTheForm() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo, Actions(readText = { _, _ -> listOf(AiReader.Line("porridge oats", 80.0, "g", "-")) })) }
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithTag("search").performTextInput("a bowl of oats")
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("airead"))
        compose.onNodeWithTag("airead").tap()
        compose.waitUntil(5000) { compose.onAllNodesWithText("300 kcal").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aSentenceOrListIsLoggedAsOneMeal() {
        val repo = FakeRepo(sample())
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithTag("search").performTextInput("oats 80 g, milk 200 g, steak frites 900 kcal for dinner")
        compose.waitUntil(5000) { compose.onAllNodesWithTag("addlist").fetchSemanticsNodes().isNotEmpty() }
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
        compose.onNodeWithTag("statedkcal").assertExists()
        compose.onNodeWithTag("madetotal").assertTextContains("375 kcal in all", substring = true)
        compose.onNodeWithTag("savefood").tap()
        val dish = repo.data.value.foods.single { it.name == "oat bake" }
        assertEquals(Kind.RESTAURANT, dish.kind); assertEquals("Brea", dish.place)
        assertEquals(2, compose.onAllNodesWithText("375 kcal").fetchSemanticsNodes().size)   // added as 1 portion: total and its row
        compose.onNodeWithTag("mealform").performScrollToNode(hasText("＋ oat bake"))         // and offered under "Dishes at Brea"
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("save"))
        compose.onNodeWithTag("save").tap()
        assertEquals("Brea", repo.data.value.entries.single { it.place == "Brea" }.place)
        // next visit: the dish is offered at Brea
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithText("Brea").tap()
        compose.onNodeWithText("375 kcal").assertExists()             // offered under "Dishes at Brea"
        compose.onNodeWithText("＋ oat bake").tap()
        compose.onNodeWithTag("mealform").performScrollToNode(hasText("375 kcal"))
        assertTrue(compose.onAllNodesWithText("375 kcal").fetchSemanticsNodes().size >= 2)   // + the meal total and its row
    }

    @Test fun aFoodInTheLogAndInARecipeCanBeDeleted() {
        val repo = FakeRepo(sample())
        val before = repo.data.value
        val meals = before.mealsWith("oats").associate { it.id to it.kcal }
        val porridge = before.per100(before.foodById.getValue("porridge"))!!
        compose.setContent { AppUi(repo) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("porridge oats").tap()
        compose.onNodeWithTag("foodform").performScrollToNode(hasTestTag("deletefood"))
        compose.onNodeWithTag("deletefood").tap()
        compose.onNodeWithText("It's in 1 meal", substring = true).assertExists()
        compose.onNodeWithTag("confirmdelete").tap()
        val d = repo.data.value
        assertNull(d.foodById["oats"])
        assertEquals(porridge, d.per100(d.foodById.getValue("porridge"))!!, 1e-9)    // the recipe keeps it as a fixed estimate
        assertEquals(null, d.foodById.getValue("porridge").items[0].foodId)
        meals.forEach { (id, k) -> val e = d.entries.single { it.id == id }; assertEquals(k, e.kcal); assertEquals("porridge oats", e.items.single().name) }
        assertTrue(d.entries.none { e -> e.items.any { it.foodId == "oats" } })
    }

    @Test fun aChainsPublishedKcalIsWhatTheDishCounts() {
        // logged before it had a value: "1 portion" of nothing yet
        val bake = Food("bk", "chicken bake", kind = Kind.RESTAURANT, place = "Bakery Chain", makes = 1.0)
        val early = Entry(date = today, items = listOf(Item("bk", "chicken bake", 0.0, "1 portion")))
        val repo = FakeRepo(sample() + bake + early + Place("pc", "Bakery Chain"))
        var asked: Pair<String, String>? = null
        val actions = Actions(published = { dish, place -> asked = dish to place
            AiReader.Published(true, "Chicken Bake", 424.0, null, "https://example.com/chicken-bake", "bakerychain.example", "UK menu") })
        compose.setContent { AppUi(repo, actions) }
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("chicken bake", substring = true).tap()
        compose.onNodeWithText("Edit").tap()
        compose.onNodeWithTag("lookuppublished").tap()
        compose.waitUntil(5000) { compose.onAllNodesWithTag("usepublished").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("chicken bake" to "Bakery Chain", asked)
        compose.onNodeWithText("Chicken Bake: 424 kcal").assertExists()
        compose.onNodeWithTag("usepublished").tap()
        compose.onNodeWithTag("madetotal").assertTextContains("424 kcal a portion (published)", substring = true)
        compose.onNodeWithTag("savefood").tap()
        val d = repo.data.value
        val saved = d.foodById.getValue("bk")
        assertEquals(424.0, saved.statedKcal!!, 1e-9); assertEquals("https://example.com/chicken-bake", saved.source)
        assertEquals("bakerychain.example", d.place("Bakery Chain")!!.website)    // for its logo
        // a portion is the published kcal, with no weight known
        assertEquals(424.0, Amount.grams("1 portion", saved)!! * d.per100(saved)!! / 100, 1e-9)
        // the meal logged before it had a value is filled in
        compose.waitForIdle()
        assertEquals(424.0, repo.data.value.entries.single { it.id == early.id }.kcal!!, 1e-9)
        // and logging it again starts at one portion
        val m = MealDraft(d, null, today, saved)
        assertEquals("1 portion", m.amounts.single()); assertEquals(424.0, m.built(d, 0).kcal!!, 1e-9)
        // other foods start blank
        assertEquals("", MealDraft(d, null, today, d.foodById.getValue("milk")).amounts.single())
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

    /** Developer-only: the remodelled history (v0.4) loads, every food works out, and the days match the sheet. */
    @Test fun theRemodelledHistoryLoads() {
        val f = File("../private/gutbuster-v04.json"); val sheet = File("../private/gutbuster-import.json")
        assumeTrue(f.exists() && sheet.exists())
        val d = FakeRepo(Json.parseBackup(f.readText()).items).data.value
        val incomplete = d.foods.filter { x -> x.made && (listOf<String?>(null) + x.variations.map { it.id }).any { d.per100(x, it) == null } }
        assertTrue("incomplete: ${incomplete.map { it.name }}", incomplete.isEmpty())
        d.foods.filter { !it.archived && Pinyin.hasHanzi(it.name) }.forEach { x ->
            val py = Pinyin.syllables(x.name).joinToString("")
            assertTrue("pinyin search misses ${x.name} ($py)", x in suggestions(d, py, 400))
        }
        val old = FakeRepo(Json.parseBackup(sheet.readText()).items).data.value
        val changed = old.entriesByDate.keys.filter { day -> kotlin.math.abs(old.dayKcal(day) - d.dayKcal(day)) > 1 }
        assertTrue("days changed: $changed", changed.all { it >= LocalDate.of(2026, 12, 17) })
        val pk = d.foods.single { it.name == "pancakes" }
        assertEquals("flour 2 : liquid 2 : egg 1 : fat ½", Calc.ratioCheck(d, pk)!!.text())
        val banana = pk.variations.single { it.name == "banana choc chip" }
        println("banana choc chip: " + Calc.ratioCheck(d, pk, banana.id)!!.text() + " extras " + Calc.ratioCheck(d, pk, banana.id)!!.extras)
        assertTrue(d.entries.any { it.place.isNotBlank() && it.items.size >= 5 })
        assertEquals(22, d.ratios.size)
        assertTrue(Json.newOnly(Json.parseBackup(f.readText()), d).isEmpty())
    }
}
