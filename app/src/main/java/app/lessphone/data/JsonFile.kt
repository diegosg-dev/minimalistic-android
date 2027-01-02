package app.lessphone.data

import android.util.AtomicFile
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.CancellationException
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
        Log.e("LessPhone", "Unreadable ${file.name}", e)
        runCatching { file.copyTo(File(file.path + ".bad"), overwrite = true) }
        null
    }

    fun save(value: T) {
        pending.trySend(value)
    }

    private fun write(value: T) {
        val bytes = try {
            json.encodeToString(serializer, value).encodeToByteArray()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("LessPhone", "Cannot encode ${file.name}", e)
            return
        }
        val atomic = AtomicFile(file)
        val out = try {
            atomic.startWrite()
        } catch (e: java.io.IOException) {
            Log.e("LessPhone", "Cannot open ${file.name}", e)
            return
        }
        try {
            out.write(bytes)
            atomic.finishWrite(out)
        } catch (e: CancellationException) {
            atomic.failWrite(out)
            throw e
        } catch (e: Exception) {
            atomic.failWrite(out)
            Log.e("LessPhone", "Cannot write ${file.name}", e)
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    }
}
