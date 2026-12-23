package app.gutbuster

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** The app talks only to this, so a synced implementation can replace the local one later. */
interface Repository {
    val data: StateFlow<Data>
    fun put(items: List<Any>)
    fun delete(item: Any)
    fun replaceAll(items: List<Any>)
}

/**
 * Local SQLite, one row per record holding its JSON. Each record has an id, update time and tombstone,
 * which merging between devices would need. New fields go into the JSON with defaults, so no schema migrations.
 */
class LocalRepository private constructor(ctx: Context) : SQLiteOpenHelper(ctx, DB, null, 1), Repository {
    private val flow = MutableStateFlow(Data())
    override val data: StateFlow<Data> get() = flow

    init { flow.value = load() }

    override fun onCreate(db: SQLiteDatabase) =
        db.execSQL("CREATE TABLE records(id TEXT PRIMARY KEY, kind TEXT NOT NULL, json TEXT NOT NULL, updated INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0)")
    override fun onUpgrade(db: SQLiteDatabase, a: Int, b: Int) = Unit

    @Synchronized override fun put(items: List<Any>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            items.forEach { write(db, it, 0) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        flow.value = load()
    }

    @Synchronized override fun delete(item: Any) { write(writableDatabase, item, 1); flow.value = load() }

    @Synchronized override fun replaceAll(items: List<Any>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("UPDATE records SET deleted=1, updated=" + System.currentTimeMillis())
            items.forEach { write(db, it, 0) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        flow.value = load()
    }

    private fun write(db: SQLiteDatabase, item: Any, deleted: Int) {
        val (kind, j) = Json.encode(item)
        val v = ContentValues()
        v.put("id", j.getString("id")); v.put("kind", kind); v.put("json", j.toString())
        v.put("updated", System.currentTimeMillis()); v.put("deleted", deleted)
        check(db.insertWithOnConflict("records", null, v, SQLiteDatabase.CONFLICT_REPLACE) >= 0) { "Could not save" }
    }

    private fun load(): Data {
        val rows = mutableListOf<Pair<String, JSONObject>>()
        readableDatabase.rawQuery("SELECT kind, json FROM records WHERE deleted=0", null).use {
            while (it.moveToNext()) rows += it.getString(0) to JSONObject(it.getString(1))
        }
        return Json.data(rows)
    }

    companion object {
        const val DB = "gutbuster.db"
        @Volatile private var inst: LocalRepository? = null
        fun get(ctx: Context) = inst ?: synchronized(this) { inst ?: ctx.applicationContext.let { Backups.beforeOpen(it); LocalRepository(it) }.also { inst = it } }
    }
}

object Json {
    const val FORMAT = "gutbuster-backup"
    /** kind stored in the database -> key in a backup file */
    val KEYS = linkedMapOf("profile" to "profile", "food" to "foods", "entry" to "entries", "weight" to "weights", "exercise" to "exercises", "daynote" to "dayNotes", "ratio" to "ratios", "place" to "places")

    private fun JSONObject.dbl(k: String) = if (!has(k) || isNull(k)) null else getDouble(k)
    private fun JSONObject.str(k: String) = if (!has(k) || isNull(k)) null else getString(k)
    private fun JSONObject.date(k: String) = str(k)?.let { LocalDate.parse(it) }
    private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    fun encode(x: Any): Pair<String, JSONObject> = when (x) {
        is Profile -> "profile" to JSONObject().put("id", x.id).putOpt("heightCm", x.heightCm).putOpt("birthDate", x.birthDate?.toString())
            .put("sex", x.sex).put("activityFactor", x.activityFactor).put("targetMode", x.targetMode).put("goalKcalPerDay", x.goalKcalPerDay)
        is Food -> "food" to JSONObject().put("id", x.id).put("name", x.name).putOpt("kcalPer100", x.kcalPer100).put("notes", x.notes)
            .put("kind", x.kind).put("recipe", x.made).put("items", items(x.items)).putOpt("finishedWeight", x.finishedWeight)
            .put("steps", JSONArray(x.steps.map { s -> JSONObject().put("text", s.text).put("items", JSONArray(s.items)).putOpt("image", s.image) }))
            .put("source", x.source).put("archived", x.archived).putOpt("makes", x.makes)
            .put("portions", JSONArray(x.portions.map { JSONObject().put("name", it.name).put("grams", it.grams) }))
            .put("variations", JSONArray(x.variations.map { v -> JSONObject().put("id", v.id).put("name", v.name).put("items", items(v.items)).putOpt("finishedWeight", v.finishedWeight) }))
            .put("place", x.place).putOpt("statedKcal", x.statedKcal).putOpt("previous", x.previous)
            .put("role", x.role).putOpt("ratio", x.ratio).put("brand", x.brand).put("barcode", x.barcode)
            .put("nutrients", JSONObject().apply { x.nutrients.forEach { (k, v) -> put(k, v) } })
        is Entry -> "entry" to JSONObject().put("id", x.id).put("date", x.date.toString()).put("name", x.name).put("label", x.label).put("place", x.place)
            .put("notes", x.notes).put("createdAt", x.createdAt).put("items", items(x.items))
        is Weight -> "weight" to JSONObject().put("id", x.id).put("date", x.date.toString()).put("kg", x.kg)
        is Exercise -> "exercise" to JSONObject().put("id", x.id).put("date", x.date.toString()).put("kind", x.kind).put("intensity", x.intensity)
            .putOpt("minutes", x.minutes).putOpt("kcal", x.kcal).putOpt("km", x.km).put("notes", x.notes)
        is Ratio -> "ratio" to JSONObject().put("id", x.id).put("name", x.name).put("notes", x.notes)
            .put("parts", JSONArray(x.parts.map { JSONObject().put("role", it.role).put("parts", it.parts) }))
        is Place -> "place" to JSONObject().put("id", x.id).put("name", x.name).put("address", x.address).put("mapsUrl", x.mapsUrl)
            .put("mapsName", x.mapsName).put("notes", x.notes).put("website", x.website)
        is DayNote -> "daynote" to JSONObject().put("id", x.id).put("date", x.date.toString()).put("text", x.text)
        else -> error("Unknown record")
    }

    private fun item(i: Item) = JSONObject().putOpt("foodId", i.foodId).put("name", i.name).put("grams", i.grams).put("gramsText", i.gramsText)
        .putOpt("kcal", i.kcal).putOpt("variation", i.variation).putOpt("role", i.role)
    private fun items(l: List<Item>) = JSONArray(l.map { item(it) })

    fun profile(j: JSONObject) = Profile(j.dbl("heightCm"), j.date("birthDate"), j.optString("sex", "male"), j.dbl("activityFactor") ?: 1.2,
        j.optString("targetMode", "adaptive"), j.optInt("goalKcalPerDay", 0))

    private fun items(a: JSONArray?) =
        a.objs().map { Item(it.str("foodId"), it.getString("name"), it.optDouble("grams", 0.0), it.optString("gramsText"), it.dbl("kcal"), it.str("variation"), it.str("role")) }

    fun food(j: JSONObject): Food {
        val items = items(j.optJSONArray("items"))
        // v0.1-0.2 files have only "recipe": true/false
        val kind = j.str("kind") ?: if ((if (j.has("recipe")) j.getBoolean("recipe") else items.isNotEmpty())) Kind.RECIPE else Kind.INGREDIENT
        return Food(j.getString("id"), j.getString("name"), j.dbl("kcalPer100"), j.optString("notes"), kind, items, j.dbl("finishedWeight"),
            j.optJSONArray("steps").objs().map { s ->
                val ix = s.optJSONArray("items"); Step(s.optString("text"), if (ix == null) emptyList() else (0 until ix.length()).map { ix.getInt(it) }, s.str("image"))
            },
            j.optString("source"), j.optBoolean("archived"), j.dbl("makes"),
            j.optJSONArray("portions").objs().map { Portion(it.getString("name"), it.getDouble("grams")) },
            j.optJSONArray("variations").objs().map { Variation(it.getString("id"), it.getString("name"), items(it.optJSONArray("items")), it.dbl("finishedWeight")) },
            j.optString("place"), j.dbl("statedKcal"), j.str("previous"), j.optString("role"), j.str("ratio"),
            j.optString("brand"), j.optString("barcode"),
            j.optJSONObject("nutrients")?.let { n -> n.keys().asSequence().associateWith { n.getDouble(it) } } ?: emptyMap())
    }

    /** v0.1-0.2 entries were either one food (foodId, grams, kcal) or a meal (items); both become a meal of items. */
    fun entry(j: JSONObject): Entry {
        val date = LocalDate.parse(j.getString("date"))
        var items = items(j.optJSONArray("items"))
        var name = j.optString("name")
        if (items.isEmpty() && !j.has("label")) {
            items = listOf(Item(j.str("foodId"), name, j.dbl("grams") ?: 0.0, j.optString("gramsText"), j.dbl("kcal")))
            name = ""
        }
        return Entry(j.getString("id"), date, items, name, j.optString("label"), j.optString("place"), j.optString("notes"), j.optLong("createdAt", 0))
    }

    fun weight(j: JSONObject) = Weight(j.getString("id"), LocalDate.parse(j.getString("date")), j.getDouble("kg"))
    fun exercise(j: JSONObject) = Exercise(j.getString("id"), LocalDate.parse(j.getString("date")), j.optString("kind", "walk"), j.optInt("intensity", 1),
        j.dbl("minutes"), j.dbl("kcal"), j.dbl("km"), j.optString("notes"))
    fun ratio(j: JSONObject) = Ratio(j.getString("id"), j.getString("name"),
        j.optJSONArray("parts").objs().map { RatioPart(it.getString("role"), it.getDouble("parts")) }, j.optString("notes"))
    fun place(j: JSONObject) = Place(j.getString("id"), j.getString("name"), j.optString("address"), j.optString("mapsUrl"),
        j.optString("mapsName"), j.optString("notes"), j.optString("website"))
    fun dayNote(j: JSONObject) = DayNote(j.getString("id"), LocalDate.parse(j.getString("date")), j.getString("text"))

    fun decode(kind: String, j: JSONObject): Any? = when (kind) {
        "profile" -> profile(j); "food" -> food(j); "entry" -> entry(j); "weight" -> weight(j)
        "exercise" -> exercise(j); "daynote" -> dayNote(j); "ratio" -> ratio(j); "place" -> place(j); else -> null
    }

    fun data(rows: List<Pair<String, JSONObject>>): Data {
        val all = rows.mapNotNull { (k, j) -> decode(k, j) }
        return Data(
            all.filterIsInstance<Profile>().firstOrNull(),
            all.filterIsInstance<Food>().sortedBy { it.name.lowercase() },
            all.filterIsInstance<Entry>().sortedWith(compareByDescending<Entry> { it.date }.thenByDescending { it.createdAt }),
            all.filterIsInstance<Weight>().sortedBy { it.date },
            all.filterIsInstance<Exercise>().sortedByDescending { it.date },
            all.filterIsInstance<DayNote>().sortedBy { it.date },
            all.filterIsInstance<Ratio>().sortedBy { it.name.lowercase() },
            all.filterIsInstance<Place>().sortedBy { it.name.lowercase() },
        )
    }

    fun backup(d: Data, images: File?): String {
        val o = JSONObject().put("format", FORMAT).put("version", 4)
        KEYS.values.forEach { o.put(it, JSONArray()) }
        val all: List<Any> = listOfNotNull(d.profile) + d.foods + d.entries + d.weights + d.exercises + d.dayNotes + d.ratios + d.places
        all.forEach { val (k, j) = encode(it); o.getJSONArray(KEYS.getValue(k)).put(j) }
        o.put("images", imagesJson(d.foods, images))
        return o.toString(1)
    }

    fun imagesJson(foods: List<Food>, dir: File?): JSONObject {
        val o = JSONObject()
        if (dir == null) return o
        foods.flatMap { f -> f.steps.mapNotNull { it.image } }.toSet().forEach { name ->
            val f = File(dir, name)
            if (f.isFile) o.put(name, Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
        }
        return o
    }

    class Parsed(val items: List<Any>, val images: Map<String, String>)

    fun parseBackup(text: String): Parsed {
        val j = JSONObject(text)
        require(j.optString("format") == FORMAT) { "Not a Gutbuster backup file" }
        val items = KEYS.flatMap { (kind, key) -> j.optJSONArray(key).objs().mapNotNull { decode(kind, it) } }
        val img = j.optJSONObject("images")
        val images = if (img == null) emptyMap() else img.keys().asSequence().associateWith { img.getString(it) }
        return Parsed(items, images)
    }

    fun id(x: Any) = encode(x).second.getString("id")

    /** Only records not already present, so importing the same file twice is safe. */
    fun newOnly(p: Parsed, existing: Data): List<Any> {
        val have = (listOfNotNull(existing.profile) + existing.foods + existing.entries + existing.weights + existing.exercises + existing.dayNotes + existing.ratios + existing.places).map { id(it) }.toSet()
        return p.items.filter { id(it) !in have }
    }

    fun saveImages(images: Map<String, String>, dir: File) {
        dir.mkdirs()
        images.forEach { (name, b64) ->
            require(name.matches(Regex("[A-Za-z0-9._-]+"))) { "Bad image name" }
            val f = File(dir, name)
            if (!f.exists()) f.writeBytes(Base64.decode(b64, Base64.DEFAULT))
        }
    }
}

object Csv {
    private fun q(s: String) = if (s.any { it in ",\"\n\r" }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    fun export(d: Data): String {
        val sb = StringBuilder("date,meal,label,place,what,grams,kcal,food,notes\r\n")
        d.entries.sortedWith(compareBy<Entry> { it.date }.thenBy { it.createdAt }).forEach { e ->
            e.items.forEach { i ->
                sb.append(listOf(e.date.toString(), e.name, e.label, e.place, i.name, if (i.grams != 0.0) num(i.grams, 1) else "", i.kcal?.let { num(it) } ?: "",
                    i.foodId?.let { d.foodById[it]?.name } ?: "estimate", e.notes).joinToString(",") { q(it) }).append("\r\n")
            }
        }
        return sb.toString()
    }
}
