package app.gutbuster

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Google Maps links without a Google account or API key: "Find on Maps" opens the Maps app searching a name, and the
 * place you pick there is shared back (Share > Gutbuster) as its name, address and a maps.app.goo.gl link.
 */
object MapsLink {
    data class Shared(val name: String, val address: String, val url: String)

    private val urlRe = Regex("""https?://(?:maps\.app\.goo\.gl|goo\.gl/maps|(?:www\.)?google\.[a-z.]+/maps|maps\.google\.[a-z.]+)\S*""", RegexOption.IGNORE_CASE)

    fun searchUrl(q: String) = "https://www.google.com/maps/search/?api=1&query=" + URLEncoder.encode(q.trim(), "UTF-8")

    /** What the Maps app shares: usually "Name\nAddress\nhttps://maps.app.goo.gl/..."; null when there's no Maps link in it. */
    fun parse(text: String?, subject: String? = null): Shared? {
        if (text == null) return null
        val url = urlRe.find(text)?.value ?: return null
        val lines = text.replace(url, "\n").split('\n').map { it.trim().trim(',') }.filter { it.isNotEmpty() }
        var name = subject?.trim()?.takeIf { it.isNotEmpty() && urlRe.find(it) == null } ?: ""
        var rest = lines
        if (name.isEmpty() && lines.isNotEmpty()) {
            if (lines.size == 1 && lines[0].contains(", ")) {
                name = lines[0].substringBefore(", "); rest = listOf(lines[0].substringAfter(", "))
            } else { name = lines[0]; rest = lines.drop(1) }
        } else if (rest.firstOrNull().equals(name, true)) rest = rest.drop(1)
        return Shared(name.ifEmpty { nameFromUrl(url) }, rest.joinToString(", "), url)
    }

    /** The place name inside a full Maps link: .../maps/place/Noodle+Bar/@51.5,... */
    fun nameFromUrl(url: String): String =
        Regex("""/maps/place/([^/@?]+)""").find(url)?.groupValues?.get(1)?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }?.trim() ?: ""

    /** Where a short link points (one redirect), to read the name from when the share had only the link. Blocks; null if unreachable. */
    fun resolve(url: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false; c.connectTimeout = 8000; c.readTimeout = 8000
        try { c.getHeaderField("Location") } finally { c.disconnect() }
    }.getOrNull()
}

/**
 * Chains' logos, by their website: Google's icon for the site, fetched once and kept in the app's cache (not in
 * backups: it can always be fetched again). Only the website's name is sent.
 */
object Logos {
    /** Where logos are kept; null (as in tests) = no logos. */
    var dir: File? = null
    private val seen = ConcurrentHashMap<String, Optional>()
    class Optional(val bmp: ImageBitmap?)

    fun domain(website: String) = website.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.")
        .substringBefore('/').filter { it.isLetterOrDigit() || it == '.' || it == '-' }

    /** Blocks: the logo for [website], or null when there is none or it can't be fetched. */
    fun get(website: String): ImageBitmap? {
        val d = dir ?: return null
        val name = domain(website).takeIf { it.contains('.') } ?: return null
        seen[name]?.let { return it.bmp }
        val f = File(d, "$name.png")
        if (f.length() == 0L) runCatching {
            d.mkdirs()
            val c = URL("https://www.google.com/s2/favicons?sz=128&domain=" + URLEncoder.encode(name, "UTF-8")).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 8000
            try { if (c.responseCode == 200) f.writeBytes(c.inputStream.readBytes()) } finally { c.disconnect() }
        }
        val bmp = if (f.length() > 0) android.graphics.BitmapFactory.decodeFile(f.path)?.asImageBitmap() else null
        // a failed fetch is tried again next time the app starts
        seen[name] = Optional(bmp)
        return bmp
    }
}

/** The logo of the chain at [website], if it has one; nothing otherwise. */
@Composable
fun Logo(website: String?, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    if (website.isNullOrBlank() || Logos.dir == null) return
    val bmp by produceState<ImageBitmap?>(null, website) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Logos.get(website) } }
    bmp?.let { Image(it, null, modifier.size(size).clip(RoundedCornerShape(4.dp))) }
}

/** The website of the place called [name], for its logo. */
fun Data.website(name: String) = place(name)?.website.orEmpty()

/** Places to save with [foods]: place names not saved yet, and the [website] found for a restaurant dish's place, if it has none. */
fun Data.placesFor(foods: List<Food>, website: String = ""): List<Place> {
    val out = foods.flatMap { newPlace(it.place) }.distinctBy { it.name.lowercase() }.toMutableList()
    val name = foods.firstOrNull { it.kind == Kind.RESTAURANT }?.place?.trim().orEmpty()
    if (website.isBlank() || name.isEmpty()) return out
    val i = out.indexOfFirst { it.name.equals(name, true) }
    if (i >= 0) out[i] = out[i].copy(website = website)
    else place(name)?.takeIf { it.website.isBlank() }?.let { out += it.copy(website = website) }
    return out
}

