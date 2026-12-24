package dev.couch.home;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * Current weather from Open-Meteo (no key). The only thing sent is the device's approximate position, rounded to
 * one decimal place (about 11 km), and only when the location permission has been granted.
 */
final class Weather {
    private static final String TAG = "CouchWeather";
    private static final long FRESH_MS = 30L * 60 * 1000;

    /** Broad kinds of weather, each with a word to show. */
    enum Kind { CLEAR, CLEAR_NIGHT, PARTLY, CLOUD, FOG, RAIN, SNOW, STORM }

    static final class Now {
        /** In the local unit ({@link #fahrenheit}), rounded; {@link #other} is the same reading in the other unit. */
        final int temp, other;
        final boolean fahrenheit;
        final Kind kind;

        Now(double reading, boolean fahrenheit, Kind kind) {
            this.temp = (int) Math.round(reading);
            this.other = (int) Math.round(fahrenheit ? (reading - 32) * 5 / 9 : reading * 9 / 5 + 32);
            this.fahrenheit = fahrenheit;
            this.kind = kind;
        }

        /** Both units, the local one first: "55°F / 13°C". */
        String tempLabel() {
            return fahrenheit ? temp + "°F / " + other + "°C" : temp + "°C / " + other + "°F";
        }

        String word() {
            switch (kind) {
                case CLEAR: case CLEAR_NIGHT: return "CLEAR";
                case PARTLY: return "PARTLY CLOUDY";
                case CLOUD: return "CLOUDY";
                case FOG: return "FOG";
                case RAIN: return "RAIN";
                case SNOW: return "SNOW";
                default: return "STORM";
            }
        }
    }

    private Weather() {}

    /** WMO weather code to icon family. */
    static Kind kindOf(int code, boolean day) {
        if (code == 0 || code == 1) return day ? Kind.CLEAR : Kind.CLEAR_NIGHT;
        if (code == 2) return Kind.PARTLY;
        if (code == 3) return Kind.CLOUD;
        if (code == 45 || code == 48) return Kind.FOG;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return Kind.SNOW;
        if (code >= 95) return Kind.STORM;
        if (code >= 51) return Kind.RAIN;
        return Kind.CLOUD;
    }

    /** Countries that use Fahrenheit day to day. */
    static boolean usesFahrenheit(Locale locale) {
        String c = locale.getCountry();
        return c.equals("US") || c.equals("LR") || c.equals("MM") || c.equals("BS") || c.equals("KY") || c.equals("PW");
    }

    static Now parse(String json, boolean fahrenheit) throws Exception {
        JSONObject cur = new JSONObject(json).getJSONObject("current");
        return new Now(cur.getDouble("temperature_2m"), fahrenheit, kindOf(cur.getInt("weather_code"), cur.optInt("is_day", 1) == 1));
    }

    /** Blocking; call off the main thread. Null when there is no permission, no position or no network. */
    static Now fetch(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences("weather", Context.MODE_PRIVATE);
        boolean f = usesFahrenheit(Locale.getDefault());
        long age = System.currentTimeMillis() - prefs.getLong("at", 0);
        String cached = prefs.getString("json", null);
        if (cached != null && age >= 0 && age < FRESH_MS && prefs.getBoolean("f", f) == f) {
            try {
                return parse(cached, f);
            } catch (Exception ignored) {
                // A cache entry we cannot read is the same as none.
            }
        }
        Location loc = lastKnown(ctx);
        if (loc == null) return null;
        String url = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f"
                        + "&current=temperature_2m,weather_code,is_day&temperature_unit=%s",
                loc.getLatitude(), loc.getLongitude(), f ? "fahrenheit" : "celsius");
        try {
            String json = get(url);
            Now now = parse(json, f);
            prefs.edit().putString("json", json).putLong("at", System.currentTimeMillis()).putBoolean("f", f).apply();
            return now;
        } catch (Exception e) {
            Log.w(TAG, "weather failed: " + e);
            return null;
        }
    }

    private static Location lastKnown(Context ctx) {
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return null;
        }
        LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return null;
        Location best = null;
        for (String provider : lm.getProviders(true)) {
            try {
                Location l = lm.getLastKnownLocation(provider);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            } catch (SecurityException | IllegalArgumentException ignored) {
                // A provider this permission level cannot use; try the next.
            }
        }
        return best;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }
}
