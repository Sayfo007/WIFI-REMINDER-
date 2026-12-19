package com.allaboutandroid.wifireminder;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Runs as a foreground service, so it keeps working when the app screen is closed.
 * It reads the saved places (synced from the app), watches the location and the
 * connection type, and posts the reminder itself.
 */
public class WifiWatchService extends Service {
    static final String PREFS = "wifireminder_native";
    static final String CH_ACTIVE = "wifi_active";
    static final String CH_ALERT = "wifi_alerts";
    static final String ACTION_RESTART = "com.allaboutandroid.wifireminder.RESTART";

    private LocationManager lm;
    private ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback netCb;
    private Location last;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            check();
            scheduleWatchdog(WifiWatchService.this, 10 * 60000L);
            handler.postDelayed(this, 60000);
        }
    };

    private final LocationListener listener = new LocationListener() {
        @Override public void onLocationChanged(Location l) { last = l; saveLast(l); check(); }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onProviderDisabled(String p) { }
        @Override public void onStatusChanged(String p, int s, Bundle b) { }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels(this);
        try {
            Notification n = ongoing(this);
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(1, n);
            }
        } catch (Exception e) {
            stopSelf();
            return;
        }
        startUpdates();
        startNetworkWatch();
        scheduleWatchdog(this, 10 * 60000L);
        handler.postDelayed(tick, 15000);
    }

    /** Called when the app is cleared from recent apps: make sure we come back. */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        scheduleWatchdog(this, 5000L);
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        try {
            if (getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("enabled", false)) scheduleWatchdog(this, 3000L);
        } catch (Exception e) { }
        handler.removeCallbacksAndMessages(null);
        try { if (lm != null) lm.removeUpdates(listener); } catch (Exception e) { }
        try { if (cm != null && netCb != null) cm.unregisterNetworkCallback(netCb); } catch (Exception e) { }
        super.onDestroy();
    }

    private void startUpdates() {
        try {
            lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) return;
            boolean fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            boolean coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            if (!fine && !coarse) return;
            try {
                if (lm.getAllProviders().contains(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 30000L, 0f, listener, Looper.getMainLooper());
                }
            } catch (Exception e) { }
            try {
                if (fine && lm.getAllProviders().contains(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 30000L, 10f, listener, Looper.getMainLooper());
                }
            } catch (Exception e) { }
            try {
                if (lm.getAllProviders().contains(LocationManager.PASSIVE_PROVIDER)) {
                    // free fixes whenever any other app gets a location
                    lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 0L, 0f, listener, Looper.getMainLooper());
                }
            } catch (Exception e) { }
            for (String prov : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                try {
                    Location l = lm.getLastKnownLocation(prov);
                    if (l != null && System.currentTimeMillis() - l.getTime() < 60 * 60000L
                            && (last == null || l.getTime() > last.getTime())) {
                        last = l;
                    }
                } catch (Exception e) { }
            }
            if (last != null) { saveLast(last); check(); }
        } catch (Exception e) { }
    }

    private void startNetworkWatch() {
        try {
            cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return;
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) { handler.post(new Runnable() { public void run() { check(); } }); }
                @Override public void onLost(Network n) { handler.post(new Runnable() { public void run() { check(); } }); }
                @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { handler.post(new Runnable() { public void run() { check(); } }); }
            };
            if (Build.VERSION.SDK_INT >= 24) {
                cm.registerDefaultNetworkCallback(netCb);
            } else {
                cm.registerNetworkCallback(new NetworkRequest.Builder().build(), netCb);
            }
        } catch (Exception e) { }
    }

    @SuppressWarnings("deprecation")
    private boolean isOnWifi() {
        try {
            if (cm == null) return false;
            if (Build.VERSION.SDK_INT >= 23) {
                Network n = cm.getActiveNetwork();
                if (n == null) return false;
                NetworkCapabilities c = cm.getNetworkCapabilities(n);
                return c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
            }
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.getType() == ConnectivityManager.TYPE_WIFI;
        } catch (Exception e) {
            return false;
        }
    }

    private void check() {
        if (last == null) return;
        if (last.hasAccuracy() && last.getAccuracy() > 300f) return;
        try {
            SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
            JSONArray arr = new JSONArray(sp.getString("places", "[]"));
            int cooldown = sp.getInt("cooldown", 10);
            String bestId = null, bestName = "", bestEmoji = "";
            float bestD = Float.MAX_VALUE;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.getJSONObject(i);
                if (!p.optBoolean("remind", true)) continue;
                float[] r = new float[1];
                Location.distanceBetween(last.getLatitude(), last.getLongitude(), p.getDouble("lat"), p.getDouble("lon"), r);
                if (r[0] <= p.optDouble("radius", 100) && r[0] < bestD) {
                    bestD = r[0];
                    bestId = p.optString("id", "x");
                    bestName = p.optString("name", "your place");
                    bestEmoji = p.optString("emoji", "");
                }
            }
            if (bestId == null) return;
            if (isOnWifi()) return;
            long now = System.currentTimeMillis();
            if (now - sp.getLong("last_" + bestId, 0L) < cooldown * 60000L) return;
            sp.edit().putLong("last_" + bestId, now).apply();
            postReminder(this, "You're at " + bestName + " " + bestEmoji, "Using mobile data. Tap to turn on Wi-Fi.");
        } catch (Exception e) { }
    }

    private void saveLast(Location l) {
        try {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString("lastLat", String.valueOf(l.getLatitude()))
                    .putString("lastLon", String.valueOf(l.getLongitude()))
                    .putFloat("lastAcc", l.hasAccuracy() ? l.getAccuracy() : 0f)
                    .putLong("lastTime", l.getTime()).apply();
        } catch (Exception e) { }
    }

    /** Asks Android to start this service again later (a safety net if it gets killed). */
    static void scheduleWatchdog(Context ctx, long delayMs) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ctx, BootReceiver.class);
            i.setAction(ACTION_RESTART);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 3, i, flags());
            long at = System.currentTimeMillis() + delayMs;
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.set(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (Exception e) { }
    }

    /* ---------- notifications ---------- */

    static int flags() {
        return PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
    }

    static int icon(Context ctx) {
        int id = ctx.getResources().getIdentifier("ic_stat_wifi", "drawable", ctx.getPackageName());
        return id != 0 ? id : android.R.drawable.ic_dialog_info;
    }

    static void createChannels(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel alert = new NotificationChannel(CH_ALERT, "Wi-Fi reminders", NotificationManager.IMPORTANCE_HIGH);
        alert.enableVibration(true);
        nm.createNotificationChannel(alert);
        NotificationChannel active = new NotificationChannel(CH_ACTIVE, "Running in background", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(active);
    }

    static Notification ongoing(Context ctx) {
        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CH_ACTIVE)
                .setSmallIcon(icon(ctx))
                .setContentTitle("Wi-Fi Reminder is active")
                .setContentText("Watching your saved places")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE);
        Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
        if (launch != null) b.setContentIntent(PendingIntent.getActivity(ctx, 1, launch, flags()));
        return b.build();
    }

    static void postReminder(Context ctx, String title, String body) {
        try {
            createChannels(ctx);
            Intent open;
            if (Build.VERSION.SDK_INT >= 29) {
                open = new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY);
                if (ctx.getPackageManager().resolveActivity(open, 0) == null) open = new Intent(Settings.ACTION_WIFI_SETTINGS);
            } else {
                open = new Intent(Settings.ACTION_WIFI_SETTINGS);
            }
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pi = PendingIntent.getActivity(ctx, 2, open, flags());
            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CH_ALERT)
                    .setSmallIcon(icon(ctx))
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .setDefaults(NotificationCompat.DEFAULT_ALL)
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .addAction(0, "Turn on Wi-Fi", pi);
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(100, b.build());
        } catch (Exception e) { }
    }

    /** Restarts the service after a reboot, or when the watchdog alarm fires. */
    public static class BootReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            try {
                if (!c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled", false)) return;
                ContextCompat.startForegroundService(c, new Intent(c, WifiWatchService.class));
            } catch (Exception e) { }
        }
    }
}
