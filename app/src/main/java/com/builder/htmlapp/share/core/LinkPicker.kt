package com.builder.htmlapp.share.core

/**
 * One accessibility node flattened to plain values.
 * No Android types here on purpose: the picker has to run on the JVM in tests.
 */
data class CapturedNode(
    val text: String,
    val className: String = "",
    val viewId: String = "",
    val clickable: Boolean = false,
    val top: Int = 0
)

enum class LinkSource { FACEBOOK_POST, FACEBOOK_OTHER, GITHUB, GENERIC }

data class LinkCandidate(val url: String, val source: LinkSource, val score: Int, val nodeIndex: Int)

/**
 * Finds the post's link in a dump of the visible screen text.
 *
 * Facebook's app shows a post's own text in the accessibility tree but usually not its
 * permalink, so this is best effort: when nothing scores, the caller falls back to a
 * screenshot. Everything here is pure: same input, same answer, no Android, no clock.
 */
object LinkPicker {
    const val MIN_URL_LENGTH = 12

    private val urlRe = Regex("(?i)(?:https?://|www\\.)[^\\s\"'<>\\\\]{4,}")
    private const val TRAILING = ".,;:!?)]}>\"'\u060C\u061B\u00BB\u2026"

    private val tracking = setOf(
        "fbclid", "mibextid", "__tn__", "__cft__", "__xts__", "rdid", "paipv", "eav",
        "_rdr", "sfnsn", "refsrc", "refid", "checkpoint_src", "_se_imp", "_ga", "share_id",
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content"
    )

    private val blockedHosts = setOf("fbcdn.net", "connect.facebook.net", "graph.facebook.com")

    /** Facebook pages that are never a post. */
    private val fbNonPost = listOf(
        "/privacy", "/policies", "/policy", "/help", "/legal", "/settings", "/login",
        "/recover", "/ads", "/business", "/careers", "/terms", "/about", "/gaming"
    )

    /** Facebook path pieces that mean "this is one post". */
    private val fbPostMarkers = listOf(
        "/posts/", "/permalink", "/story.php", "/share/", "/photo", "/reel/",
        "/videos/", "/watch", "/groups/", "/p/", "/stories/"
    )

    /** Best candidate, or null when the screen exposes no usable link. */
    fun pick(nodes: List<CapturedNode>): LinkCandidate? = candidates(nodes).firstOrNull()

    /** Every usable candidate, best first. Used by tests and by the debug log. */
    fun candidates(nodes: List<CapturedNode>): List<LinkCandidate> {
        val out = ArrayList<LinkCandidate>()
        val seen = HashSet<String>()
        for (i in nodes.indices) {
            val text = nodes[i].text
            if (text.isBlank()) continue
            for (m in urlRe.findAll(text)) {
                val url = clean(m.value) ?: continue
                if (!seen.add(url)) continue
                val scored = score(url) ?: continue
                val bonus = if (nodes[i].clickable) 2 else 0
                out.add(LinkCandidate(url, scored.first, scored.second + bonus, i))
            }
        }
        return out.sortedWith(compareByDescending<LinkCandidate> { it.score }.thenBy { it.nodeIndex })
    }

    /** Trims, adds a scheme, unwraps Facebook's redirect, drops tracking params. Null when unusable. */
    fun clean(raw: String): String? {
        var s = raw.trim()
        while (s.isNotEmpty() && TRAILING.indexOf(s.last()) >= 0) s = s.dropLast(1)
        if (s.isEmpty()) return null
        if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) {
            s = "https://" + s
        }
        s = unwrapRedirect(s)
        s = stripTracking(s)
        val host = hostOf(s) ?: return null
        if (!host.contains('.')) return null
        if (blockedHosts.any { host == it || host.endsWith(".$it") }) return null
        if (s.length < MIN_URL_LENGTH) return null
        val path = pathOf(s)
        if (path.isEmpty() || path == "/") return null
        if (score(s) == null) return null
        return s
    }

    /** l.facebook.com/l.php?u=<encoded> carries the real link inside; unwrap it. */
    fun unwrapRedirect(url: String): String {
        val host = hostOf(url) ?: return url
        if (host != "l.facebook.com" && host != "lm.facebook.com" && host != "l.instagram.com") return url
        val target = param(url, "u") ?: return url
        val decoded = try {
            java.net.URLDecoder.decode(target, "UTF-8")
        } catch (_: Exception) {
            return url
        }
        return if (decoded.startsWith("http", ignoreCase = true)) decoded else url
    }

    /** Drops fbclid / mibextid / utm_* and friends, keeps the rest in order. */
    fun stripTracking(url: String): String {
        val q = url.indexOf('?')
        if (q < 0) return url
        val base = url.substring(0, q)
        val hash = url.indexOf('#', q)
        val query = if (hash >= 0) url.substring(q + 1, hash) else url.substring(q + 1)
        val frag = if (hash >= 0) url.substring(hash) else ""
        val kept = query.split('&').filter { it.isNotEmpty() && it.substringBefore('=').lowercase() !in tracking }
        return if (kept.isEmpty()) base + frag else base + "?" + kept.joinToString("&") + frag
    }

    /** Null when the URL must not be sent (tracking hosts, Facebook settings pages, bare hosts). */
    fun score(url: String): Pair<LinkSource, Int>? {
        val host = hostOf(url) ?: return null
        val path = pathOf(url).lowercase()
        val isFb = host == "facebook.com" || host.endsWith(".facebook.com") ||
            host == "fb.com" || host.endsWith(".fb.com") || host == "fb.watch"
        if (isFb) {
            if (fbNonPost.any { path.startsWith(it) }) return null
            if (fbPostMarkers.any { path.contains(it) }) return LinkSource.FACEBOOK_POST to 100
            return LinkSource.FACEBOOK_OTHER to 40
        }
        if (host == "github.com" || host.endsWith(".github.com")) return LinkSource.GITHUB to 70
        return LinkSource.GENERIC to 30
    }

    fun hostOf(url: String): String? {
        val i = url.indexOf("://")
        if (i < 0) return null
        var rest = url.substring(i + 3)
        val cut = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        if (cut >= 0) rest = rest.substring(0, cut)
        val at = rest.lastIndexOf('@')
        if (at >= 0) rest = rest.substring(at + 1)
        val colon = rest.indexOf(':')
        if (colon >= 0) rest = rest.substring(0, colon)
        val h = rest.trim().lowercase()
        return if (h.isEmpty()) null else h
    }

    fun pathOf(url: String): String {
        val i = url.indexOf("://")
        if (i < 0) return ""
        val rest = url.substring(i + 3)
        val slash = rest.indexOf('/')
        if (slash < 0) return ""
        var p = rest.substring(slash)
        val stop = p.indexOfFirst { it == '?' || it == '#' }
        if (stop >= 0) p = p.substring(0, stop)
        return p
    }

    private fun param(url: String, name: String): String? {
        val q = url.indexOf('?')
        if (q < 0) return null
        val query = url.substring(q + 1).substringBefore('#')
        for (part in query.split('&')) {
            val k = part.substringBefore('=')
            if (k == name) return part.substringAfter('=', "")
        }
        return null
    }
}
