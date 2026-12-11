package app.androidflow.service

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.androidflow.AppGraph
import app.androidflow.R
import app.androidflow.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Quick Settings tile that toggles dictation into the focused field. */
class DictationTileService : TileService() {
    private var watcher: Job? = null

    override fun onStartListening() {
        watcher?.cancel()
        watcher = AppGraph.get().scope.launch { Dictation.state.collect { refresh(it) } }
    }

    override fun onStopListening() {
        watcher?.cancel()
    }

    override fun onClick() {
        if (FlowAccessibilityService.running) {
            Dictation.toggle(applicationContext, DictationTarget.FOCUSED_FIELD)
        } else {
            val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        }
    }

    private fun refresh(s: SessionState) {
        val tile = qsTile ?: return
        tile.state = if (s is SessionState.Recording) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = getString(if (s is SessionState.Recording) R.string.svc_tile_on else R.string.svc_tile_off)
        tile.updateTile()
    }
}
