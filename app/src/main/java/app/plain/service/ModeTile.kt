package app.plain.service

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.plain.R
import app.plain.model

/** Starts the mode that was last started by hand, or ends the one that is on. */
class ModeTile : TileService() {
    override fun onStartListening() = show()

    override fun onClick() {
        val on = model.mode.value
        if (on != null) model.endMode()
        else (model.prefs.value.rules.run { mode(model.prefs.value.run?.id) ?: modes.firstOrNull() })?.let { model.startMode(it.id, null) }
        show()
    }

    private fun show() {
        model.catchUp()
        val tile = qsTile ?: return
        val on = model.mode.value
        val next = model.prefs.value.modes.firstOrNull()
        tile.state = when {
            on != null -> Tile.STATE_ACTIVE
            next != null -> Tile.STATE_INACTIVE
            else -> Tile.STATE_UNAVAILABLE
        }
        tile.label = on?.mode?.name ?: next?.name ?: getString(R.string.modes)
        tile.updateTile()
    }
}
