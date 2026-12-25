package be.localbabymonitor

import android.content.*
import android.content.pm.ApplicationInfo
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import be.localbabymonitor.service.Monitor
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val LATEST = "https://api.github.com/repos/svennd/CryFi/releases/latest"
private const val DOWNLOADS = "https://github.com/svennd/CryFi/releases/download"

/** The versionCode of a stable release tag. Keep in step with releaseCode in app/build.gradle.kts. */
fun releaseCode(tag: String): Long? {
    val parts = Regex("v([0-9]{1,4})[.]([0-9]{1,3})[.]([0-9]{1,3})").matchEntire(tag) ?: return null
    val (major, minor, patch) = parts.destructured
    return major.toLong() * 1_000_000 + minor.toLong() * 1_000 + patch.toLong()
}

private fun connect(url: String) = (URL(url).openConnection() as HttpsURLConnection).apply {
    connectTimeout = 15000
    readTimeout = 15000
}

private fun Context.installed() = packageManager.getPackageInfo(packageName,0)

/** The tag of the latest release, or null when this version is current. */
private suspend fun Context.newerRelease(): String? = withContext(Dispatchers.IO) {
    val connection = connect(LATEST)
    try {
        val tag = JSONObject(connection.inputStream.bufferedReader().readText()).getString("tag_name")
        val code = releaseCode(tag) ?: throw IOException("Unexpected release tag")
        tag.takeIf { code > PackageInfoCompat.getLongVersionCode(installed()) }
    } finally { connection.disconnect() }
}

private suspend fun Context.download(tag: String, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
    val file = File(cacheDir,"updates/CryFi.apk")
    file.parentFile?.mkdirs()
    val connection = connect("$DOWNLOADS/$tag/CryFi-$tag.apk")
    try {
        val total = connection.contentLengthLong
        connection.inputStream.use { input -> file.outputStream().use { output ->
            val buffer = ByteArray(65536)
            var done = 0L
            while (true) {
                ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer,0,count)
                done += count
                if (total > 0) progress((done * 100 / total).toInt())
            }
        } }
        // Android itself rejects an update to this package that has another signing key.
        val apk = packageManager.getPackageArchiveInfo(file.path,0)
        if (apk?.packageName != packageName || PackageInfoCompat.getLongVersionCode(apk) != releaseCode(tag))
            throw IOException("Unexpected package")
        file
    } catch (e: Exception) {
        file.delete()
        throw e
    } finally { connection.disconnect() }
}

/** Android asks for permission to install unknown apps if needed, then for confirmation. */
private fun Context.install(file: File) {
    val uri = FileProvider.getUriForFile(this,"$packageName.updates",file)
    startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

/** Work stops when this row leaves the screen, so it never runs once monitoring starts. */
@Composable
fun UpdateRow() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val session by Monitor.state.collectAsState()
    val version = remember { context.installed().versionName.orEmpty() }
    val development = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    var tag by remember { mutableStateOf<String?>(null) }
    var file by remember { mutableStateOf<File?>(null) }
    var percent by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(R.string.update_version) }
    val label = when {
        file != null -> R.string.update_install
        tag != null -> R.string.update_download
        else -> R.string.update_check
    }
    val detail = when (message) {
        R.string.update_available -> stringResource(message,tag.orEmpty().removePrefix("v"))
        R.string.update_progress -> stringResource(message,percent)
        R.string.update_version, R.string.update_current -> stringResource(message,version)
        else -> stringResource(message)
    }
    MenuRow(label,Icons.Default.Refresh,detail) {
        if (working) return@MenuRow
        if (session.role != null) { message = R.string.update_busy; return@MenuRow }
        if (development) { message = R.string.update_development; return@MenuRow }
        working = true
        scope.launch {
            try {
                val release = tag
                if (release == null) {
                    message = R.string.update_checking
                    tag = context.newerRelease()
                    message = if (tag == null) R.string.update_current else R.string.update_available
                } else {
                    val apk = file?.takeIf { it.exists() } ?: run {
                        percent = 0
                        message = R.string.update_progress
                        context.download(release) { percent = it }
                    }
                    file = apk
                    message = R.string.update_available
                    // Android blocks this from the background. The row then stays on Install.
                    if (Monitor.state.value.role == null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                        context.install(apk)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = R.string.update_failed }
            finally { working = false }
        }
    }
}
