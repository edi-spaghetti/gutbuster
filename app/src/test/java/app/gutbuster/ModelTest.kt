package app.gutbuster

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ModelTest {
    private val d0 = LocalDate.of(2026, 11, 1)

    @Test fun expressions() {
        assertEquals(140.0, Expr.eval("=199-59")!!, 1e-9)
        assertEquals(1.0, Expr.eval("2*1/2")!!, 1e-9)
        assertEquals(24.0, Expr.eval("120/5")!!, 1e-9)
        assertEquals(87.5, Expr.eval("(80+95)*0.5")!!, 1e-9)
        assertEquals(200.0, Expr.eval("8x25")!!, 1e-9)
        assertEquals(-10.0, Expr.eval("-10")!!, 1e-9)
        assertEquals(2.5, Expr.eval("2,5")!!, 1e-9)
        assertEquals(0.5, Expr.eval("½")!!, 1e-9)
        assertEquals(1.5, Expr.eval("1½")!!, 1e-9)
        assertNull(Expr.eval("abc")); assertNull(Expr.eval("")); assertNull(Expr.eval("2+")); assertNull(Expr.eval("(2"))
        assertEquals("199-59", Expr.keep("=199-59")); assertEquals("", Expr.keep("140"))
    }

    @Test fun recipesNestAndUseCookedWeight() {
        val flour = Food("f", "flour", 364.0); val water = Food("w", "water", 0.0); val oil = Food("o", "oil", 884.0)
        val dough = Food("d", "dough", kind = Kind.RECIPE, items = listOf(Item("f", "flour", 500.0), Item("w", "water", 300.0), Item("o", "oil", 20.0)))
        val pizza = Food("p", "pizza", kind = Kind.DISH, items = listOf(Item("d", "dough", 410.0), Item(null, "topping", 100.0, kcal = 250.0)), finishedWeight = 450.0)
        val data = Data(foods = listOf(flour, water, oil, dough, pizza))
        val doughP100 = (1820.0 + 176.8) * 100 / 820
        assertEquals(doughP100, data.per100(dough)!!, 1e-6)
        assertEquals((doughP100 * 4.1 + 250) * 100 / 450, data.per100(pizza)!!, 1e-6)
    }

    @Test fun waterLostInCookingRaisesKcalPer100() {
        val beans = Food("b", "beans", 100.0); val water = Food("w", "water", 0.0)
        val stew = Food("s", "stew", kind = Kind.RECIPE, items = listOf(Item("b", "beans", 500.0), Item("w", "water", 500.0)))
        val data = Data(foods = listOf(beans, water, stew))
        assertEquals(50.0, data.per100(stew)!!, 1e-9)                                     // not weighed: 500 kcal in 1000 g
        val weighed = stew.copy(finishedWeight = 800.0)
        assertEquals(62.5, Data(foods = listOf(beans, water, weighed)).per100(weighed)!!, 1e-9)   // 200 g of water boiled off
    }

    @Test fun incompleteAndLoopingRecipesHaveNoValue() {
        val a = Food("a", "a", kind = Kind.RECIPE, items = listOf(Item("b", "b", 100.0)))
        val b = Food("b", "b", kind = Kind.RECIPE, items = listOf(Item("a", "a", 100.0)))
        val c = Food("c", "c", kind = Kind.RECIPE, items = listOf(Item(null, "mystery", 50.0)))
        val data = Data(foods = listOf(a, b, c))
        assertNull(data.per100(a)); assertNull(data.per100(c))
        assertTrue(data.contains(a, "b")); assertFalse(data.contains(c, "a"))
    }

    /** The worked example in the design doc: 300 g of a 2,000 g cassoulet is 15% of everything in it. */
    @Test fun workingBackwardsFromADishToItsIngredients() {
        fun ing(id: String, k: Double) = Food(id, id, k)
        val ings = listOf(ing("beans", 65.0), ing("butter", 744.0), ing("cabbage", 25.0), ing("sausage", 240.0), ing("panko", 360.0))
        val stew = Food("stew", "bean stew", kind = Kind.RECIPE, items = listOf(Item("beans", "beans", 600.0), Item("butter", "butter", 25.0)), finishedWeight = 1300.0)
        val cab = Food("cab", "roast cabbage", kind = Kind.RECIPE, items = listOf(Item("cabbage", "cabbage", 400.0), Item("sausage", "sausage", 300.0), Item("butter", "butter", 15.0)), finishedWeight = 600.0)
        val crumbs = Food("cr", "crumbs", kind = Kind.RECIPE, items = listOf(Item("panko", "panko", 80.0), Item("butter", "butter", 20.0)))
        val dish = Food("dish", "cassoulet", kind = Kind.DISH, items = listOf(Item("stew", "bean stew", 1300.0), Item("cab", "roast cabbage", 600.0), Item("cr", "crumbs", 100.0)))
        val data = Data(foods = ings + listOf(stew, cab, crumbs, dish))
        val parts = Calc.breakdown(data, dish, 300.0).associateBy { it.key }
        assertEquals(90.0, parts.getValue("beans").grams, 1e-9)
        assertEquals((25 + 15 + 20) * 0.15, parts.getValue("butter").grams, 1e-9)     // butter from all three recipes, added up
        assertEquals(45.0, parts.getValue("sausage").grams, 1e-9)
        assertEquals(data.per100(dish)!! * 3, parts.values.sumOf { it.kcal!! }, 1e-6)
        assertEquals("sausage", Calc.breakdown(data, dish, 300.0).first().name)        // biggest kcal first
    }

    @Test fun variationsSwapIngredientsWithoutANewRecipe() {
        val oil = Food("oil", "olive oil", 884.0); val butter = Food("butter", "butter", 744.0); val leek = Food("leek", "leek", 61.0)
        val std = listOf(Item("leek", "leek", 200.0), Item("oil", "olive oil", 20.0))
        val v = Variation("v", "with butter", listOf(Item("leek", "leek", 200.0), Item("butter", "butter", 30.0)), finishedWeight = 180.0)
        val r = Food("r", "leeks", kind = Kind.RECIPE, items = std, variations = listOf(v))
        val data = Data(foods = listOf(oil, butter, leek, r))
        assertEquals((122 + 176.8) * 100 / 220, data.per100(r)!!, 1e-9)
        assertEquals((122 + 223.2) * 100 / 180, data.per100(r, "v")!!, 1e-9)
        val part = Calc.breakdown(data, r, 90.0, "v").associateBy { it.key }
        assertEquals(15.0, part.getValue("butter").grams, 1e-9); assertNull(part["oil"])
    }

    @Test fun amountsInGramsOrPortions() {
        val bread = Food("b", "bread", 250.0, portions = listOf(Portion("slice", 36.0)))
        val pie = Food("p", "custard pie", kind = Kind.DISH, items = listOf(Item("b", "bread", 800.0)), makes = 8.0)
        val steak = Food("s", "steak frites", kind = Kind.RESTAURANT, place = "Brea", items = listOf(Item("b", "bread", 450.0)))
        assertEquals(200.0, Amount.grams("200", bread)!!, 1e-9)
        assertEquals(200.0, Amount.grams("200 g", bread)!!, 1e-9)
        assertEquals(140.0, Amount.grams("199-59", bread)!!, 1e-9)
        assertEquals(72.0, Amount.grams("2 slices", bread)!!, 1e-9)
        assertEquals(36.0, Amount.grams("a slice", bread)!!, 1e-9)
        assertEquals(50.0, Amount.grams("½ pie", pie)!!, 1e-9)
        assertEquals(150.0, Amount.grams("1½ portions", pie)!!, 1e-9)
        assertEquals(450.0, Amount.grams("1 portion", steak)!!, 1e-9)
        assertEquals(225.0, Amount.grams("half", steak)!!, 1e-9)
        assertNull(Amount.grams("2 bananas", bread))
    }

    @Test fun changingALoggedRecipeMakesANewVersion() {
        val oil = Food("oil", "olive oil", 884.0); val leek = Food("leek", "leek", 61.0)
        val r = Food("r", "leeks", kind = Kind.RECIPE, items = listOf(Item("leek", "leek", 200.0), Item("oil", "olive oil", 20.0)))
        val dish = Food("d", "leek pie", kind = Kind.DISH, items = listOf(Item("r", "leeks", 100.0)))
        val fresh = Data(foods = listOf(oil, leek, r, dish))
        val changed = r.copy(items = listOf(Item("leek", "leek", 200.0), Item("oil", "olive oil", 10.0)))
        assertEquals(listOf(changed), Calc.saveMade(fresh, changed))                    // never logged: changed in place
        assertEquals(listOf(r.copy(steps = listOf(Step("fry")))), Calc.saveMade(fresh, r.copy(steps = listOf(Step("fry")))))

        val data = fresh.copy(entries = listOf(Entry.one(d0, "leek pie", "d", 150.0, 99.0)))  // the dish was eaten
        val out = Calc.saveMade(data, changed)
        val old = out.single { it.id == "r" }; val v2 = out.single { it.previous == "r" }
        assertEquals("leeks v1", old.name); assertTrue(old.archived); assertEquals(r.items, old.items)
        assertEquals("leeks v2", v2.name); assertEquals(changed.items, v2.items)
        val oldDish = out.single { it.id == "d" }; val dish2 = out.single { it.previous == "d" }  // the logged dish follows, as a new version too
        assertEquals("leek pie v1", oldDish.name); assertEquals("r", oldDish.items.single().foodId)
        assertEquals("leek pie v2", dish2.name); assertEquals(v2.id, dish2.items.single().foodId)
        val after = Data(foods = listOf(oil, leek) + out, entries = data.entries)
        assertEquals(dish2.id, after.latest("d")); assertEquals(dish2.id, after.usage.keys.single())
        assertEquals("leeks v3", Calc.saveMade(after.copy(entries = after.entries + Entry.one(d0, "x", v2.id, 1.0, 1.0)),
            v2.copy(finishedWeight = 150.0)).single { it.previous == v2.id }.name)
    }

    @Test fun learnedMaintenanceComesFromIntakeAndWeightTrend() {
        // 28 days eating 2000 kcal while losing 0.5 kg/week -> burning 2000 + 0.5*7700/7 = 2550
        val entries = (1..28).map { Entry.one(d0.plusDays(it.toLong() - 1), "food", kcal = 2000.0) }
        val weights = (0..4).map { Weight(date = d0.plusDays(it * 7L), kg = 70.0 - it * 0.5) }
        val data = Data(Profile(182.0, LocalDate.of(1990, 1, 1)), entries = entries, weights = weights)
        val l = Calc.learned(data, d0.plusDays(28))!!
        assertEquals(2000.0, l.avgIntake, 1e-6)
        assertEquals(-0.5, l.kgPerWeek, 1e-6)
        assertEquals(2550.0, l.maintenance, 1e-6)
        assertEquals("learned", Calc.target(data, d0.plusDays(28))!!.how)
    }

    @Test fun daysWithThingsToFillInDoNotCount() {
        val entries = (1..28).map { Entry.one(d0.plusDays(it - 1L), "x", kcal = 2000.0) } +
            (1..20).map { Entry.one(d0.plusDays(it - 1L), "dinner out") }
        val weights = (0..4).map { Weight(date = d0.plusDays(it * 7L), kg = 70.0) }
        val data = Data(Profile(182.0, LocalDate.of(1990, 1, 1)), entries = entries, weights = weights)
        assertNull(Calc.learned(data, d0.plusDays(28)))   // only 8 complete days
        assertEquals("formula", Calc.target(data, d0.plusDays(28))!!.how)
    }

    @Test fun formulaIsMifflinStJeorTimesActivityPlusExercise() {
        // 68 kg, 182 cm, aged 36.96 -> 680 + 1137.5 - 184.8 + 5 = 1637.7; x1.2 = 1965.2
        val p = Profile(182.0, LocalDate.of(1990, 1, 1))
        val day = LocalDate.of(2026, 12, 17)
        val data = Data(p, weights = listOf(Weight(date = day.minusDays(5), kg = 68.0)))
        assertEquals(1637.7, Calc.bmr(p, 68.0, day)!!, 0.5)
        assertEquals(1965.2, Calc.formulaTarget(data, day)!!, 0.5)
        val withRuns = data.copy(exercises = listOf(Exercise(date = day, kcal = 700.0), Exercise(date = day.minusDays(8), kcal = 999.0)))
        assertEquals(1965.2 + 100, Calc.formulaTarget(withRuns, day)!!, 0.5)
    }

    @Test fun trendSmoothsDaily() {
        val t = Calc.trend(listOf(Weight(date = d0, kg = 70.0), Weight(date = d0.plusDays(2), kg = 69.0)), d0.plusDays(3))
        assertEquals(4, t.size)
        assertEquals(70.0, t[1].second, 1e-9)
        assertEquals(70 - 0.19, t[2].second, 1e-9)   // two days' gap: 1 - 0.9^2 = 19%
    }

    @Test fun itemsWithAWeightFillThemselvesInFromFoods() {
        val milk = Food("m", "whole milk", 66.0)
        val es = listOf(
            Entry.one(d0, "whole milk", grams = 200.0, id = "a"),                 // name matches: filled
            Entry.one(d0, "x", foodId = "m", grams = 100.0, id = "b"),            // linked: filled
            Entry.one(d0, "排骨", grams = 73.0, id = "c"),                         // no such food yet: stays
            Entry.one(d0, "dinner out", id = "d"),                                // no weight: stays
            Entry.one(d0, "whole milk", grams = 50.0, kcal = 10.0, id = "e"),     // already has kcal: never touched
            Entry("f", d0, listOf(Item(null, "whole milk", 150.0), Item(null, "mystery", 20.0)), name = "plate"))
        val out = Calc.fillIns(Data(foods = listOf(milk), entries = es)).associateBy { it.id }
        assertEquals(setOf("a", "b", "f"), out.keys)
        assertEquals(132.0, out["a"]!!.kcal!!, 1e-9); assertEquals("m", out["a"]!!.items.single().foodId)
        assertEquals(66.0, out["b"]!!.kcal!!, 1e-9)
        assertEquals(99.0, out["f"]!!.kcal!!, 1e-9)
        assertTrue(out["f"]!!.pending)                                  // the mystery item still needs a value
    }

    @Test fun typedListsBecomeMealItems() {
        val foods = listOf(Food("c", "cabbage", 25.0), Food("s", "smoked sausage", 239.0), Food("b", "battered sausage", 320.0), Food("r", "white rice", 130.0),
            Food("k", "roasted cabbage cassoulet", kind = Kind.DISH, items = listOf(Item("c", "cabbage", 100.0))))
        val data = Data(foods = foods, entries = listOf(Entry.one(d0, "smoked sausage", "s", kcal = 1.0)))
        val items = ListParser.parse("cannellini cassoulet 227 g, sausage 57 g. 156 g. cabbage 157g; rice 200 grams\nlarge fries 444 kcal, 3 and 1/2 chicken nuggets", data)
        assertEquals(listOf("cannellini cassoulet", "smoked sausage", "?", "cabbage", "white rice", "large fries", "3 and 1/2 chicken nuggets"), items.map { it.name })
        assertEquals(listOf(227.0, 57.0, 156.0, 157.0, 200.0, 0.0, 0.0), items.map { it.grams })
        assertEquals(listOf(null, "s", null, "c", "r", null, null), items.map { it.foodId })   // "sausage" -> the one you eat most
        assertEquals(39.25, items[3].kcal!!, 1e-9)
        assertEquals(444.0, items[5].kcal!!, 1e-9)
        assertEquals(2.5, ListParser.parse("oil 2.5 g", data).single().grams, 1e-9)
        val said = ListParser.parseMeal("I had 300g of roasted cabbage cassoulet for dinner", data)
        assertEquals("dinner", said.label)
        assertEquals("k", said.items.single().foodId); assertEquals(300.0, said.items.single().grams, 1e-9)
        assertEquals("second breakfast", ListParser.parseMeal("rice 200 g for second breakfast", data).label)
    }

    @Test fun ratiosParseAndCheckRecipes() {
        val pancake = Ratio("pk", "pancake", Ratio.parse("flour 2, liquid 2, egg 1, fat ½")!!)
        assertEquals("flour 2 : liquid 2 : egg 1 : fat ½", pancake.text())
        assertEquals(Ratio.parse("flour 2 : liquid 2 : egg 1 : fat 0.5"), pancake.parts)
        assertEquals(listOf(RatioPart("liquid", 3.0), RatioPart("flour", 1.0)), Ratio.parse("3 liquid, 1 flour"))
        assertNull(Ratio.parse("flour two")); assertNull(Ratio.parse(""))
        val flour = Food("f", "flour", 342.0, role = "flour"); val milk = Food("m", "milk", 66.0, role = "liquid")
        val egg = Food("e", "eggs", 143.0, role = "egg"); val butter = Food("b", "butter", 746.0, role = "fat")
        val banana = Food("ba", "bananas", 89.0); val chips = Food("c", "chocolate chips", 551.0)
        // banana fills the liquid; chocolate chips are an extra
        val rec = Food("r", "banana pancakes", kind = Kind.RECIPE, ratio = "pk", items = listOf(Item("f", "flour", 200.0), Item("ba", "bananas", 150.0, role = "liquid"),
            Item("m", "milk", 50.0), Item("e", "eggs", 100.0), Item("b", "butter", 50.0), Item("c", "chocolate chips", 80.0)))
        val data = Data(foods = listOf(flour, milk, egg, butter, banana, chips, rec), ratios = listOf(pancake))
        val c = Calc.ratioCheck(data, rec)!!
        assertEquals(listOf("flour" to 2.0, "liquid" to 2.0, "egg" to 1.0, "fat" to 0.5), c.mine.map { it.first to Math.round(it.second * 100) / 100.0 })
        assertEquals(listOf("chocolate chips"), c.extras); assertTrue(c.missing.isEmpty())
        assertEquals("flour 2 : liquid 2 : egg 1 : fat ½", c.text())
        assertEquals(listOf("flour", "liquid", "egg", "fat"), data.roles)
        // a batch from the ratio: 550 g = 200 : 200 : 100 : 50, using the ingredient that plays each role
        val made = Calc.fromRatio(data, pancake, 550.0)
        assertEquals(listOf("flour" to 200.0, "milk" to 200.0, "eggs" to 100.0, "butter" to 50.0), made.map { it.name to it.grams })
        // a role nobody plays yet stays as a named gap to fill
        val v = Calc.fromRatio(data, Ratio(name = "x", parts = listOf(RatioPart("acid", 1.0))), 10.0).single()
        assertNull(v.foodId); assertEquals("acid", v.role)
        assertNull(Calc.ratioCheck(data, flour))
    }
}

