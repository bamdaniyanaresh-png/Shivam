package com.shivam.ai.web

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.shivam.ai.data.Retriever
import com.shivam.ai.data.SearchDao
import com.shivam.ai.data.SearchEntity
import com.shivam.ai.data.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

data class SearchResult(val title: String, val url: String, val snippet: String)
class PageResult(val url: String, val retrievedAt: Long, val text: String)
class WebException(msg: String) : Exception(msg)

/** Plain text extraction + passage ranking (pure functions, unit-tested). */
object HtmlText {
    fun toText(html: String): String {
        var s = html
        s = Regex("(?is)<(script|style|noscript|svg|head)[^>]*>.*?</\\1>").replace(s, " ")
        s = Regex("(?is)<!--.*?-->").replace(s, " ")
        s = Regex("(?i)<br\\s*/?>|</(p|div|li|h[1-6]|tr|pre|section|article)>").replace(s, "\n")
        s = Regex("<[^>]+>").replace(s, " ")
        s = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&#39;", "'").replace("&amp;", "&")
        s = s.lines().joinToString("\n") { it.replace(Regex("[ \\t]+"), " ").trim() }
        return s.replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    fun passages(text: String, query: String?, k: Int = 4, maxLen: Int = 900): List<String> {
        if (text.isBlank()) return emptyList()
        val paras = text.split(Regex("\\n{2,}")).map { it.trim() }.filter { it.length > 40 }
            .flatMap { if (it.length > maxLen) it.chunked(maxLen) else listOf(it) }
        val toks = if (query == null) emptyList() else Retriever.tokens(query)
        if (toks.isEmpty()) return paras.take(k)
        val scored = paras.mapIndexed { i, p -> Triple(i, p, toks.sumOf { t -> Regex(Regex.escape(t), RegexOption.IGNORE_CASE).findAll(p).count() }) }
        return scored.filter { it.third > 0 }.sortedByDescending { it.third }.take(k).sortedBy { it.first }.map { it.second }
    }
}

object RobotsRules {
    /** Returns true if [path] may be fetched for [agent] under the given robots.txt body. Longest match wins; Allow wins ties. */
    fun allowed(robots: String, agent: String, path: String): Boolean {
        val groups = mutableListOf<Pair<List<String>, MutableList<Pair<Boolean, String>>>>()
        var agents = mutableListOf<String>(); var rules = mutableListOf<Pair<Boolean, String>>(); var inRules = false
        for (raw in robots.lines()) {
            val line = raw.substringBefore('#').trim(); if (line.isEmpty() || !line.contains(':')) continue
            val key = line.substringBefore(':').trim().lowercase(); val v = line.substringAfter(':').trim()
            when (key) {
                "user-agent" -> { if (inRules) { groups += agents to rules; agents = mutableListOf(); rules = mutableListOf(); inRules = false }; agents += v.lowercase() }
                "allow" -> { inRules = true; if (v.isNotEmpty()) rules += true to v }
                "disallow" -> { inRules = true; if (v.isNotEmpty()) rules += false to v }
            }
        }
        if (agents.isNotEmpty()) groups += agents to rules
        val a = agent.lowercase()
        val g = groups.firstOrNull { gr -> gr.first.any { it != "*" && a.contains(it) } } ?: groups.firstOrNull { "*" in it.first } ?: return true
        var best = -1; var allow = true
        for ((isAllow, pat) in g.second) {
            val p = pat.removeSuffix("$")
            if (path.startsWith(p) && p.length >= best) { if (p.length > best || isAllow) { allow = isAllow }; best = p.length }
        }
        return allow
    }
}

/**
 * Search through a provider YOU configure (Brave Search API or a SearXNG instance with JSON enabled) and fetch pages with
 * SSRF protection (public hosts only, https only, port 443, limited redirects), robots.txt checks and size limits.
 */
class WebResearch(private val settings: Settings, private val history: SearchDao) {
    private val gson = Gson()
    private val mutex = Mutex()
    private var lastCall = 0L
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    fun ready(): String? = when {
        !settings.webEnabled -> "Web research is OFF (enable it in Settings)"
        settings.searchProvider == "brave" && !settings.searchKeyConfigured -> "Set the Brave Search API key in Settings"
        settings.searchProvider == "searxng" && settings.searchBaseUrl.isBlank() -> "Set the SearXNG base URL in Settings"
        else -> null
    }

