package com.xiaonongxingchen.emotodash;

import android.app.Application;
import android.content.Context;

import com.amap.api.location.AMapLocationClient;
import com.amap.api.maps.MapsInitializer;
import com.amap.api.services.core.ServiceSettings;

public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        try { ErrorLog.init(getApplicationContext()); } catch (Throwable ignored) {}
        try { Diag.installCrashHandler(getApplicationContext()); } catch (Throwable ignored) {}
        ErrorLog.log("app", "应用启动");
        // Purge v1.1 tile cache (may contain CARTO placeholder tiles).
        new Thread(() -> {
            try { OsmMapView.purgeLegacyCache(getApplicationContext()); } catch (Throwable ignored) {}
        }, "cache-purge").start();
    }

    /**
     * Must be called after the privacy consent dialog has been shown, and
     * before creating any Gaode MapView / location / search client.
     * Applies privacy state to all three SDK parts (verified against
     * 3dmap-location-search 11.3.100_loc11.3.101_sea9.8.1 via javap) and
     * injects the user-supplied API key at runtime.
     */
    public static void applyGaodePrivacyAndKey(Context c) {
        boolean consent = Prefs.privacyConsent(c);
        try {
            MapsInitializer.updatePrivacyShow(c, true, true);
            MapsInitializer.updatePrivacyAgree(c, consent);
        } catch (Throwable ignored) {}
        try {
            AMapLocationClient.updatePrivacyShow(c, true, true);
            AMapLocationClient.updatePrivacyAgree(c, consent);
        } catch (Throwable ignored) {}
        try {
            ServiceSettings.updatePrivacyShow(c, true, true);
            ServiceSettings.updatePrivacyAgree(c, consent);
        } catch (Throwable ignored) {}
        String key = Prefs.amapKey(c);
        if (!key.isEmpty()) {
            try { MapsInitializer.setApiKey(key); } catch (Throwable ignored) {}
            try { AMapLocationClient.setApiKey(key); } catch (Throwable ignored) {}
            try { ServiceSettings.getInstance().setApiKey(key); } catch (Throwable ignored) {}
        }
    }
}
