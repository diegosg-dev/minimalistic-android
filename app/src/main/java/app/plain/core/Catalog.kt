package app.plain.core

import androidx.compose.runtime.Immutable
import java.text.Collator
import java.text.Normalizer
import kotlinx.serialization.Serializable

/** One launchable activity, exactly as Android reports it. */
@Immutable
@Serializable
data class AppEntry(
    val pkg: String,
    val cls: String,
    val user: Long,
    val label: String,
    val system: Boolean = false,
    val work: Boolean = false,
    /** A second copy of an app, like those of Samsung's Dual Messenger. */
    val twin: Boolean = false,
    /** Set for a web page or shortcut that another app placed here; then [cls] is not used to open it. */
    val shortcut: String? = null,
) {
    val id: String get() = if (shortcut == null) "$pkg/$cls@$user" else "$pkg/#$shortcut@$user"
}

/** An app as the user sees it, with everything search needs already computed. A folder has something [inside]. */
@Immutable
class AppItem(val entry: AppEntry, val name: String, val inside: List<AppItem>? = null) {
    val id: String = entry.id
    internal val key: String = normalize(name)
    internal val words: List<String> = key.split(' ', '-', '.', '_', ':', '/').filter { it.isNotEmpty() }
    internal val initials: String = words.joinToString("") { it.take(1) }
    internal val originalKey: String? = if (name == entry.label) null else normalize(entry.label)
}

@Immutable
class Catalog(
    val apps: List<AppItem>,
    val favourites: List<AppItem>,
    val hidden: List<AppItem>,
    /** Every app including hidden ones, for the settings pickers. */
    val all: List<AppItem>,
    val folders: List<AppItem> = emptyList(),
) {
    private val byId = (all + folders).associateBy { it.id }

    fun find(id: String?): AppItem? = byId[id]

    fun nameOf(id: String): String? = byId[id]?.name

    /** The app itself rather than one of its shortcuts. */
    fun forPackage(pkg: String): AppItem? = all.firstOrNull { it.entry.pkg == pkg && it.entry.shortcut == null }

    /** One row per package, for settings that apply to a whole app. */
    val packages: List<AppItem> by lazy { all.filter { it.entry.shortcut == null }.distinctBy { it.entry.pkg } }

    /** The short videos in installed apps, as rows of their own. */
    val feeds: List<AppItem> by lazy {
        Feed.entries.filter { forPackage(it.pkg) != null }.map { AppItem(AppEntry(it.key, "", 0, it.title), it.title) }
    }

    /** The name for anything time can be spent in: an app or a [Feed]. */
    fun nameFor(key: String): String = forPackage(key)?.name ?: Feed.of(key)?.title ?: key
}

fun buildCatalog(
    entries: List<AppEntry>,
    prefs: Prefs,
    collator: Collator = defaultCollator(),
): Catalog {
    val all = entries
        .map { AppItem(it, prefs.renamed[it.id] ?: it.label) }
        .map { it to collator.getCollationKey(it.name) }
        // Keep names starting with symbols or digits after the alphabet.
        .sortedWith(
            compareBy<Pair<AppItem, java.text.CollationKey>> { it.first.key.firstOrNull()?.isLetter() != true }
                .thenBy { it.second }
                .thenBy { it.first.entry.user }
                .thenBy { it.first.id },
        )
        .map { it.first }
    val byId = all.associateBy { it.id }
    val (hidden, visible) = all.partition { it.id in prefs.hidden }
    val folders = prefs.folders.map { AppItem(it.entry, it.name, it.apps.mapNotNull(byId::get)) }
    val foldersById = folders.associateBy { it.id }
    return Catalog(
        apps = visible,
        favourites = prefs.favourites.mapNotNull { byId[it] ?: foldersById[it] },
        hidden = hidden,
        all = all,
        folders = folders,
    )
}

/** Best match first. An empty query returns everything untouched. */
fun search(apps: List<AppItem>, rawQuery: String): List<AppItem> {
    val query = normalize(rawQuery.trim())
    if (query.isEmpty()) return apps
    return apps.mapNotNull { app -> rank(app, query)?.let { it to app } }
        .sortedBy { it.first }
        .map { it.second }
}

private fun rank(app: AppItem, query: String): Int? = when {
    app.key.startsWith(query) -> 0
    app.words.any { it.startsWith(query) } -> 1
    query.length >= 2 && app.initials.startsWith(query) -> 2
    query.length >= 2 && query in app.key -> 3
    app.originalKey?.startsWith(query) == true -> 4
    query.length >= 2 && app.originalKey?.contains(query) == true -> 5
    else -> null
}

private val marks = Regex("\\p{Mn}+")

/** Lower-case without accents, so "camara" finds "Cámara". */
fun normalize(text: String): String =
    marks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase()

fun defaultCollator(): Collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
