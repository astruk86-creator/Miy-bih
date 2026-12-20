package ua.miybih;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Locale;

public class RunService extends Service implements LocationListener {
    public static volatile int state = 0; // 0 немає, 1 біг, 2 пауза
    public static volatile double dist = 0;
    public static volatile long elapsedMs = 0, t0 = 0, lastFix = 0;
    public static volatile float acc = -1;
    public static final ArrayList<double[]> pts = new ArrayList<>();
    static double[] last = null;
    static long lastT = 0;
    static int jumps = 0;

    LocationManager lm;
    PowerManager.WakeLock wl;
    NotificationManager nm;
    boolean listening = false;

    public static long now() {
        return elapsedMs + (state == 1 ? SystemClock.elapsedRealtime() - t0 : 0);
    }

    public static String fmt(double sec) {
        long s = (long) sec, h = s / 3600, m = s % 3600 / 60, x = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, x)
                     : String.format(Locale.US, "%d:%02d", m, x);
    }

    @Override public void onCreate() {
        super.onCreate();
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("run", "Пробіжка", NotificationManager.IMPORTANCE_LOW));
        wl = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "miybih:run");
        wl.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null || intent.getAction() == null ? "stop" : intent.getAction();
        switch (a) {
            case "start":
                if (state == 0) {
                    dist = 0; elapsedMs = 0; lastFix = 0; acc = -1;
                    synchronized (pts) { pts.clear(); }
                }
                if (state != 1) { state = 1; t0 = SystemClock.elapsedRealtime(); last = null; }
                goForeground();
                listen(true);
                wl.acquire(6 * 60 * 60 * 1000L);
                break;
            case "pause":
                if (state == 1) { elapsedMs = now(); state = 2; last = null; }
                listen(false);
                if (wl.isHeld()) wl.release();
                notifyUpdate();
                break;
            default:
                if (state != 0) { elapsedMs = now(); save(); }
                state = 0;
                listen(false);
                if (wl.isHeld()) wl.release();
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
        }
        return START_NOT_STICKY;
    }

    void listen(boolean on) {
        try {
            if (on && !listening) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this, Looper.getMainLooper());
                listening = true;
            } else if (!on && listening) {
                lm.removeUpdates(this);
                listening = false;
            }
        } catch (SecurityException e) { listening = false; }
    }

    Notification build() {
        Intent i = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String t = String.format(Locale.US, "%.2f км · %s", dist / 1000, fmt(now() / 1000.0));
        return new Notification.Builder(this, "run")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle(state == 2 ? "Пауза" : "Біг триває")
                .setContentText(t)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .build();
    }

    void goForeground() {
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        else startForeground(1, build());
    }

    void notifyUpdate() { if (state != 0) nm.notify(1, build()); }

    @Override public void onLocationChanged(Location l) {
        acc = l.getAccuracy();
        lastFix = SystemClock.elapsedRealtime();
        if (state != 1 || acc > 35) return;
        double[] q = {l.getLatitude(), l.getLongitude()};
        long t = l.getTime();
        if (last == null) {
            last = q; lastT = t;
            synchronized (pts) { pts.add(q); }
            return;
        }
        float[] r = new float[1];
        Location.distanceBetween(last[0], last[1], q[0], q[1], r);
        double m = r[0], dt = (t - lastT) / 1000.0;
        if (m < Math.max(3, acc * 0.4)) return;   // шум на місці
        if (dt > 0 && m / dt > 70) {                // стрибок GPS (>250 км/год)
            if (++jumps >= 3) { last = q; lastT = t; jumps = 0; }
            return;
        }
        jumps = 0;
        dist += m; last = q; lastT = t;
        synchronized (pts) { pts.add(q); }
        notifyUpdate();
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) {}
    @Override public void onProviderEnabled(String p) {}
    @Override public void onProviderDisabled(String p) {}

    void save() {
        if (dist < 10) return;
        SharedPreferences sp = getSharedPreferences("runs", MODE_PRIVATE);
        String line = System.currentTimeMillis() + ";" + Math.round(dist) + ";" + (now() / 1000);
        String old = sp.getString("list", "");
        String[] rows = (line + (old.isEmpty() ? "" : "\n" + old)).split("\n");
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(rows.length, 50); i++) { if (i > 0) b.append('\n'); b.append(rows[i]); }
        sp.edit().putString("list", b.toString()).apply();
    }

    @Override public void onDestroy() {
        listen(false);
        if (wl != null && wl.isHeld()) wl.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