    suspend fun search(project: String, query: String): List<SearchResult> = withContext(Dispatchers.IO) {
        ready()?.let { throw WebException(it) }
        require(query.isNotBlank() && query.length <= 300) { "Query must be 1-300 characters" }
        mutex.withLock {
            val wait = 1000 - (System.currentTimeMillis() - lastCall); if (wait > 0) delay(wait); lastCall = System.currentTimeMillis()
        }
        val raw = if (settings.searchProvider == "searxng") searx(query) else brave(query)
        val ranked = rank(raw)
        history.insert(SearchEntity(projectId = project, query = query, results = gson.toJson(ranked), createdAt = System.currentTimeMillis()))
        ranked
    }

    private fun get(url: HttpUrl, headers: Map<String, String>): String {
        val b = Request.Builder().url(url); headers.forEach { (k, v) -> b.header(k, v) }
        return try {
            http.newCall(b.build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw WebException("Search provider HTTP ${r.code}" + if (r.code == 429) " (rate limited)" else if (r.code == 401 || r.code == 403) " (check key)" else "")
                body
            }
        } catch (e: IOException) { throw WebException("Search network error: ${e.javaClass.simpleName}") }
    }

    private fun brave(q: String): List<SearchResult> {
        val key = settings.searchKey() ?: throw WebException("Brave Search API key missing")
        val url = HttpUrl.Builder().scheme("https").host("api.search.brave.com").addPathSegments("res/v1/web/search")
            .addQueryParameter("q", q).addQueryParameter("count", "10").build()
        val json = JsonParser.parseString(get(url, mapOf("Accept" to "application/json", "X-Subscription-Token" to key))).asJsonObject
        return json.getAsJsonObject("web")?.getAsJsonArray("results")?.mapNotNull { e ->
            val o = e.asJsonObject; val u = o.get("url")?.asString ?: return@mapNotNull null
            SearchResult(HtmlText.toText(o.get("title")?.asString ?: u), u, HtmlText.toText(o.get("description")?.asString ?: "").take(300))
        } ?: emptyList()
    }

    private fun searx(q: String): List<SearchResult> {
        val base = settings.searchBaseUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: throw WebException("SearXNG URL invalid")
        if (!base.isHttps) throw WebException("SearXNG URL must be https")
        val url = base.newBuilder().addPathSegment("search").addQueryParameter("q", q).addQueryParameter("format", "json").build()
        val json = JsonParser.parseString(get(url, mapOf("Accept" to "application/json"))).asJsonObject
        return json.getAsJsonArray("results")?.mapNotNull { e ->
            val o = e.asJsonObject; val u = o.get("url")?.asString ?: return@mapNotNull null
            SearchResult(o.get("title")?.asString ?: u, u, (o.get("content")?.asString ?: "").take(300))
        } ?: emptyList()
    }

