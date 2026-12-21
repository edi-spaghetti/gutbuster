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
        val f = File("../private/gutbuster-v0.10-data.json")
        assumeTrue(System.getenv("GUTBUSTER_SHOTS") != null && f.exists())
        val p = Json.parseBackup(f.readText())
        val dir = File("build/shots").apply { mkdirs() }
        Json.saveImages(p.images, File(dir, "img"))
        val repo = FakeRepo(p.items)
        val u = app.common.updater.UpdateUi("Gutbuster", "0.6", check = { app.common.updater.Release(7, "0.7", "x.apk", "00", "Barcode scanning and a weekly chart") })
        compose.setContent { AppUi(repo, Actions(imageDir = File(dir, "img"), updates = u)) }
        fun shot(n: String) {
            compose.waitForIdle()
            val v = compose.activity.window.decorView
            val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp))
            File(dir, "$n.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        compose.onNodeWithText("‹").tap()
        shot("1-today19")
        compose.onNodeWithText("Foods").tap()
        compose.onNodeWithText("Ratios").tap(); shot("2-ratios")
        compose.onNodeWithTag("ratios").performScrollToNode(hasText("pancake"))
        compose.onNodeWithText("pancake").tap(); shot("3-ratio-pancake")
        compose.onAllNodesWithText("‹ Back")[0].tap()
        compose.onNodeWithText("Recipes").tap()
        compose.onNodeWithTag("foods").performScrollToNode(hasText("🍲 pancakes"))
        compose.onNodeWithText("🍲 pancakes").tap(); shot("4-pancakes")
        compose.onNodeWithText("banana choc chip").tap(); shot("5-pancakes-banana")
        compose.onAllNodesWithText("‹ Back")[0].tap()
        compose.onNodeWithTag("foods").performScrollToNode(hasText("🍲 toast"))
        compose.onNodeWithText("🍲 toast").tap(); shot("6-toast")
        compose.onAllNodesWithText("‹ Back")[0].tap()
        compose.onNodeWithText("Dishes").tap(); shot("7-dishes")
        compose.onNodeWithText("🍽️ cassoulet").tap(); shot("8-cassoulet")
        compose.onAllNodesWithText("‹ Back")[0].tap()
        compose.onNodeWithText("Restaurants").tap(); shot("9-restaurants")
        compose.onNodeWithTag("foods").performScrollToNode(hasText("🏠 dragon roll", substring = true))
        compose.onNodeWithText("🏠 dragon roll", substring = true).tap(); shot("10-dragon-roll")
        compose.onAllNodesWithText("‹ Back")[0].tap()
        compose.onNodeWithText("Products").tap(); shot("13-products")
        compose.onNodeWithText("🏷️ guylian seahorses").tap(); shot("14-product-edit")
        compose.onNodeWithTag("product").assertExists()
        compose.onNodeWithTag("pastmeals").tap()
        compose.onNodeWithText("🏷️ guylian seahorses  ·", substring = true).tap(); shot("18-past-meals")
        compose.onAllNodesWithText("‹ Back")[0].tap()
        compose.onAllNodesWithText("‹ Back")[0].tap()
        compose.onNodeWithText("Places").performScrollTo().tap(); shot("15-places")
        compose.onAllNodesWithText("not on Maps")[0].tap(); shot("16-place")
        compose.onAllNodesWithText("‹ Back")[0].tap()
        compose.onNodeWithText("Ingredients").performScrollTo().tap()
        compose.onNodeWithText("＋ New").tap(); compose.onNodeWithText("Ingredient").tap()
        compose.onNodeWithTag("product").tap(); shot("17-new-product")
        compose.onAllNodesWithText("‹ Back")[0].tap()
        compose.onNodeWithText("More").tap(); shot("11-more")
        compose.onNodeWithText("Check for updates").performScrollTo(); shot("12-more-app")
    }
}
