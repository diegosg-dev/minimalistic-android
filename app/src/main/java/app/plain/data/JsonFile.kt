package app.plain.data

import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * A small JSON file that survives crashes and power loss: writes are atomic, happen in order off
 * the main thread, and only the newest pending value is written.
 */
class JsonFile<T : Any>(
    private val file: File,
    private val serializer: KSerializer<T>,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
) {
    private val pending = Channel<T>(Channel.CONFLATED)

    init {
        scope.launch(io) { for (value in pending) write(value) }
    }

    fun read(): T? = try {
        json.decodeFromString(serializer, AtomicFile(file).readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        null
    } catch (e: Exception) {
        // Never crash-loop the home screen over a bad file; keep a copy for diagnosis.
        Log.e("Plain", "Unreadable ${file.name}", e)
        runCatching { file.copyTo(File(file.path + ".bad"), overwrite = true) }
        null
    }

    fun save(value: T) {
        pending.trySend(value)
    }

    private fun write(value: T) {
        val atomic = AtomicFile(file)
        val out = try {
            atomic.startWrite()
        } catch (e: java.io.IOException) {
            Log.e("Plain", "Cannot open ${file.name}", e)
            return
        }
        try {
            out.write(json.encodeToString(serializer, value).encodeToByteArray())
            atomic.finishWrite(out)
        } catch (e: java.io.IOException) {
            atomic.failWrite(out)
            Log.e("Plain", "Cannot write ${file.name}", e)
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    }
}
