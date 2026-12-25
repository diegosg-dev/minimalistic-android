package app.plain

import app.plain.core.Prefs
import app.plain.core.Face
import app.plain.data.JsonFile
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class JsonFileTest {
    @get:Rule val folder = TemporaryFolder()
    private val path get() = File(folder.root, "prefs.json")
    private fun open() =
        JsonFile(path, Prefs.serializer(), CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined)

    @Test fun remembersTheLastValue() {
        val file = open()
        assertNull(file.read())
        file.save(Prefs(favourites = listOf("a")))
        file.save(Prefs(favourites = listOf("a", "ñ"), face = Face.Lora))
        assertEquals(Prefs(favourites = listOf("a", "ñ"), face = Face.Lora), open().read())
    }

    @Test fun aBrokenFileNeverCrashesAndIsKeptAside() {
        path.writeText("{\"favourites\":[\"a\"")
        assertNull(open().read())
        assertTrue(File(path.path + ".bad").exists())
    }

    @Test fun settingsFromOtherVersionsStillLoad() {
        path.writeText("""{"favourites":["a"],"snow":"Blizzard","textSize":"Large","fromTheFuture":1}""")
        assertEquals(Prefs(favourites = listOf("a")), open().read())
    }
}
