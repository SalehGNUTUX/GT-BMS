// SPDX-License-Identifier: GPL-3.0-or-later
package com.gnutux.gtbms.desktop

import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Updates from the project's GitHub releases tagged desktop-vX.Y.Z (the phone's vX.Y.Z are not
 * for the computer). Every file is checked against the release's SHA256SUMS.txt before use.
 *  - AppImage: the new file is tried (`--version`) and then put in place of the running one, no
 *    root needed; the previous one is kept in ~/.cache/gt-bms/updates/previous.AppImage.
 *  - deb: installed through `pkexec apt-get install` (the system asks for the password).
 *  - rpm: the same through `pkexec dnf install` (or zypper on openSUSE).
 * Reports and settings live in the home folder and are not touched.
 */
object Updater {
    private const val REPO = "SalehGNUTUX/GT-BMS"
    private const val API = "https://api.github.com/repos/$REPO/releases?per_page=30"
    const val PAGE = "https://github.com/$REPO/releases"

    enum class Kind { APPIMAGE, DEB, RPM, OTHER }
    data class Asset(val name: String, val url: String, val size: Long)
    data class Release(val version: String, val tag: String, val notes: String, val page: String, val assets: List<Asset>)

    sealed class State {
        object Idle : State()
        object Checking : State()
        object UpToDate : State()
        data class Available(val r: Release) : State()
        data class Downloading(val r: Release, val pct: Int) : State()
        data class Installing(val r: Release) : State()
        /** Installed; restart to use it. */
        data class Done(val r: Release, val restart: List<String>) : State()
        data class Failed(val why: String, val r: Release? = null) : State()
    }

    val state = MutableStateFlow<State>(State.Idle)

    val current: String by lazy {
        runCatching { Monitor::class.java.getResource("/gtbms-desktop-version.txt")!!.readText().trim() }.getOrDefault("0")
    }

    /** How this copy was installed: the AppImage runtime sets APPIMAGE; the deb and the rpm both live in /opt. */
    val kind: Kind by lazy {
        when {
            !System.getenv("APPIMAGE").isNullOrBlank() -> Kind.APPIMAGE
            !System.getProperty("java.home").orEmpty().startsWith("/opt/gt-bms-desktop") -> Kind.OTHER
            File("/var/lib/dpkg/info/gt-bms-desktop.list").exists() -> Kind.DEB
            run(listOf("rpm", "-q", "gt-bms-desktop"), 20).first -> Kind.RPM
            else -> Kind.DEB
        }
    }

    private val dir get() = File(System.getProperty("user.home"), ".cache/gt-bms/updates").apply { mkdirs() }

    // ── Versions ─────────────────────────────────────────────────────────────

    private val RE = Regex("""(\d+)\.(\d+)(?:\.(\d+))?(?:-([0-9A-Za-z.-]+))?""")

