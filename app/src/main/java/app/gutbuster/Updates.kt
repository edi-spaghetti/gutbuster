package app.gutbuster

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A published version: latest.json next to the APK on robobutler (tools/publish_update.sh writes both). */
data class Release(val versionCode: Int, val versionName: String, val apk: String, val sha256: String, val notes: String = "")

/** Updates come from the home server over Tailscale (URL from local.properties at build time); nothing else is sent or fetched.
 *  Unreachable = no update offered. */
object Updates {
    val BASE: String = BuildConfig.UPDATE_URL

    fun parse(text: String): Release = JSONObject(text).let {
        Release(it.getInt("versionCode"), it.getString("versionName"), it.getString("apk"), it.getString("sha256").lowercase(), it.optString("notes"))
    }

    @Suppress("DEPRECATION")
    fun current(c: Context): Int = c.packageManager.getPackageInfo(c.packageName, 0).versionCode

    fun versionName(c: Context): String = c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "?"

    /** The published release if it is newer than this app, else null. Network: call off the main thread. */
    fun check(c: Context): Release? = if (BASE.isBlank()) null else parse(get(BASE + "latest.json").toString(Charsets.UTF_8)).takeIf { it.versionCode > current(c) }

    private fun get(url: String): ByteArray = (URL(url).openConnection() as HttpURLConnection).run {
        connectTimeout = 6000; readTimeout = 60000; useCaches = false
        try { check(responseCode == 200) { "robobutler said $responseCode" }; inputStream.use { it.readBytes() } } finally { disconnect() }
    }

    fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Android must let this app install apps once (Settings > Install unknown apps). */
    fun allowed(c: Context) = c.packageManager.canRequestPackageInstalls()

    fun openAllowSetting(c: Context) = c.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /** Downloads, checks the checksum, and hands the APK to Android's installer. The app closes when it is replaced.
     *  Network: call off the main thread. The data is backed up by Backups.beforeOpen when the new version first opens. */
    fun install(c: Context, r: Release) {
        val bytes = get(BASE + r.apk)
        check(sha256(bytes) == r.sha256) { "the download was damaged, try again" }
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("gutbuster.apk", 0, bytes.size.toLong()).use { out -> out.write(bytes); s.fsync(out) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val done = PendingIntent.getBroadcast(c, id, Intent(c, UpdateReceiver::class.java).setPackage(c.packageName), flags)
            s.commit(done.intentSender)
        }
    }
}

/** Android reports back here: ask the user to confirm when it needs to, or say why it failed. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val confirm = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else i.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> Toast.makeText(c, "Update failed: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown"), Toast.LENGTH_LONG).show()
        }
    }
}

/** What the screens show about updates. [check] and [install] do the network work; tests leave them as no-ops. */
class UpdateUi(
    val version: String = "",
    private val check: suspend () -> Release? = { null },
    private val install: suspend (Release) -> Unit = {},
    private val allowed: () -> Boolean = { true },
    private val allow: () -> Unit = {},
) {
    var release by mutableStateOf<Release?>(null)
    var status by mutableStateOf("")
    var busy by mutableStateOf(false)

    suspend fun refresh(quiet: Boolean) {
        if (busy) return
        busy = true
        if (!quiet) status = "Checking…"
        try {
            release = check()
            status = if (release == null) "Up to date: $version is the newest version" else ""
        } catch (e: Exception) {
            status = if (quiet) "" else "Could not reach robobutler (is Tailscale on?)"
        } finally { busy = false }
    }

    suspend fun update(r: Release) {
        if (busy) return
        if (!allowed()) { status = "Allow Gutbuster to install updates, then come back and tap Update again"; allow(); return }
        busy = true
        status = "Downloading v${r.versionName}…"
        try { install(r); status = "Installing: the app will close, then open it again" }
        catch (e: Exception) { status = "Update failed: ${e.message}" }
        finally { busy = false }
    }

    companion object {
        fun real(c: Context) = UpdateUi(
            Updates.versionName(c),
            check = { withContext(Dispatchers.IO) { Updates.check(c) } },
            install = { r -> withContext(Dispatchers.IO) { Updates.install(c, r) } },
            allowed = { Updates.allowed(c) },
            allow = { Updates.openAllowSetting(c) },
        )
    }
}

/** A bar over the tabs when a newer version is published. */
@Composable
fun UpdateBar(u: UpdateUi) {
    val r = u.release ?: return
    val scope = rememberCoroutineScope()
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().testTag("updatebar")) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Gutbuster ${r.versionName} is ready", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                TextButton({ u.release = null }) { Text("Later") }
                Button({ scope.launch { u.update(r) } }, enabled = !u.busy) { Text("Update") }
            }
            if (r.notes.isNotBlank()) Text(r.notes, style = MaterialTheme.typography.bodySmall)
            if (u.status.isNotBlank()) Text(u.status, style = MaterialTheme.typography.bodySmall, color = Amber)
        }
    }
}

/** The More screen's "App" section. */
@Composable
fun UpdateSection(u: UpdateUi) {
    val scope = rememberCoroutineScope()
    Text("App", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Version ${u.version}", Modifier.weight(1f))
        OutlinedButton({ scope.launch { u.refresh(quiet = false) } }, enabled = !u.busy) { Text("Check for updates") }
    }
    u.release?.let { r -> Button({ scope.launch { u.update(r) } }, Modifier.fillMaxWidth(), enabled = !u.busy) { Text("Update to ${r.versionName}") } }
    if (u.status.isNotBlank()) Text(u.status, style = MaterialTheme.typography.bodySmall)
    Text("Updates come from robobutler, so Tailscale needs to be on. Your data stays on the phone and is backed up before a new version opens.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