    companion object {
        private val TOP = listOf("learn.microsoft.com", "developer.android.com", "kotlinlang.org", "developer.mozilla.org", "docs.python.org", "docs.gradle.org")
        private val GOOD = listOf("github.com", "wiki.bedrock.dev", "readthedocs.io", "docs.", "stackoverflow.com")

        fun normalize(u: String): String {
            val h = u.toHttpUrlOrNull() ?: return u.trim()
            val b = h.newBuilder().fragment(null)
            h.queryParameterNames.filter { it.startsWith("utm_") || it == "fbclid" || it == "gclid" }.forEach { b.removeAllQueryParameters(it) }
            return b.build().toString().trimEnd('/').lowercase()
        }

        /** Deduplicate by normalized URL, then prefer official docs / repositories / release notes (stable order otherwise). */
        fun rank(results: List<SearchResult>): List<SearchResult> {
            val seen = HashSet<String>()
            val uniq = results.filter { seen.add(normalize(it.url)) }
            fun score(r: SearchResult): Int { val h = r.url.toHttpUrlOrNull()?.host ?: return 0
                return when { TOP.any { h == it || h.endsWith(".$it") } -> 3; GOOD.any { h.contains(it) } -> 2; else -> 0 } }
            return uniq.withIndex().sortedWith(compareByDescending<IndexedValue<SearchResult>> { score(it.value) }.thenBy { it.index }).map { it.value }
        }

        fun isPublicAddress(a: InetAddress): Boolean {
            if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return false
            val b = a.address
            if (b.size == 4 && (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 64) return false   // CGNAT 100.64/10
            if (b.size == 16 && (b[0].toInt() and 0xFE) == 0xFC) return false                                   // IPv6 unique-local
            return true
        }
    }

    private fun checkHost(host: String) {
        val addrs = try { InetAddress.getAllByName(host) } catch (e: IOException) { throw WebException("Cannot resolve $host") }
        if (addrs.isEmpty() || addrs.any { !isPublicAddress(it) }) throw WebException("Blocked: $host is not a public internet host")
    }

    private fun robotsAllowed(url: HttpUrl): Boolean {
        val robots = url.newBuilder().encodedPath("/robots.txt").query(null).fragment(null).build()
        return try {
            checkHost(robots.host)
            http.newCall(Request.Builder().url(robots).header("User-Agent", UA).build()).execute().use { r ->
                when {
                    r.code in 500..599 -> false
                    !r.isSuccessful -> true
                    else -> RobotsRules.allowed(r.body?.string().orEmpty().take(200_000), "shivambot", url.encodedPath)
                }
            }
        } catch (e: WebException) { throw e } catch (e: IOException) { true }
    }

    suspend fun fetch(rawUrl: String): PageResult = withContext(Dispatchers.IO) {
        ready()?.let { throw WebException(it) }
        var url = rawUrl.trim().toHttpUrlOrNull() ?: throw WebException("Invalid URL")
        repeat(4) { hop ->
            if (!url.isHttps) throw WebException("Only https URLs can be fetched")
            if (url.port != 443) throw WebException("Only the default https port is allowed")
            checkHost(url.host)
            if (!robotsAllowed(url)) throw WebException("robots.txt disallows fetching this page")
            val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "text/html,text/plain,application/json;q=0.8").build()
            try {
                http.newCall(req).execute().use { r ->
                    if (r.code in 300..399) {
                        val loc = r.header("Location") ?: throw WebException("Redirect without Location")
                        url = url.resolve(loc) ?: throw WebException("Bad redirect target")
                        if (hop == 3) throw WebException("Too many redirects")
                        return@use
                    }
                    if (!r.isSuccessful) throw WebException("HTTP ${r.code}")
                    val ct = r.header("Content-Type")?.lowercase().orEmpty()
                    if (!(ct.startsWith("text/") || ct.contains("json") || ct.contains("xhtml"))) throw WebException("Unsupported content type: ${ct.take(40)}")
                    val body = r.body ?: throw WebException("Empty body")
                    val buf = java.io.ByteArrayOutputStream(); val tmp = ByteArray(16 * 1024); var total = 0
                    body.byteStream().use { ins -> while (total < MAX_BYTES) { val n = ins.read(tmp); if (n < 0) break; buf.write(tmp, 0, n); total += n } }
                    val html = String(buf.toByteArray(), body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
                    val text = if (ct.contains("html")) HtmlText.toText(html) else html
                    return@withContext PageResult(url.toString(), System.currentTimeMillis(), text.take(60_000))
                }
            } catch (e: IOException) { throw WebException("Fetch network error: ${e.javaClass.simpleName}") }
        }
        throw WebException("Could not fetch page")
    }

    private val UA = "ShivamBot/0.1 (personal research assistant; respects robots.txt)"
    private val MAX_BYTES = 1_500_000
}