    /** a > b, with 1.2.0-beta.1 < 1.2.0. */
    fun newer(a: String, b: String): Boolean {
        val x = RE.find(a) ?: return false; val y = RE.find(b) ?: return false
        for (i in 1..3) {
            val c = x.groupValues[i].ifEmpty { "0" }.toInt().compareTo(y.groupValues[i].ifEmpty { "0" }.toInt())
            if (c != 0) return c > 0
        }
        val pa = x.groupValues[4].split('.').filter { it.isNotEmpty() }
        val pb = y.groupValues[4].split('.').filter { it.isNotEmpty() }
        if (pa.isEmpty() || pb.isEmpty()) return pa.isEmpty() && pb.isNotEmpty()
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val p = pa.getOrNull(i) ?: return false; val q = pb.getOrNull(i) ?: return true
            val c = p.toIntOrNull()?.let { n -> q.toIntOrNull()?.let { n.compareTo(it) } ?: -1 } ?: if (q.toIntOrNull() != null) 1 else p.compareTo(q)
            if (c != 0) return c > 0
        }
        return false
    }

    /** The newest stable computer release, from the API's JSON. Pure, for the tests. */
    fun pick(json: String): Release? {
        val a = JSONArray(json)
        return (0 until a.length()).map { a.getJSONObject(it) }
            .filter { it.optString("tag_name").startsWith("desktop-v") && !it.optBoolean("draft") && !it.optBoolean("prerelease") }
            .map { o ->
                val assets = o.optJSONArray("assets") ?: JSONArray()
                Release(o.optString("tag_name").removePrefix("desktop-v"), o.optString("tag_name"), o.optString("body"), o.optString("html_url"),
                    (0 until assets.length()).map { assets.getJSONObject(it) }.map { Asset(it.optString("name"), it.optString("browser_download_url"), it.optLong("size")) })
            }
            .reduceOrNull { best, r -> if (newer(r.version, best.version)) r else best }
    }

    // ── Steps ────────────────────────────────────────────────────────────────

    fun check() {
        if (state.value is State.Checking || state.value is State.Downloading || state.value is State.Installing) return
        state.value = State.Checking
        state.value = runCatching {
            val r = pick(get(API, "application/vnd.github+json")) ?: return@runCatching State.UpToDate
            if (newer(r.version, current)) State.Available(r) else State.UpToDate
        }.getOrElse { State.Failed(it.message ?: it.toString()) }
    }

    /** Checks at most once a day, quietly; true when a newer version is there. */
    fun dailyCheck(settings: Settings): Boolean {
        val now = System.currentTimeMillis()
        if (!settings.updateCheck || now - settings.lastUpdateCheck < 86_400_000L) return false
        settings.lastUpdateCheck = now
        check()
        return state.value is State.Available
    }

    fun install(r: Release) {
        val wanted = when (kind) {
            Kind.APPIMAGE -> r.assets.firstOrNull { it.name.endsWith(".AppImage") }
            Kind.DEB -> r.assets.firstOrNull { it.name.endsWith(".deb") }
            Kind.RPM -> r.assets.firstOrNull { it.name.endsWith(".rpm") }
            Kind.OTHER -> null
        } ?: run { state.value = State.Failed(Tr["updManual"], r); return }
        val sums = r.assets.firstOrNull { it.name == "SHA256SUMS.txt" }
            ?: run { state.value = State.Failed(Tr["updNoSums"], r); return }
        try {
            val expected = get(sums.url, "text/plain").lines().map { it.trim().split(Regex("\\s+")) }
                .firstOrNull { it.size == 2 && it[1].removePrefix("*") == wanted.name }?.get(0)?.lowercase()
                ?: throw IllegalStateException(Tr["updNoSums"])
            val file = File(dir, wanted.name)
            download(wanted, file) { state.value = State.Downloading(r, it) }
            if (sha256(file) != expected) { file.delete(); throw IllegalStateException(Tr["updBadSum"]) }
            state.value = State.Installing(r)
            state.value = when (kind) {
                Kind.APPIMAGE -> replaceAppImage(r, file)
                Kind.RPM -> installRpm(r, file)
                else -> installDeb(r, file)
            }
        } catch (e: Exception) {
            state.value = State.Failed(e.message ?: e.toString(), r)
        }
    }

    private fun replaceAppImage(r: Release, file: File): State {
        file.setExecutable(true)
        // Try it first: a file that does not start is never put in place
        val out = run(listOf(file.absolutePath, "--version"), 90)
        if (!out.first || !out.second.contains(r.version))
            return State.Failed(Tr["updNoStart"] + (out.second.lines().lastOrNull { it.isNotBlank() }?.let { "\n" + it.take(300) } ?: ""), r)
        val target = File(System.getenv("APPIMAGE"))
        Files.copy(target.toPath(), File(dir, "previous.AppImage").toPath(), StandardCopyOption.REPLACE_EXISTING)
        // Same folder, then a rename: the running copy is never half written
        val tmp = File(target.parentFile, "." + target.name + ".new")
        try {
            Files.copy(file.toPath(), tmp.toPath(), StandardCopyOption.REPLACE_EXISTING)
            tmp.setExecutable(true)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            tmp.delete()
            return State.Failed(String.format(java.util.Locale.US, Tr["updNoWrite"], target.parent), r)
        }
        file.delete()
        return State.Done(r, listOf(target.absolutePath))
    }

    private fun installDeb(r: Release, file: File): State =
        systemInstall(r, file, listOf("apt-get", "install", "-y", file.absolutePath), Tr["updDebHand"])

    /** dnf (Fedora, RHEL…) or zypper (openSUSE); the rpm is not signed, its SHA-256 was checked above. */
    private fun installRpm(r: Release, file: File): State {
        val hand = Tr["updRpmHand"]
        val cmd = when {
            File("/usr/bin/dnf").canExecute() -> listOf("dnf", "install", "-y", file.absolutePath)
            File("/usr/bin/zypper").canExecute() -> listOf("zypper", "--non-interactive", "install", "--allow-unsigned-rpm", file.absolutePath)
            else -> return State.Failed(String.format(java.util.Locale.US, hand, file.absolutePath), r)
        }
        return systemInstall(r, file, cmd, hand)
    }

    private fun systemInstall(r: Release, file: File, cmd: List<String>, hand: String): State {
        val pk = listOf("/usr/bin/pkexec", "/bin/pkexec").firstOrNull { File(it).canExecute() }
            ?: return State.Failed(String.format(java.util.Locale.US, hand, file.absolutePath), r)
        val p = ProcessBuilder(listOf(pk) + cmd).redirectErrorStream(true).start()
        val log = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(15, TimeUnit.MINUTES) || p.exitValue() != 0)
            return State.Failed(String.format(java.util.Locale.US, hand, file.absolutePath) +
                (log.lines().lastOrNull { it.isNotBlank() }?.let { "\n$it" } ?: ""), r)
        file.delete()
        return State.Done(r, listOf("/opt/gt-bms-desktop/bin/gt-bms-desktop"))
    }

    /**
     * A clean process for another copy of the program: the jpackage launcher marks its children
     * with _JPACKAGE_LAUNCHER (they then skip their own setup and do not start the app), and the
     * AppImage runtime with APPIMAGE/APPDIR (they would point at this copy).
     */
    private fun fresh(cmd: List<String>) = ProcessBuilder(cmd).apply {
        environment().keys.removeAll { it.startsWith("_JPACKAGE") || it in setOf("APPIMAGE", "APPDIR", "OWD", "ARGV0", "APPIMAGE_UUID") }
    }

    /** Starts the new version and closes this one. */
    fun restart(cmd: List<String>, close: () -> Unit) {
        runCatching { fresh(cmd).inheritIO().start() }.onSuccess { close() }
            .onFailure { state.value = State.Failed(it.message ?: it.toString()) }
    }

    fun openPage(url: String = PAGE) { runCatching { ProcessBuilder("xdg-open", url).start() } }

    // ── Network and files ────────────────────────────────────────────────────

    private fun open(url: String, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000; readTimeout = 60_000; instanceFollowRedirects = true
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "GT-BMS-desktop/$current")
        }

    private fun get(url: String, accept: String): String {
        val c = open(url, accept)
        try {
            if (c.responseCode == 403 && c.getHeaderField("x-ratelimit-remaining") == "0") error(Tr["updRate"])
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun download(a: Asset, to: File, progress: (Int) -> Unit) {
        val c = open(a.url, "application/octet-stream")
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: a.size
            val part = File(to.parentFile, to.name + ".part")
            c.inputStream.use { inp -> part.outputStream().use { out ->
                val buf = ByteArray(64 * 1024); var done = 0L; var last = -1
                while (true) {
                    val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    if (total > 0) ((done * 100) / total).toInt().let { if (it != last) { last = it; progress(it) } }
                }
            } }
            Files.move(part.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { c.disconnect() }
    }

    fun sha256(f: File): String = MessageDigest.getInstance("SHA-256").let { md ->
        f.inputStream().use { s -> val b = ByteArray(64 * 1024); while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) } }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    /** (finished with 0, output). */
    private fun run(cmd: List<String>, seconds: Long): Pair<Boolean, String> = runCatching {
        val p = fresh(cmd).redirectErrorStream(true).start()
        val out = StringBuilder()
        val t = Thread { runCatching { p.inputStream.bufferedReader().forEachLine { out.appendLine(it) } } }.apply { isDaemon = true; start() }
        if (!p.waitFor(seconds, TimeUnit.SECONDS)) { p.destroyForcibly(); return false to "timeout" }
        t.join(2000)
        (p.exitValue() == 0) to (out.toString() + "exit ${p.exitValue()}")
    }.getOrElse { false to (it.message ?: it.toString()) }
}
