package com.glyphix.app.service;

import com.glyphix.app.R;
import com.glyphix.app.util.PermissionTrampolineActivity;
import android.app.PendingIntent;
import android.annotation.SuppressLint;
import android.os.Build;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public class VisualizerTileService extends TileService {
    @Override public void onStartListening() { super.onStartListening(); refresh(); }
    @Override public void onClick() {
        super.onClick();
        if (AudioCaptureService.isRunning()) {
            Intent stopIntent = AudioCaptureService.createStopIntent(this);
            startService(stopIntent);
            refresh(false);
        } else {
            refresh(com.glyphix.app.logic.terms.TermsStore.hasAccepted(this)); // Do not indicate running before consent.
            unlockAndRun(() -> {
                Intent i = new Intent(this, PermissionTrampolineActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
                PendingIntent pendingIntent = PendingIntent.getActivity(
                        this,
                        3,
                        i,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                );
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startActivityAndCollapse(pendingIntent);
                } else {
                    startLegacyActivityAndCollapse(i);
                }
            });
        }
    }
    // The PendingIntent overload was added in API 34. Older supported phones
    // must use the Intent overload, and every caller is guarded by SDK_INT < 34.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private void startLegacyActivityAndCollapse(Intent intent) {
        startActivityAndCollapse(intent);
    }

    private void refresh() { refresh(AudioCaptureService.isRunning()); }
    private void refresh(boolean on) {
        Tile t=getQsTile(); if(t==null) return;
        t.setState(on?Tile.STATE_ACTIVE:Tile.STATE_INACTIVE);
        t.setLabel("Glyphix");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) t.setSubtitle(on?"Running":"Glyphix");
        t.setIcon(Icon.createWithResource(this, R.drawable.ic_launcher_monochrome));
        t.updateTile();
    }
}
