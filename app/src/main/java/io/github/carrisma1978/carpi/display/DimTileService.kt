package io.github.carrisma1978.carpi.display

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.carrisma1978.carpi.Prefs

/** Quick Settings tile "Dim": toggles the screen between the normal and dim brightness. */
class DimTileService : TileService() {
    override fun onStartListening() = refresh()

    override fun onClick() {
        val on = !Prefs(this).dimOn
        Dimmer.setOn(this, on)
        refresh()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val prefs = Prefs(this)
        tile.state = if (prefs.dimOn) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "Dim"
        if (android.os.Build.VERSION.SDK_INT >= 29) tile.subtitle = if (prefs.dimOn) "${prefs.dimLevel} %" else "Off"
        tile.updateTile()
    }
}
