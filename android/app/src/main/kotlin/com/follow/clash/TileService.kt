package com.follow.clash

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import com.follow.clash.common.Components
import com.follow.clash.common.GlobalState
import com.follow.clash.common.intent
import com.follow.clash.models.SharedState
import com.follow.clash.service.R as ServiceR
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class TileService : android.service.quicksettings.TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { scope ->
            scope.launch {
                ServiceState.tile.collect { (look, texts) -> updateTile(look, texts) }
            }
        }
    }

    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { ServiceState.handleToggleAction() }
            return
        }
        ServiceState.handleToggleAction()
        collapsePanel()
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    // Never unavailable, which takes no taps: one cancels a start that waits for the user.
    private fun updateTile(look: TileLook, texts: SharedState) {
        qsTile?.apply {
            state = if (look == TileLook.RUNNING) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            val image = if (look == TileLook.PAUSED) ServiceR.drawable.ic_paused else ServiceR.drawable.ic
            icon = Icon.createWithResource(this@TileService, image)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                subtitle = when (look) {
                    TileLook.RUNNING -> texts.running
                    TileLook.PAUSED -> texts.suspended
                    TileLook.STOPPED -> texts.notRunning
                }
            }
            updateTile()
        }
    }

    // No-op trampoline: the toggle runs in onClick so dropped shade launches cannot lose it, while this collapses the panel and keeps the temporary FGS start exemption.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun collapsePanel() {
        val intent = Components.quickActionActivity.intent.apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION,
            )
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic()
                    .setPendingIntentCreatorBackgroundActivityStartMode(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                        } else {
                            @Suppress("DEPRECATION")
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        },
                    )
                    .toBundle()
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    COLLAPSE_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    options,
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }.onFailure { error ->
            GlobalState.log("Unable to collapse quick settings panel: $error")
        }
    }

    private companion object {
        const val COLLAPSE_REQUEST_CODE = 1
    }
}
