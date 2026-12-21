package com.xiaonongxingchen.emotodash;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * Traffic-light countdown source (v2.5): Gaode's standard navigation
 * broadcast AUTONAVI_STANDARD_BROADCAST_SEND. Public protocol notes
 * (car edition) document KEY_TYPE=60073 carrying trafficLightStatus /
 * redLightCountDownSeconds / lightsData. Parsed defensively: only
 * frames that actually contain a countdown update the card; every
 * other frame is ignored. Registered in the manifest AND dynamically
 * by MainActivity (Android 8+ blocks most implicit broadcasts to
 * manifest receivers, so the dynamic registration is the reliable
 * path while the dashboard is in the foreground).
 */
public class NaviBroadcastReceiver extends BroadcastReceiver {
    public static final String ACTION = "AUTONAVI_STANDARD_BROADCAST_SEND";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            if (intent == null || !ACTION.equals(intent.getAction())) return;
            if (!Prefs.trafficLight(ctx)) return;
            Bundle ex = intent.getExtras();
            if (ex == null) return;
            int keyType = TrafficLight.intOf(ex.get("KEY_TYPE"), -1);
            // 60073 = traffic-light frame. Accept frames without
            // KEY_TYPE too if they carry the countdown fields.
            if (keyType != -1 && keyType != 60073) return;
            int[] parsed = TrafficLight.parseBroadcast(
                    ex.get("trafficLightStatus"),
                    ex.get("redLightCountDownSeconds"),
                    ex.get("lightsData"));
            if (parsed != null) {
                TrafficLight.update(parsed[0], parsed[1],
                        System.currentTimeMillis());
            }
        } catch (Throwable ignored) {}
    }
}
