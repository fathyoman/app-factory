package com.builder.htmlapp;

import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * Quick Settings entry point for Nova.
 *
 * A tap opens the existing quick-talk flow; it does not start a microphone service
 * from the background and does not execute any phone action by itself.
 */
public final class NovaQuickTalkTileService extends TileService {
    @Override
    public void onStartListening() {
        super.onStartListening();
        Tile tile = getQsTile();
        if (tile != null) {
            tile.setState(Tile.STATE_INACTIVE);
            tile.setLabel("نوفا");
            if (Build.VERSION.SDK_INT >= 29) {
                tile.setSubtitle("افتح الكلام السريع");
                tile.setContentDescription("فتح نوفا وبدء الكلام السريع");
            }
            tile.updateTile();
        }
    }

    @Override
    public void onClick() {
        super.onClick();
        Intent launch = new Intent(this, MainActivity.class);
        launch.putExtra("quicktalk", true);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivityAndCollapse(launch);
        } catch (Throwable unavailable) {
            // If Android/OEM refuses the collapse launch, leave the tile harmless.
            Tile tile = getQsTile();
            if (tile != null) {
                tile.setState(Tile.STATE_INACTIVE);
                tile.updateTile();
            }
        }
    }
}
