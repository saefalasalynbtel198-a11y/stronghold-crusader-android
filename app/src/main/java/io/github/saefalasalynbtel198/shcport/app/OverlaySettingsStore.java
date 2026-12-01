package io.github.saefalasalynbtel198.shcport.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

import io.github.saefalasalynbtel198.shcport.core.OverlaySettings;

/** Settings → Game Performance Overlay, persisted in SharedPreferences "overlay" (off when nothing is stored). */
final class OverlaySettingsStore {
    private final SharedPreferences prefs;

    OverlaySettingsStore(Context context) {
        prefs = context.getSharedPreferences("overlay", Context.MODE_PRIVATE);
    }

    OverlaySettings load() {
        return OverlaySettings.fromMap(prefs.getAll());
    }

    void save(OverlaySettings s) {
        SharedPreferences.Editor e = prefs.edit();
        for (Map.Entry<String, String> en : s.toMap().entrySet()) e.putString(en.getKey(), en.getValue());
        e.apply();
    }

    void reset() {
        prefs.edit().clear().apply();
    }
}