class SearchTest {
    private fun food(name: String) = Food(id = name, name = name, kind = Kind.INGREDIENT)

    @Test fun chineseNamesMatchTheirPinyin() {
        val f = food("肉夹馍")
        assertTrue(Search.matches(f, "roujiamo"))
        assertTrue(Search.matches(f, "rou jia mo"))
        assertTrue(Search.matches(f, "rjm"))
        assertTrue(Search.matches(f, "肉夹"))
        assertTrue(Search.startsWith(f, "rouj"))
        assertFalse(Search.matches(f, "dumpling"))
        assertTrue(Search.matches(food("茄夹"), "qiejia"))
        assertTrue(Search.matches(food("牛肉酸辣馄饨"), "huntun"))
    }

    @Test fun englishNamesAreUnchanged() {
        assertEquals("toast ", Search.key("toast"))
        assertFalse(Search.matches(food("toast"), "rjm"))
    }
}

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class UpdatesTest {
    @Test fun releaseFileParses() {
        val r = app.common.updater.Updater.parse("""{"versionCode":7,"versionName":"0.7","apk":"Gutbuster-v0.7.apk","sha256":"ABC123","notes":"New things"}""")
        assertEquals(app.common.updater.Release(7, "0.7", "Gutbuster-v0.7.apk", "abc123", "New things"), r)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", app.common.updater.Updater.sha256("abc".toByteArray()))
    }

    @Test fun mapsSharesAreRead() {
        val a = MapsLink.parse("Noodle Bar\n10 High St, Townsville T1 1AA\nhttps://maps.app.goo.gl/AbC123")!!
        assertEquals(MapsLink.Shared("Noodle Bar", "10 High St, Townsville T1 1AA", "https://maps.app.goo.gl/AbC123"), a)
        val b = MapsLink.parse("https://maps.app.goo.gl/AbC123", "Dumpling House")!!
        assertEquals("Dumpling House", b.name); assertEquals("", b.address)
        val c = MapsLink.parse("Brea, 99 Low Rd, Somewhere https://maps.app.goo.gl/x")!!
        assertEquals("Brea", c.name); assertEquals("99 Low Rd, Somewhere", c.address)
        assertEquals("Le Bistro", MapsLink.nameFromUrl("https://www.google.com/maps/place/Le+Bistro/@51.5,-0.1,17z/data=x"))
        assertNull(MapsLink.parse("just some text https://example.com"))
        assertTrue(MapsLink.searchUrl("The Corner Cafe").endsWith("query=The+Corner+Cafe"))
    }

    @Test fun searchIgnoresApostrophesAndFindsBrands() {
        val f = Food("j", "Sourdough Wholemeal Ciabatta", 220.0, brand = "Jason's")
        assertTrue(Search.matches(f, "jasons ciabatta")); assertTrue(Search.matches(f, "Jason's sourdough"))
        assertFalse(Search.matches(f, "tyrrells"))
    }
}
