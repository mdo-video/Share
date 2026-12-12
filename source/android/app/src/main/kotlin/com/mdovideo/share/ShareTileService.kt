package com.mdovideo.share

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class ShareTileService : TileService() {
    override fun onStartListening() {
        Engine.start(applicationContext)
        refresh()
    }

    override fun onClick() {
        val intent=android.content.Intent(this,MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(android.app.PendingIntent.getActivity(this,13,intent,android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT))
        else @Suppress("DEPRECATION") startActivityAndCollapse(intent)
    }

    private fun refresh() {
        val t = qsTile ?: return
        t.label = "MDO Share"
        t.state = if (Engine.visible && Engine.background) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (Engine.visible && Engine.background) "Ricezione attiva" else "Apri Share"
        t.updateTile()
    }
}

/** Android 13+: chiede di aggiungere il toggle ai pulsanti rapidi. */
fun requestTile(ctx: Context) {
    if (Build.VERSION.SDK_INT >= 33) {
        val sbm = ctx.getSystemService(StatusBarManager::class.java)
        sbm.requestAddTileService(
            ComponentName(ctx, ShareTileService::class.java), "MDO Share",
            Icon.createWithResource(ctx, R.drawable.ic_tile), ctx.mainExecutor
        ) { _ -> }
    }
}