/** A place not saved yet, if [name] is new: meals and dishes saved with a place name add it to the places list. */
fun Data.newPlace(name: String): List<Place> = if (name.isBlank() || place(name) != null) emptyList() else listOf(Place(name = name.trim()))

/** Saving [p] under a new name renames it in the meals and restaurant dishes that name it. */
fun renamePlace(data: Data, old: String, p: Place): List<Any> {
    if (old.isBlank() || old.trim() == p.name.trim()) return listOf(p)
    val o = old.trim().lowercase()
    return listOf<Any>(p) + data.foods.filter { it.place.trim().lowercase() == o }.map { it.copy(place = p.name) } +
        data.entries.filter { it.place.trim().lowercase() == o }.map { it.copy(place = p.name) }
}

/** The line under a place field: the Maps address when linked, else a button to find it on Maps. */
@Composable
fun PlaceLink(data: Data, name: String, actions: Actions) {
    if (name.isBlank()) return
    val p = data.place(name)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Logo(p?.website, 24.dp, Modifier.padding(end = 8.dp))
        if (p != null && p.linked) Text("📍 " + p.address.ifBlank { p.mapsName.ifBlank { "On Google Maps" } }, Modifier.weight(1f)
            .clickable { actions.openUrl(p.mapsUrl) }.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        else TextButton({ actions.findOnMaps(name.trim()) }, Modifier.testTag("findonmaps")) { Text("📍 Find \"${name.trim()}\" on Google Maps") }
    }
}

