package app.gutbuster

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** "+1 slice" adds grams, and both Save buttons (top bar and bottom) save them. The top one used to save the old amount. */
@RunWith(RobolectricTestRunner::class)
class PieceTest {
    @get:Rule val compose = createComposeRule()
    private val bread = Food("bread", "bread", 250.0, portions = listOf(Portion("slice", 36.0)))

    private fun logged(repo: FakeRepo) = repo.data.value.entries.single().items.single().grams

    @Test fun newLogTopSave() {
        val repo = FakeRepo(listOf(Profile(182.0, LocalDate.of(1990, 1, 1)), bread))
        compose.setContent { AppUi(repo, Actions()) }
        compose.onNodeWithText("＋ Log food").tap()
        compose.onNodeWithTag("search").performTextInput("bread")
        compose.waitUntil(3000) { compose.onAllNodesWithText("bread").fetchSemanticsNodes().size > 1 }
        compose.onAllNodesWithText("bread")[1].tap()
        compose.onNodeWithTag("amount0").performClick()
        compose.onNodeWithText("+1 slice · 36 g").tap()
        compose.onNodeWithText("+1 slice · 36 g").tap()
        compose.onNodeWithTag("amount0").assertTextContains("72")
        compose.onAllNodesWithText("Save")[0].tap()
        compose.waitForIdle()
        assertEquals(72.0, logged(repo), 1e-9)
    }

    @Test fun editLog() {
        val repo = FakeRepo(listOf(Profile(182.0, LocalDate.of(1990, 1, 1)), bread, Entry.one(LocalDate.now(), "bread", "bread", 36.0, 90.0, createdAt = 1)))
        compose.setContent { AppUi(repo, Actions()) }
        compose.onAllNodesWithText("bread", substring = true)[0].tap()
        compose.waitForIdle()
        compose.onNodeWithText("+1 slice · 36 g").tap()
        compose.onNodeWithTag("amount0").assertTextContains("72")
        compose.onNodeWithTag("mealform").performScrollToNode(hasTestTag("save"))
        compose.onNodeWithTag("save").tap()
        compose.waitForIdle()
        assertEquals(72.0, logged(repo), 1e-9)
    }
}
