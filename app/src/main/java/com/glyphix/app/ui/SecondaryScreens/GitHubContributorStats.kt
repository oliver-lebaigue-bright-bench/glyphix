package com.glyphix.app.ui.SecondaryScreens

import android.content.Context
import com.glyphix.app.logic.update.ContributorRefreshPolicy
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Public default-branch GitHub counts; no token, account, or user information submitted. */
internal object GitHubContributorStats {
    private const val PREFS = "public_contributor_stats_v1"
    private const val MAX_BYTES = 512 * 1024
    private const val MAX_PAGES = 10
    data class Snapshot(val counts: Map<String, Int>, val fetchedAt: Long)

    private fun parse(text: String): Map<String, Int> {
        require(text.length <= MAX_BYTES)
        val array = JSONArray(text)
        require(array.length() <= 1000)
        val entries = linkedMapOf<String, Int>()
        for (i in 0 until array.length()) {
            val row = array.optJSONObject(i) ?: continue
            val login = row.optString("login", "")
            val raw = row.opt("contributions")
            val count = if (raw is Number) raw.toLong() else -1L
            if (ContributorRefreshPolicy.validLogin(login) && ContributorRefreshPolicy.validCount(count)) {
                val key = login.lowercase(Locale.ROOT)
                entries[key] = maxOf(entries[key] ?: 0, count.toInt())
            }
        }
        return entries
    }

    @Synchronized
    fun refresh(context: Context): Snapshot? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        fun cached(): Snapshot? = runCatching {
            val time = prefs.getLong("fetched", 0)
            val entries = parse(prefs.getString("records", "[]") ?: "[]")
            if (time > 0 && entries.isNotEmpty()) Snapshot(entries, time) else null
        }.getOrNull()
        if (!ContributorRefreshPolicy.due(now, prefs.getLong("attempt", 0))) return cached()
        prefs.edit().putLong("attempt", now).apply()
        return runCatching {
            val all = linkedMapOf<String, Int>()
            for (page in 1..MAX_PAGES) {
                val url = URL("https://api.github.com/repos/oliver-lebaigue-bright-bench/glyphix/contributors?per_page=100&page=$page")
                val conn = url.openConnection() as HttpURLConnection
                try {
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 5000; conn.readTimeout = 5000
                    conn.setRequestProperty("Accept", "application/vnd.github+json")
                    conn.setRequestProperty("User-Agent", "Glyphix-About")
                    require(conn.responseCode == 200)
                    val body = conn.inputStream.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(4096)
                        while (true) {
                            val got = input.read(buffer)
                            if (got < 0) break
                            require(output.size() + got <= MAX_BYTES)
                            output.write(buffer, 0, got)
                        }
                        output.toString("UTF-8")
                    }
                    parse(body).forEach { (name, count) -> all[name] = maxOf(all[name] ?: 0, count) }
                    val more = JSONArray(body).length() == 100
                    if (!more) break
                    require(page < MAX_PAGES) // Never cache a truncated list as complete.
                } finally { conn.disconnect() }
            }
            require(all.isNotEmpty())
            val compact = JSONArray().apply { all.forEach { (name, count) -> put(JSONObject().put("login", name).put("contributions", count)) } }.toString()
            require(compact.length <= MAX_BYTES)
            val time = System.currentTimeMillis()
            prefs.edit().putString("records", compact).putLong("fetched", time).apply()
            Snapshot(all.toMap(), time)
        }.getOrElse { cached() }
    }
}