@Composable
fun ColumnScope.PlaceList(data: Data, words: List<String>, nav: Nav) {
    OutlinedButton({ nav.open(Page.EditPlace(Place(name = words.joinToString(" ")))) }, Modifier.fillMaxWidth()) { Text("＋ New place") }
    Text("Restaurants, cafes and shops your meals are from. Link each to Google Maps so it's always the right one.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val shown = data.placeNames.filter { n -> words.all { Search.norm(n + " " + (data.place(n)?.address ?: "")).contains(it) } }
    LazyColumn(Modifier.weight(1f).testTag("places")) {
        items(shown, key = { it }) { n ->
            val p = data.place(n)
            val dishes = data.foods.count { it.kind == Kind.RESTAURANT && !it.archived && it.place.trim().equals(n, true) }
            val visits = data.visits[n.lowercase()] ?: 0
            Column(Modifier.fillMaxWidth().clickable { nav.open(Page.EditPlace(p ?: Place(name = n))) }.padding(vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Logo(p?.website, 20.dp, Modifier.padding(end = 8.dp))
                    Text(n, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (p?.linked == true) "📍 linked" else "not on Maps", style = MaterialTheme.typography.bodySmall,
                        color = if (p?.linked == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val sub = listOfNotNull(p?.address?.ifBlank { null }, if (visits > 0) plural(visits, "meal") else null, if (dishes > 0) plural(dishes, "dish") else null)
                if (sub.isNotEmpty()) Text(sub.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            HorizontalDivider()
        }
    }
}

class PlaceDraft(p: Place) {
    var name by mutableStateOf(p.name)
    var address by mutableStateOf(p.address)
    var notes by mutableStateOf(p.notes)
    var mapsUrl by mutableStateOf(p.mapsUrl)
    var mapsName by mutableStateOf(p.mapsName)
    var website by mutableStateOf(p.website)
}

@Composable
fun PlaceForm(data: Data, page: Page.EditPlace, actions: Actions, save: (List<Any>) -> Unit, delete: (Place) -> Unit, nav: Nav) {
    val p = page.place
    val d = page.draft ?: PlaceDraft(p).also { page.draft = it }
    // A Maps link shared while this page was open lands here.
    val latest = data.places.firstOrNull { it.id == p.id }
    LaunchedEffect(latest?.mapsUrl) { if (latest != null && latest.mapsUrl != p.mapsUrl) { d.mapsUrl = latest.mapsUrl; d.mapsName = latest.mapsName; d.address = latest.address } }
    val existing = data.places.any { it.id == p.id }
    val dishes = data.foods.filter { it.kind == Kind.RESTAURANT && !it.archived && it.place.trim().equals(p.name.trim(), true) }
    val visits = data.visits[p.name.trim().lowercase()] ?: 0
    val clash = d.name.isNotBlank() && data.place(d.name)?.let { it.id != p.id } == true
    fun built() = p.copy(name = d.name.trim(), address = d.address.trim(), notes = d.notes.trim(), mapsUrl = d.mapsUrl.trim(), mapsName = d.mapsName.trim(),
        website = Logos.domain(d.website))
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        FormTop(if (existing) "Place" else "New place", nav.close) {
            TextButton({ save(renamePlace(data, p.name, built())) }, Modifier.testTag("saveplace"), enabled = d.name.isNotBlank() && !clash) { Text("Save") }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                OutlinedTextField(d.name, { d.name = it }, Modifier.fillMaxWidth().testTag("placename"), label = { Text("Name") }, singleLine = true, isError = clash,
                    supportingText = { if (clash) Text("There's already a place called that") else if (existing && d.name.trim() != p.name.trim() && (visits > 0 || dishes.isNotEmpty()))
                        Text("Renames it in ${plural(visits, "meal")} and ${plural(dishes.size, "dish")}") })
                Text("Google Maps", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
                if (d.mapsUrl.isNotBlank()) {
                    Text("📍 " + d.mapsName.ifBlank { d.name }, fontWeight = FontWeight.SemiBold)
                    Row {
                        TextButton({ actions.openUrl(d.mapsUrl) }) { Text("Open in Maps") }
                        TextButton({ actions.findOnMaps(d.name.ifBlank { p.name }) }) { Text("Find again") }
                        TextButton({ d.mapsUrl = ""; d.mapsName = "" }) { Text("Unlink") }
                    }
                } else {
                    Text("Not linked. Find it on Maps, check it's the right one, then tap Share and pick Gutbuster.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button({
                        // save first, so the shared link has a place to land on
                        if (!existing && d.name.isNotBlank() && !clash) save(renamePlace(data, p.name, built()))
                        actions.findOnMaps(d.name.trim())
                    }, Modifier.fillMaxWidth().testTag("findplace"), enabled = d.name.isNotBlank()) { Text("Find on Google Maps") }
                }
                OutlinedTextField(d.address, { d.address = it }, Modifier.fillMaxWidth(), label = { Text("Address") })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(d.website, { d.website = it }, Modifier.weight(1f).testTag("website"), label = { Text("Website, for a chain's logo") },
                        placeholder = { Text("chainname.co.uk") }, singleLine = true)
                    Logo(Logos.domain(d.website), 32.dp, Modifier.padding(start = 8.dp))
                }
                OutlinedTextField(d.notes, { d.notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes") })
                if (visits > 0) Text(plural(visits, "meal") + " here", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                if (dishes.isNotEmpty()) Text("Dishes here", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            }
            items(dishes, key = { it.id }) { f ->
                Text(f.name + " ›", Modifier.fillMaxWidth().clickable { nav.open(Page.ViewFood(f.id)) }.padding(vertical = 8.dp))
            }
            item {
                if (existing && visits == 0 && dishes.isEmpty()) OutlinedButton({ delete(p) }, Modifier.fillMaxWidth().padding(top = 16.dp)) { Text("Delete") }
            }
        }
    }
}

/** A place shared from Google Maps: pick which of your places it is, or make it a new one. */
@Composable
fun LinkPlaceForm(data: Data, page: Page.LinkPlace, waiting: String?, save: (List<Any>) -> Unit, nav: Nav) {
    val s = page.shared
    var q by remember { mutableStateOf("") }
    fun link(name: String) {
        val p = data.place(name) ?: Place(name = name.trim())
        save(listOf(p.copy(mapsUrl = s.url, mapsName = s.name, address = s.address.ifBlank { p.address })))
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        FormTop("Link to Google Maps", nav.close)
        LazyColumn(Modifier.weight(1f).testTag("linkplace"), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text("📍 " + s.name.ifBlank { "A place on Maps" }, fontWeight = FontWeight.SemiBold)
                        if (s.address.isNotBlank()) Text(s.address, style = MaterialTheme.typography.bodySmall)
                        Text(s.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!waiting.isNullOrBlank()) Button({ link(waiting) }, Modifier.fillMaxWidth().testTag("linkwaiting")) { Text("This is $waiting") }
                if (s.name.isNotBlank() && data.place(s.name) == null) OutlinedButton({ link(s.name) }, Modifier.fillMaxWidth()) { Text("＋ New place \"${s.name}\"") }
                OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Or one of your places") }, singleLine = true)
            }
            val words = Search.words(q)
            items(data.placeNames.filter { n -> words.all { Search.norm(n).contains(it) } }.take(30), key = { it }) { n ->
                val p = data.place(n)
                Row(Modifier.fillMaxWidth().clickable { link(n) }.padding(vertical = 10.dp)) {
                    Text(n, Modifier.weight(1f))
                    if (p?.linked == true) Text("already linked", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
            }
        }
    }
}

fun plural(n: Int, one: String) = "$n " + if (n == 1) one else if (one.endsWith("sh")) one + "es" else one + "s"
