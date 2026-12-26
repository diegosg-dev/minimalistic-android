package app.plain.core

/** A website that is limited like an app of its own. Its key stands where a package name would. */
object Site {
    private const val PREFIX = "web:"
    private val label = Regex("[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?")
    /** The same site under another name. */
    private val moved = mapOf("twitter.com" to "x.com")

    /** Offered first. Any other can be typed. */
    val ideas = listOf("x.com", "reddit.com", "instagram.com", "facebook.com", "tiktok.com", "youtube.com")

    fun key(host: String): String = PREFIX + host

    /** The host behind [key], or null if it is not a website. */
    fun of(key: String): String? = if (key.startsWith(PREFIX)) key.removePrefix(PREFIX) else null

    /**
     * The host in what an address bar shows or a person types, or null for a search, a hint or an empty
     * tab. "www." and the like are dropped, because they lead to the same place.
     */
    fun host(text: String?): String? {
        val address = text.orEmpty().filterNot { it in '\u200e'..'\u200f' || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }.trim().lowercase()
        if (address.isEmpty() || address.any { it.isWhitespace() }) return null
        val start = when {
            address.startsWith("https://") -> address.substring(8)
            address.startsWith("http://") -> address.substring(7)
            else -> address
        }
        val authority = start.takeWhile { it != '/' && it != '?' && it != '#' }.substringAfterLast('@')
        val port = authority.substringAfter(':', "")
        // What has something else there, like about:blank, is no address on the web.
        if (port.any { !it.isDigit() } || ':' in authority && port.isEmpty()) return null
        val host = authority.substringBefore(':').trimEnd('.')
        val labels = host.split('.')
        if (labels.size < 2 || labels.any { !label.matches(it) } || labels.last().all { it.isDigit() }) return null
        val short = if (labels.size > 2 && labels.first() in setOf("www", "m", "mobile")) labels.drop(1).joinToString(".") else host
        return moved[short] ?: short
    }

    /** For a person in a hurry: "reddit" is enough. */
    fun typed(text: String): String? = host(text) ?: text.trim().takeIf { it.isNotEmpty() && '.' !in it }?.let { host("$it.com") }

    /** The one of [keys] that [host] belongs to. A site includes everything under its name, such as old.reddit.com. */
    fun match(host: String, keys: Set<String>): String? =
        keys.filter { key -> of(key)?.let { host == it || host.endsWith(".$it") } == true }.maxByOrNull { it.length }
}

/** Browsers whose address bar can be found, with the names they give it. Not public, so an update can change them. */
enum class Browser(val pkg: String, vararg val bars: String) {
    Chrome("com.android.chrome", "url_bar"),
    ChromeBeta("com.chrome.beta", "url_bar"),
    Samsung("com.sec.android.app.sbrowser", "location_bar_edit_text", "custom_tab_toolbar_url_bar_text"),
    Edge("com.microsoft.emmx", "url_bar"),
    Brave("com.brave.browser", "url_bar"),
    Vivaldi("com.vivaldi.browser", "url_bar"),
    Opera("com.opera.browser", "url_field"),
    DuckDuckGo("com.duckduckgo.mobile.android", "omnibarTextInput");

    companion object {
        fun of(pkg: String?): Browser? = entries.firstOrNull { it.pkg == pkg }
    }
}
