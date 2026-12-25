package ee.prica.callblocker

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * The Quick Settings tile. A tap pauses blocking for an hour or turns it back on; until
 * the app is set up there is nothing to pause, so a tap opens the app instead.
 *
 * Android only binds this while Quick Settings is open, so nothing runs in between.
 */
class BlockingTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        render()
    }

    override fun onClick() {
        super.onClick()
        if (!isSetUp()) {
            openApplication()
            return
        }
        val preferences = Preferences(this)
        if (preferences.isBlockingActive) {
            preferences.pausedUntilMillis = System.currentTimeMillis() + ONE_HOUR_MILLIS
        } else {
            preferences.switchBlocking(true)
        }
        render()
    }

    private fun render() {
        // Null when Android has already let go of the tile.
        val tile = qsTile ?: return
        val preferences = Preferences(this)
        val isActive = isSetUp() && preferences.isBlockingActive
        // Set here because the manifest's label ignores the language chosen for this app.
        tile.label = getString(R.string.app_name)
        tile.state = if (isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = when {
            !isSetUp() -> getString(R.string.status_inactive)
            isActive -> getString(R.string.tile_on)
            preferences.blockingEnabled ->
                getString(R.string.tile_paused_until, describePauseEnd(preferences.pausedUntilMillis))
            else -> getString(R.string.tile_off)
        }
        tile.updateTile()
    }

    private fun isSetUp(): Boolean =
        CallBlockerService.isCallScreeningRoleHeld(this) &&
            checkSelfPermission(Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    // Lint does not see that the deprecated variant only runs where it is the only one.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApplication() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
