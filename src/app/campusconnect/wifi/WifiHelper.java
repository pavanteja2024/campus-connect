package app.campusconnect.wifi;

import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

/** Turning Wi-Fi on and joining the college network, as far as Android lets a normal app do it. */
class WifiHelper {
    private final WifiManager wm;

    WifiHelper(Context c) {
        wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    boolean isOn() {
        return wm.isWifiEnabled();
    }

    /** Android 10 and above only allow the user to switch Wi-Fi on, so open the small panel for it. */
    static Intent switchScreen() {
        return new Intent(Build.VERSION.SDK_INT >= 29 ? "android.settings.panel.action.WIFI" : Settings.ACTION_WIFI_SETTINGS);
    }

    /**
     * Asks Android to join this open network whenever it is in range (Android 10+). The user allows it once.
     * Called by name because we compile against an older SDK.
     */
    String suggest(String name) {
        if (Build.VERSION.SDK_INT < 29 || name.isEmpty()) return "not used";
        try {
            Class<?> b = Class.forName("android.net.wifi.WifiNetworkSuggestion$Builder");
            Object builder = b.getConstructor().newInstance();
            b.getMethod("setSsid", String.class).invoke(builder, name);
            List<Object> list = new ArrayList<Object>();
            list.add(b.getMethod("build").invoke(builder));
            int code = (Integer) WifiManager.class.getMethod("addNetworkSuggestions", List.class).invoke(wm, list);
            return code == 0 ? "asked" : code == 3 ? "already asked" : code == 2 ? "not allowed by user" : "error " + code;
        } catch (Exception e) {
            return "error " + e;
        }
    }

    /** Forgets the names this app asked for earlier. Networks the user saved are not touched. */
    void withdraw() {
        if (Build.VERSION.SDK_INT < 29) return;
        try {
            WifiManager.class.getMethod("removeNetworkSuggestions", List.class).invoke(wm, new ArrayList<Object>());
        } catch (Exception ignored) {
        }
    }
}
