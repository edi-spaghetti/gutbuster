package app.gutbuster

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Automatic copies in the app's private storage. They survive updates, but not uninstalling. */
object Backups {
    private const val DAY = 86_400_000L
    private fun prefs(c: Context) = c.getSharedPreferences("safekeeping", Context.MODE_PRIVATE)
    private fun dir(c: Context) = File(c.filesDir, "backups")
    fun images(c: Context) = File(c.filesDir, "images")

    fun list(c: Context): List<File> = dir(c).listFiles { f -> f.name.endsWith(".json") }?.sortedByDescending { it.lastModified() } ?: emptyList()
    fun lastError(c: Context): String = prefs(c).getString("error", "") ?: ""

    /** Runs before the database is opened, so an update is backed up before new code can change anything. */
    fun beforeOpen(c: Context) {
        @Suppress("DEPRECATION") val cur = c.packageManager.getPackageInfo(c.packageName, 0).versionCode
        if (prefs(c).getInt("version", 0) == cur) return
        val ok = !c.getDatabasePath(LocalRepository.DB).exists() || save(c, "before-v$cur")
        if (ok) prefs(c).edit().putInt("version", cur).commit()
    }

    /** Copies the stored records as they are, without interpreting them, plus the step pictures. */
    @Synchronized fun save(c: Context, label: String): Boolean = try {
        val out = JSONObject().put("format", Json.FORMAT).put("version", 1)
        Json.KEYS.values.forEach { out.put(it, JSONArray()) }
        val foods = mutableListOf<Food>()
        SQLiteDatabase.openDatabase(c.getDatabasePath(LocalRepository.DB).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("SELECT kind, json FROM records WHERE deleted=0", null).use {
                while (it.moveToNext()) {
                    val kind = it.getString(0); val j = JSONObject(it.getString(1))
                    Json.KEYS[kind]?.let { k -> out.getJSONArray(k).put(j) }
                    if (kind == "food") runCatching { foods += Json.food(j) }
                }
            }
        }
        out.put("images", Json.imagesJson(foods, images(c)))
        dir(c).mkdirs()
        val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss-SSS", java.util.Locale.UK).format(java.util.Date())
        val tmp = File(dir(c), "tmp")
        tmp.writeText(out.toString())
        check(tmp.renameTo(File(dir(c), "$label-$stamp.json"))) { "could not store the file" }
        prune(c)
        prefs(c).edit().remove("error").commit()
        true
    } catch (e: Exception) {
        prefs(c).edit().putString("error", e.message ?: e.javaClass.simpleName).commit()
        false
    }

    private fun prune(c: Context) {
        val (daily, other) = list(c).partition { it.name.startsWith("daily") }
        (daily.drop(7) + other.drop(6)).forEach { it.delete() }
    }

    /** The log changes every day, so keep a copy a day (the last 7). */
    fun daily(c: Context, d: Data, now: Long) {
        if (d.entries.isEmpty()) return
        val last = list(c).filter { it.name.startsWith("daily") }.maxOfOrNull { it.lastModified() } ?: 0
        if (last < now - DAY) save(c, "daily")
    }

    /** Replaces everything with [f]. The current data is backed up first; nothing changes if either step fails. */
    fun restore(c: Context, repo: Repository, f: File) {
        val p = Json.parseBackup(f.readText())
        check(save(c, "before-restore")) { "Could not back up the current data first" }
        Json.saveImages(p.images, images(c))
        repo.replaceAll(p.items)
    }
}
