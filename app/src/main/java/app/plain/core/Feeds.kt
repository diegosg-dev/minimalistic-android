package app.plain.core

/**
 * Short videos inside another app, treated as an app of their own: they have their own limits, their
 * own closed hours and their own line in the day. The [key] stands where a package name would.
 */
enum class Feed(
    val pkg: String,
    val title: String,
    /** The app's own names for the full-screen player. Not public, so an update of that app can change them. */
    val views: List<String>,
) {
    YouTube("com.google.android.youtube", "YouTube Shorts", listOf("reel_recycler", "reel_player_page_container")),
    Instagram("com.instagram.android", "Instagram Reels", listOf("clips_viewer_view_pager"));

    val key: String get() = "$pkg#short"

    companion object {
        fun of(key: String): Feed? = entries.firstOrNull { it.key == key }

        fun inApp(pkg: String?): Feed? = entries.firstOrNull { it.pkg == pkg }
    }
}

/** The package behind [key], which is [key] itself unless it is a [Feed]. */
fun ownerOf(key: String): String = Feed.of(key)?.pkg ?: key
