package app.gutbuster

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import app.common.updater.UpdateBar
import app.common.updater.UpdateUi
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.time.LocalDate
import kotlin.concurrent.thread
import androidx.core.content.FileProvider
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

class MainActivity : ComponentActivity() {
    private val shared = MutableStateFlow<MapsLink.Shared?>(null)
    companion object { /** The place "Find on Maps" was last pressed for: a link shared back is offered for it first. */ var mapsWaiting: String? = null }
    private val repo by lazy { LocalRepository.get(this) }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private val saveCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { write(it) { Csv.export(repo.data.value) } }
    private val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        write(it) { Json.backup(repo.data.value, Backups.images(this)) }
    }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) import(uri) }
    private val openReplace = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) replace(uri) }
    private var imageDone: ((String) -> Unit)? = null
    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val done = imageDone; imageDone = null
        if (uri != null && done != null) try { done(storeImage(uri)) } catch (e: Exception) { toast("Could not use that picture: ${e.message}") }
    }

    // photos for Draft with AI: shrunk and sent, never kept
    private var photoDone: ((ByteArray?) -> Unit)? = null
    private var photoUri: Uri? = null
    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val done = photoDone; photoDone = null
        done?.invoke(if (ok) photoUri?.let { photoBytes(it) } else null)
    }
    private val choosePicture = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val done = photoDone; photoDone = null
        done?.invoke(uri?.let { photoBytes(it) })
    }
    private fun photoBytes(uri: Uri): ByteArray? = try {
        val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val turn = when (android.media.ExifInterface(bytes.inputStream()).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f; android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
        }
        var bmp = scaled(bytes, 1568)
        if (turn != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(turn) }, true)
        java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    } catch (e: Exception) { toast("Could not use that photo: ${e.message}"); null }

    /** A picture no bigger than [max] pixels on its long side. */
    private fun scaled(bytes: ByteArray, max: Int): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= max) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        val scale = minOf(1.0, max.toDouble() / maxOf(bmp.width, bmp.height))
        return if (scale < 1) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
    }

    private fun write(uri: Uri?, text: () -> String) {
        if (uri == null) return
        try {
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text().toByteArray()) }
            toast("Saved")
        } catch (e: Exception) { toast("Could not save: ${e.message}") }
    }

    private fun import(uri: Uri) = try {
        val text = contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val p = Json.parseBackup(text)
        val items = Json.newOnly(p, repo.data.value)
        check(Backups.save(this, "before-import")) { "could not back up the current data first" }
        Json.saveImages(p.images, Backups.images(this))
        repo.put(items)
        toast("Imported ${items.size} new records" + if (items.size < p.items.size) " (${p.items.size - items.size} already here)" else "")
    } catch (e: Exception) { toast("Could not import: ${e.message}") }

    /** Everything is replaced by the file (a copy of what was here is saved first, and can be restored from More). */
    private fun replace(uri: Uri) = try {
        val text = contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val p = Json.parseBackup(text)
        check(Backups.save(this, "before-replace")) { "could not back up the current data first" }
        Json.saveImages(p.images, Backups.images(this))
        repo.replaceAll(p.items)
        toast("Replaced everything with ${p.items.size} records")
    } catch (e: Exception) { toast("Could not replace: ${e.message}") }

    /** Pictures are copied in, shrunk to 1080 px, so they survive the original being deleted and fit in backups. */
    private fun storeImage(uri: Uri): String {
        val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val out = scaled(bytes, 1080)
        val name = newId() + ".jpg"
        val dir = Backups.images(this).apply { mkdirs() }
        File(dir, name).outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        return name
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Logos.dir = File(cacheDir, "logos")
        val actions = Actions(
            exportCsv = { saveCsv.launch("gutbuster-log-${LocalDate.now()}.csv") },
            backup = { saveBackup.launch("gutbuster-backup-${LocalDate.now()}.json") },
            import = { openBackup.launch(arrayOf("*/*")) },
            replaceAll = { openReplace.launch(arrayOf("*/*")) },
            pickImage = { done -> imageDone = done; pickImage.launch("image/*") },
            imageDir = Backups.images(this),
            restore = { f -> try { Backups.restore(this, repo, f); toast("Restored") } catch (e: Exception) { toast("Could not restore: ${e.message}") } },
            backups = { Backups.list(this) },
            backupError = { Backups.lastError(this) },
            updates = UpdateUi.real(this, "Gutbuster", BuildConfig.UPDATE_URL, server = "robobutler"),
            openUrl = { u -> try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (e: Exception) { toast("Could not open it: ${e.message}") } },
            findOnMaps = { name ->
                mapsWaiting = name
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MapsLink.searchUrl(name)))) } catch (e: Exception) { toast("Could not open Maps: ${e.message}") }
            },
            mapsWaiting = { mapsWaiting },
            shared = shared,
            clearShared = { shared.value = null },
            readText = BuildConfig.PARSE_URL.takeIf { it.isNotBlank() }?.let { u -> { t: String, foods: List<String> -> AiReader.read(u, t, foods) } },
            scan = ::scanBarcode,
            published = BuildConfig.PARSE_URL.takeIf { it.isNotBlank() }?.let { u -> { dish: String, place: String -> AiReader.published(u, dish, place) } },
            draft = BuildConfig.PARSE_URL.takeIf { it.isNotBlank() }?.let { u -> { t: String, p: ByteArray?, k: String, foods: List<String> -> AiReader.draft(u, t, p, k, foods) } },
            takePhoto = { done ->
                photoDone = done
                val f = File(cacheDir, "photos").apply { mkdirs() }.let { File(it, "draft.jpg") }.apply { delete() }
                photoUri = FileProvider.getUriForFile(this, "$packageName.files", f)
                try { takePicture.launch(photoUri!!) } catch (e: Exception) { photoDone = null; toast("Could not open the camera: ${e.message}") }
            },
            choosePhoto = { done -> photoDone = done; choosePicture.launch("image/*") },
            offSearch = { q -> if (q.trim().all { it.isDigit() } && q.trim().length >= 8) listOfNotNull(OpenFoodFacts.byBarcode(q)) else OpenFoodFacts.search(q) },
        )
        setContent { AppUi(repo, actions) }
        handleShare(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** Google's code scanner (Play services shows the camera); [done] gets the barcode, or null if cancelled or it failed. */
    private fun scanBarcode(done: (String?) -> Unit) {
        val opts = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E).build()
        val scanner = GmsBarcodeScanning.getClient(this, opts)
        scanner.startScan()
            .addOnSuccessListener { b -> done(b.rawValue?.trim()?.takeIf { it.isNotEmpty() }) }
            .addOnCanceledListener { done(null) }
            .addOnFailureListener { e ->
                done(null)
                // the scanner comes from Play services, which may still be fetching it
                ModuleInstall.getClient(this).installModules(ModuleInstallRequest.newBuilder().addApi(scanner).build())
                toast("Couldn't scan (${e.message}). If Google is still fetching the scanner, try again in a minute.")
            }
    }

    /** A place shared from Google Maps (Share > Gutbuster) is linked to one of your places. */
    private fun handleShare(i: Intent?) {
        if (i?.action != Intent.ACTION_SEND) return
        val s = MapsLink.parse(i.getStringExtra(Intent.EXTRA_TEXT), i.getStringExtra(Intent.EXTRA_SUBJECT))
        if (s == null) { toast("Gutbuster takes places shared from Google Maps"); return }
        if (s.name.isNotBlank()) { shared.value = s; return }
        thread { val n = MapsLink.resolve(s.url)?.let { MapsLink.nameFromUrl(it) }.orEmpty(); runOnUiThread { shared.value = s.copy(name = n) } }
    }

    override fun onResume() {
        super.onResume()
        Backups.daily(this, repo.data.value, System.currentTimeMillis())
    }
}

