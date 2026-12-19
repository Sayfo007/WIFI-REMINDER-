package com.allaboutandroid.wifireminder;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

import androidx.core.content.ContextCompat;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "WifiHelper")
public class WifiHelper extends Plugin {

    private SharedPreferences prefs() {
        return getContext().getSharedPreferences(WifiWatchService.PREFS, Context.MODE_PRIVATE);
    }

    @SuppressWarnings("deprecation")
    @PluginMethod
    public void openWifiPanel(PluginCall call) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                Intent i = new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(i);
            } else {
                WifiManager wm = (WifiManager) getContext().getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) wm.setWifiEnabled(true);
            }
            call.resolve();
        } catch (Exception e) {
            try {
                Intent i = new Intent(Settings.ACTION_WIFI_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(i);
                call.resolve();
            } catch (Exception e2) {
                call.reject(e2.getMessage());
            }
        }
    }

    /** Saves the places so the background service can read them. */
    @PluginMethod
    public void syncPlaces(PluginCall call) {
        String places = call.getString("places", "[]");
        Integer cooldown = call.getInt("cooldown", 10);
        prefs().edit().putString("places", places).putInt("cooldown", cooldown == null ? 10 : cooldown).apply();
        call.resolve();
    }

    /** Latest location the background service has, so the app can show it instantly. */
    @PluginMethod
    public void getLastLocation(PluginCall call) {
        JSObject r = new JSObject();
        try {
            SharedPreferences sp = prefs();
            String lat = sp.getString("lastLat", null);
            String lon = sp.getString("lastLon", null);
            if (lat == null || lon == null) {
                r.put("hasFix", false);
            } else {
                r.put("hasFix", true);
                r.put("lat", Double.parseDouble(lat));
                r.put("lon", Double.parseDouble(lon));
                r.put("acc", (double) sp.getFloat("lastAcc", 0f));
                r.put("time", sp.getLong("lastTime", 0L));
            }
        } catch (Exception e) {
            r.put("hasFix", false);
        }
        call.resolve(r);
    }

    @PluginMethod
    public void startWatcher(PluginCall call) {
        try {
            Context c = getContext();
            prefs().edit().putBoolean("enabled", true).apply();
            ContextCompat.startForegroundService(c, new Intent(c, WifiWatchService.class));
            call.resolve();
        } catch (Exception e) {
            call.reject(e.getMessage());
        }
    }

    @PluginMethod
    public void stopWatcher(PluginCall call) {
        Context c = getContext();
        prefs().edit().putBoolean("enabled", false).apply();
        c.stopService(new Intent(c, WifiWatchService.class));
        call.resolve();
    }

    @PluginMethod
    public void testNotification(PluginCall call) {
        WifiWatchService.postReminder(getContext(), "Test reminder", "Using mobile data. Tap to turn on Wi-Fi.");
        call.resolve();
    }

    @PluginMethod
    public void openAppSettings(PluginCall call) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + getContext().getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            call.resolve();
        } catch (Exception e) {
            call.reject(e.getMessage());
        }
    }

    @PluginMethod
    public void requestBatteryExemption(PluginCall call) {
        try {
            String pkg = getContext().getPackageName();
            PowerManager pm = (PowerManager) getContext().getSystemService(Context.POWER_SERVICE);
            JSObject r = new JSObject();
            if (pm != null && pm.isIgnoringBatteryOptimizations(pkg)) {
                r.put("granted", true);
                call.resolve(r);
                return;
            }
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(i);
            r.put("granted", false);
            call.resolve(r);
        } catch (Exception e) {
            call.reject(e.getMessage());
        }
    }
}
