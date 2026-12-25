package app.plain.data

import app.plain.core.Prefs
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Settings as they are stored. Every app used to have a wait and a break of its own; now there is one
 * wait and one switch for the break, so files from before are read as the nearest thing to what they said.
 */
object PrefsFormat : JsonTransformingSerializer<Prefs>(Prefs.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement = (element as? JsonObject)?.let(::upgraded) ?: element

    private fun upgraded(old: JsonObject): JsonObject {
        val next = old.toMutableMap()
        (old["waits"] as? JsonObject)?.let { waits ->
            val timed = (old["timed"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            next["timed"] = JsonArray((timed + waits.keys).distinct().map(::JsonPrimitive))
        }
        (old["breaks"] as? JsonObject)?.let { breaks ->
            if ("block" !in old) next["block"] = JsonPrimitive(breaks.values.any { ((it as? JsonPrimitive)?.intOrNull ?: 0) > 0 })
        }
        // Looser limits that have not started yet.
        (old["wanted"] as? JsonObject)?.let { next["wanted"] = upgraded(it) }
        return JsonObject(next)
    }
}
