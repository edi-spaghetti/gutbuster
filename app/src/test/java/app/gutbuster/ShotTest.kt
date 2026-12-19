package app.gutbuster

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Developer-only: pictures of the main screens with the real data, for a look before sending a build. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class ShotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun screens() {
        val f = File("../private/gutbuster-import.json")
        assumeTrue(System.getenv("GUTBUSTER_SHOTS") != null && f.exists())
        val p = Json.parseBackup(f.readText())
        val dir = File("build/shots").apply { mkdirs() }
        Json.saveImages(p.images, File(dir, "img"))
        val extra = File("../private/gutbuster-2026-12-18-19.json")
        val repo = FakeRepo(p.items + if (extra.exists()) Json.parseBackup(extra.readText()).items else emptyList())
        compose.setContent { AppUi(repo, Actions(imageDir = File(dir, "img"))) }
        fun shot(n: String) {
            compose.waitForIdle()
            val v = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp))
            File(dir, "$n.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        shot("0-today19")
        if (extra.exists()) { compose.onNodeWithText("cassoulet dinner").performClick(); shot("0-meal"); compose.onAllNodesWithText("‹ Back")[0].performClick() }
        compose.onNodeWithText("‹").performClick(); compose.onNodeWithText("‹").performClick()
        shot("1-today")
        compose.onNodeWithText("＋ Add food").performClick(); shot("2-add")
        compose.onNodeWithTag("search").performTextInput("chick"); shot("3-search")
        compose.onAllNodesWithText("‹ Back")[0].performClick()
        compose.onNodeWithText("Foods").performClick(); shot("4-foods")
        compose.onNodeWithTag("foods").performScrollToNode(hasText("🍲 roasted cabbage cassoulet (Byron Talbott)"))
        compose.onNodeWithText("🍲 roasted cabbage cassoulet (Byron Talbott)").performClick(); shot("5-recipe")
        compose.onNodeWithText("Cook step by step").performClick(); shot("6-cook")
        compose.onAllNodesWithText("‹ Back")[0].performClick(); compose.onAllNodesWithText("‹ Back")[0].performClick()
        compose.onNodeWithText("Weight").performClick(); shot("7-weight")
        compose.onNodeWithText("More").performClick(); shot("8-more")
    }
}