class Actions(
    val exportCsv: () -> Unit = {}, val backup: () -> Unit = {}, val import: () -> Unit = {}, val replaceAll: () -> Unit = {},
    val pickImage: ((String) -> Unit) -> Unit = {}, val imageDir: File? = null,
    val restore: (File) -> Unit = {}, val backups: () -> List<File> = { emptyList() }, val backupError: () -> String = { "" },
    val updates: UpdateUi = UpdateUi(),
    val openUrl: (String) -> Unit = {}, val findOnMaps: (String) -> Unit = {}, val mapsWaiting: () -> String? = { null },
    val shared: StateFlow<MapsLink.Shared?> = MutableStateFlow(null), val clearShared: () -> Unit = {},
    /** Open Food Facts: a name, or a barcode. Blocks; called off the main thread. */
    val offSearch: (String) -> List<OffProduct> = { emptyList() },
    /** Draft with AI on the home server (text, photo as JPEG, kind, your foods); null when built without its address. Blocks. */
    val draft: ((String, ByteArray?, String, List<String>) -> AiReader.Draft)? = null,
    /** A photo for the AI, taken now or chosen, as a JPEG small enough to send; null if none. */
    val takePhoto: ((ByteArray?) -> Unit) -> Unit = {}, val choosePhoto: ((ByteArray?) -> Unit) -> Unit = {},
    /** Scan a barcode with the camera: the callback gets the code, or null. Null when the phone can't. */
    val scan: (((String?) -> Unit) -> Unit)? = null,
    /** A chain's published kcal for a dish (dish, place), found by the AI on the web; null without the server. Blocks. */
    val published: ((String, String) -> AiReader.Published)? = null,
    /** Read with AI on the home server (text, your foods); null when the app was built without its address. Blocks; off the main thread. */
    val readText: ((String, List<String>) -> List<AiReader.Line>)? = null,
)

