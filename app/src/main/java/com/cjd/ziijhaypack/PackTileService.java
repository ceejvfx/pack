package com.cjd.ziijhaypack;

import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * Quick Settings tile: one tap opens Pack by CJVFX on the Restore
 * tab, ready to restore or check a pack. It is a shortcut only —
 * it never starts a job by itself. The user adds it from the
 * Quick Settings edit screen, like any other tile.
 */
public class PackTileService extends TileService {

    static final String EXTRA_OPEN_TAB = "open_tab";
    static final int TAB_RESTORE = 1;

    @Override
    public void onStartListening() {
        super.onStartListening();
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setLabel("Pack");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.setSubtitle("Restore or check");
        }
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_tab_pack));
        tile.setState(Tile.STATE_INACTIVE);
        tile.updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        Intent intent = new Intent(this, MainActivity.class)
                .putExtra(EXTRA_OPEN_TAB, TAB_RESTORE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (Build.VERSION.SDK_INT >= 34) {
            PendingIntent pending = PendingIntent.getActivity(this, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            startActivityAndCollapse(pending);
        } else {
            startActivityAndCollapse(intent);
        }
    }
}
