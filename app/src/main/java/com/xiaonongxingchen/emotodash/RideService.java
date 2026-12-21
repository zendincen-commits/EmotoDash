package com.xiaonongxingchen.emotodash;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Foreground service kept alive while a ride is recording so GPS/track
 * recording continues with the screen off or the app in background.
 */
public class RideService extends Service implements Engine.Listener {
    public static final String ACTION_START = "com.xiaonongxingchen.emotodash.START_REC";
    public static final String ACTION_STOP = "com.xiaonongxingchen.emotodash.STOP_REC";
    private static final String CHANNEL = "ride_recording";
    private static final int NOTIF_ID = 1001;
    private long lastNotifMs;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "骑行记录", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("记录骑行轨迹时保持 GPS 运行");
            nm.createNotificationChannel(ch);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            Engine.get(this).removeListener(this);
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        Engine engine = Engine.get(this);
        engine.addListener(this);
        engine.startGps();
        Notification n = buildNotification(engine);
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } else {
            startForeground(NOTIF_ID, n);
        }
        return START_STICKY;
    }

    private Notification buildNotification(Engine e) {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = String.format(java.util.Locale.US, "%.0f km/h · %s · %s",
                e.speedKmh, Util.fmtKm(e.rideDistanceM()), Util.fmtDuration(e.rideElapsedMs()));
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return b.setContentTitle("电摩仪表 · 正在记录骑行")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onTelemetry() {
        long now = System.currentTimeMillis();
        if (now - lastNotifMs < 3000) return;
        lastNotifMs = now;
        Engine e = Engine.get(this);
        if (e.recState == 0) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIF_ID, buildNotification(e));
    }

    @Override
    public void onDestroy() {
        Engine.get(this).removeListener(this);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
