package com.sahl.weather

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.Executors

/** Release metadata check for AliSherif1309/SahlWeather (zero-permission safe browser open). */
object Updater {
    private const val REPO = "AliSherif1309/SahlWeather"
    private const val ENDPOINT = "https://api.github.com/repos/$REPO/releases/latest"
    internal const val WEB_LATEST_URL = "https://github.com/$REPO/releases/latest"
    const val INTERVAL = 24L * 60 * 60 * 1000
    private val worker = Executors.newSingleThreadExecutor()

    data class Release(val tag: String, val apk: String, val page: String, val notes: String)
    internal data class HttpResponse(val code: Int, val body: String = "", val location: String? = null, val finalUrl: String? = null)

    fun compareVersions(left: String, right: String): Int? {
        fun parse(s: String): List<Int>? {
            if (!s.matches(Regex("[vV]?[0-9]+(?:\\.[0-9]+)*"))) return null
            return s.removePrefix("v").removePrefix("V").split('.').map { it.toIntOrNull() ?: return null }
        }
        val a = parse(left) ?: return null
        val b = parse(right) ?: return null
        for (i in 0 until maxOf(a.size, b.size)) {
            val c = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    fun validAsset(value: String): Boolean = try {
        val u = URI(value)
        u.scheme == "https" && u.host == "github.com" && u.port == -1 && u.userInfo == null &&
            u.query == null && u.fragment == null && u.rawPath.startsWith("/$REPO/releases/download/") &&
            !u.rawPath.contains('%') && !u.rawPath.contains('\\') && u.rawPath.split('/').none { it == "." || it == ".." }
    } catch (_: Exception) { false }

    fun parseRelease(json: String): Release {
        val o = JSONObject(json)
        val tag = o.getString("tag_name")
        require(compareVersions(tag, tag) != null && !o.optBoolean("draft") && !o.optBoolean("prerelease"))
        val assets = o.getJSONArray("assets")
        val expected = "SahlWeather-v${tag.removePrefix("v").removePrefix("V")}.apk"
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull {
            it.optString("name") == expected && it.optString("state", "uploaded") == "uploaded" && validAsset(it.optString("browser_download_url"))
        }?.getString("browser_download_url") ?: throw IOException("No signed release asset")
        val notes = o.optString("body").lineSequence().firstOrNull { it.isNotBlank() && !it.trim().startsWith("#") }?.trim()?.take(400) ?: ""
        return Release(tag, apk, "https://github.com/$REPO/releases/tag/$tag", notes)
    }

    fun due(now: Long, last: Long): Boolean = last <= 0 || now < last || now - last >= INTERVAL
    private fun prefs(c: Context) = c.getSharedPreferences("sahl_updates", Context.MODE_PRIVATE)
    fun automatic(c: Context) = prefs(c).getBoolean("automatic", true)
    fun setAutomatic(c: Context, value: Boolean) { prefs(c).edit().putBoolean("automatic", value).apply() }

    private fun parseTagFromReleaseUrl(url: String): String? {
        val marker = "/releases/tag/"
        val idx = url.indexOf(marker)
        if (idx < 0) return null
        val raw = url.substring(idx + marker.length)
            .substringBefore('?').substringBefore('#').substringBefore('/').trim()
        return raw.takeIf { it.isNotEmpty() && compareVersions(it, it) != null }
    }

    private fun fetch(): Release {
        val apiError: Throwable? = try {
            val c = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 8000; readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "SahlWeather-Android")
            }
            try {
                if (c.responseCode == 200) {
                    val body = c.inputStream.use { input ->
                        val out = ByteArrayOutputStream(); val b = ByteArray(8192)
                        while (true) {
                            val n = input.read(b)
                            if (n < 0) break
                            if (out.size() + n > 1024 * 1024) throw IOException("Response too large")
                            out.write(b, 0, n)
                        }
                        String(out.toByteArray(), Charsets.UTF_8)
                    }
                    return parseRelease(body)
                }
                IOException("Release check failed (HTTP ${c.responseCode})")
            } finally { c.disconnect() }
        } catch (e: Exception) { e }

        val web = (URL(WEB_LATEST_URL).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 8000; readTimeout = 8000
            setRequestProperty("User-Agent", "SahlWeather-Android")
        }
        return try {
            val loc = if (web.responseCode in 300..399) web.getHeaderField("Location") else web.url?.toString()
            val tag = loc?.let(::parseTagFromReleaseUrl)
                ?: throw apiError ?: IOException("Release check failed")
            val norm = tag.removePrefix("v").removePrefix("V")
            Release(tag, "https://github.com/$REPO/releases/download/$tag/SahlWeather-v$norm.apk", "https://github.com/$REPO/releases/tag/$tag", "")
        } finally { web.disconnect() }
    }

    fun check(activity: Activity, manual: Boolean, callback: (Result<Release?>) -> Unit) {
        val p = prefs(activity)
        val now = System.currentTimeMillis()
        if (!manual && (!automatic(activity) || !due(now, p.getLong("last", 0)))) return
        p.edit().putLong("last", now).apply()
        worker.execute {
            val result = runCatching {
                fetch().let { r -> if ((compareVersions(r.tag, BuildConfig.VERSION_NAME) ?: 0) > 0) r else null }
            }
            activity.runOnUiThread { if (!activity.isFinishing && !activity.isDestroyed) callback(result) }
        }
    }

    fun openPage(activity: Activity, release: Release) {
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.page))) }
    }
}