/** Pages that open over the tabs. Forms keep their state (draft) on the page, so it survives a page opened on top. */
sealed interface Page {
    class Meal(val date: LocalDate, val entry: Entry? = null, val food: String? = null) : Page { var draft: MealDraft? = null }
    /** [then] gets the saved food, e.g. to add a new ingredient to the meal or recipe that asked for it. */
    class EditFood(val food: Food, val then: ((Food) -> Unit)? = null) : Page { var draft: FoodDraft? = null }
    data class ViewFood(val id: String) : Page
    data class Cook(val id: String, val factor: Double, val variation: String? = null) : Page
    /** [then] gets the food (its new version, if saving made one) and the variation, e.g. to use it in the meal that asked. */
    class EditVariation(val food: String, val variation: String?, val then: ((String, String) -> Unit)? = null) : Page { var draft: VariationDraft? = null }
    class EditRatio(val ratio: Ratio) : Page { var draft: RatioDraft? = null }
    class EditPlace(val place: Place) : Page { var draft: PlaceDraft? = null }
    class LinkPlace(val shared: MapsLink.Shared) : Page
    data class MoveLog(val id: String) : Page
}

val Accent = Color(0xFFB5532C)

@Composable
fun AppUi(repo: Repository, actions: Actions = Actions()) {
    val data by repo.data.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var day by remember { mutableStateOf(LocalDate.now()) }
    val stack = remember { mutableStateListOf<Page>() }
    // Keeps each tab's search and filter while a page is open over the tabs.
    val tabState = rememberSaveableStateHolder()
    val dark = isSystemInDarkTheme()
    val colors = if (dark) darkColorScheme(primary = Color(0xFFE0855C), secondaryContainer = Color(0xFF4A3328))
    else lightColorScheme(primary = Accent, secondaryContainer = Color(0xFFF6DDD0))
    val save: (List<Any>) -> Unit = { repo.put(it) }
    // Fill in entries the foods can now answer (a weight and a matching food), as the sheet's lookup did.
    // Look for a newer version once per start; silent when robobutler can't be reached.
    LaunchedEffect(Unit) { actions.updates.refresh(quiet = true) }
    LaunchedEffect(data) { Calc.fillIns(data).takeIf { it.isNotEmpty() }?.let { repo.put(it) } }
    val nav = Nav(open = { stack.add(it) }, close = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) })
    val shared by actions.shared.collectAsState()
    LaunchedEffect(shared) { shared?.let { nav.open(Page.LinkPlace(it)); actions.clearShared() } }

    MaterialTheme(colors) {
        Surface(Modifier.fillMaxSize()) {
            val top = stack.lastOrNull()
            if (top != null) {
                BackHandler { nav.close() }
                Box(Modifier.systemBarsPadding().imePadding()) {
                    when (top) {
                        is Page.Meal -> MealForm(data, top, actions, save = { save(listOf(it) + data.newPlace(it.place)); nav.close() }, delete = { repo.delete(it); nav.close() }, nav,
                            saveMany = { es -> save(es + es.flatMap { data.newPlace(it.place) }.distinctBy { it.name.lowercase() }); nav.close() },
                            saveFoods = { save(it) })
                        is Page.EditFood -> FoodForm(data, top, actions, save = { fs ->
                            save(followRenames(data, fs) + data.placesFor(fs, top.draft?.website.orEmpty())); nav.close()
                            val next = fs.firstOrNull { it.previous == top.food.id }
                            if (next != null && stack.lastOrNull() == Page.ViewFood(top.food.id)) { nav.close(); nav.open(Page.ViewFood(next.id)) }
                            top.then?.invoke(next ?: fs.first())
                        }, delete = { f ->
                            // its page, if open under this one, closes itself once the food is gone
                            save(unlinkFood(data, f)); repo.delete(f); nav.close()
                        }, nav)
                        is Page.ViewFood -> data.foodById[top.id]?.let { FoodView(data, it, nav) } ?: SideEffect { nav.close() }
                        is Page.Cook -> data.foodById[top.id]?.let { CookView(data, it, top.factor, top.variation, actions, nav.close) } ?: SideEffect { nav.close() }
                        is Page.EditVariation -> data.foodById[top.food]?.let { f -> VariationForm(data, f, top, save = { fs ->
                            save(fs); nav.close()
                            val next = fs.firstOrNull { it.previous == f.id }
                            top.then?.invoke(next?.id ?: f.id, top.draft!!.id)
                            // a new version opens in place of the old one
                            if (top.then == null) next?.let { n -> nav.close(); nav.open(Page.ViewFood(n.id)) }
                        }, nav) } ?: SideEffect { nav.close() }
                        is Page.EditPlace -> PlaceForm(data, top, actions, save = { save(it); nav.close() }, delete = { repo.delete(it); nav.close() }, nav)
                        is Page.LinkPlace -> LinkPlaceForm(data, top, actions.mapsWaiting(), save = { save(it); nav.close() }, nav)
                        is Page.MoveLog -> data.foodById[top.id]?.let { MoveLogForm(data, it, save = { es -> save(es); nav.close() }, nav) } ?: SideEffect { nav.close() }
                        is Page.EditRatio -> RatioForm(data, top, save = { save(listOf(it)); nav.close() }, delete = { repo.delete(it); nav.close() }, nav)
                    }
                }
            } else tabState.SaveableStateProvider("tabs") { Scaffold(Modifier.systemBarsPadding(), topBar = { UpdateBar(actions.updates) }, bottomBar = {
                NavigationBar {
                    listOf("Today" to "🍽️", "Foods" to "🥕", "Weight" to "⚖️", "Exercise" to "🏃", "More" to "⚙️").forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(tab == i, { tab = i }, { Text(icon) }, label = { Text(label) })
                    }
                }
            }) { pad ->
                Box(Modifier.padding(pad).padding(horizontal = 16.dp)) {
                    when (tab) {
                        0 -> TodayScreen(data, day, { day = it }, save, { repo.delete(it) }, nav)
                        1 -> FoodsScreen(data, nav)
                        2 -> WeightScreen(data, save) { repo.delete(it) }
                        3 -> ExerciseScreen(data, save) { repo.delete(it) }
                        else -> MoreScreen(data, save, actions)
                    }
                }
            } }
        }
    }
}

class Nav(val open: (Page) -> Unit, val close: () -> Unit)
