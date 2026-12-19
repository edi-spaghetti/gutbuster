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
        assertNull(Expr.eval("abc")); assertNull(Expr.eval("")); assertNull(Expr.eval("2+")); assertNull(Expr.eval("(2"))
        assertEquals("199-59", Expr.keep("=199-59")); assertEquals("", Expr.keep("140"))
    }

    @Test fun recipesNestAndUseCookedWeight() {
        val flour = Food("f", "flour", 364.0); val water = Food("w", "water", 0.0); val oil = Food("o", "oil", 884.0)
        val dough = Food("d", "dough", recipe = true, items = listOf(Item("f", "flour", 500.0), Item("w", "water", 300.0), Item("o", "oil", 20.0)))
        val pizza = Food("p", "pizza", recipe = true, items = listOf(Item("d", "dough", 410.0), Item(null, "topping", 100.0, kcal = 250.0)), finishedWeight = 450.0)
        val data = Data(foods = listOf(flour, water, oil, dough, pizza))
        val doughP100 = (1820.0 + 176.8) * 100 / 820
        assertEquals(doughP100, data.per100(dough)!!, 1e-6)
        assertEquals((doughP100 * 4.1 + 250) * 100 / 450, data.per100(pizza)!!, 1e-6)
    }

    @Test fun incompleteAndLoopingRecipesHaveNoValue() {
        val a = Food("a", "a", recipe = true, items = listOf(Item("b", "b", 100.0)))
        val b = Food("b", "b", recipe = true, items = listOf(Item("a", "a", 100.0)))
        val c = Food("c", "c", recipe = true, items = listOf(Item(null, "mystery", 50.0)))
        val data = Data(foods = listOf(a, b, c))
        assertNull(data.per100(a)); assertNull(data.per100(c))
    }

    @Test fun learnedMaintenanceComesFromIntakeAndWeightTrend() {
        // 28 days eating 2000 kcal while losing 0.5 kg/week -> burning 2000 + 0.5*7700/7 = 2550
        val entries = (1..28).map { Entry(date = d0.plusDays(it.toLong() - 1), name = "food", kcal = 2000.0) }
        val weights = (0..4).map { Weight(date = d0.plusDays(it * 7L), kg = 70.0 - it * 0.5) }
        val data = Data(Profile(182.0, LocalDate.of(1990, 1, 1)), entries = entries, weights = weights)
        val l = Calc.learned(data, d0.plusDays(28))!!
        assertEquals(2000.0, l.avgIntake, 1e-6)
        assertEquals(-0.5, l.kgPerWeek, 1e-6)
        assertEquals(2550.0, l.maintenance, 1e-6)
        assertEquals("learned", Calc.target(data, d0.plusDays(28))!!.how)
    }

    @Test fun daysWithThingsToFillInDoNotCount() {
        val entries = (1..28).flatMap { listOf(Entry(date = d0.plusDays(it - 1L), name = "x", kcal = 2000.0)) } +
            (1..20).map { Entry(date = d0.plusDays(it - 1L), name = "dinner out", kcal = null) }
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
}
