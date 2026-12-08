package com.gacon.gcv2ray;

import android.content.Context;
import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

/** Reads and changes Android's saved Soft AP configuration in the privileged helper. */
final class HotspotConfiguration {
    private HotspotConfiguration() {
    }

    static String access(Context context, String changes) {
        if (Build.VERSION.SDK_INT < 30) return result("unsupported");
        try {
            Object wifi = context.getSystemService(Context.WIFI_SERVICE);
            if (wifi == null) return result("unsupported");
            Class<?> manager = wifi.getClass();
            Object saved = manager.getMethod("getSoftApConfiguration").invoke(wifi);
            if (saved == null) return result("unsupported");
            Class<?> config = Class.forName("android.net.wifi.SoftApConfiguration");
            int security = (Integer) config.getMethod("getSecurityType").invoke(saved);
            String password = (String) config.getMethod("getPassphrase").invoke(saved);
            int band = currentBand(config, saved);

            if (changes == null || changes.isEmpty()) {
                return new JSONObject().put("ok", true)
                        .put("ssid", config.getMethod("getSsid").invoke(saved))
                        .put("password", password == null ? "" : password)
                        .put("security", security).put("band", band)
                        .put("hidden", config.getMethod("isHiddenSsid").invoke(saved)).toString();
            }
            if (Boolean.TRUE.equals(manager.getMethod("isWifiApEnabled").invoke(wifi))) {
                return result("active");
            }

            JSONObject wanted = new JSONObject(changes);
            String ssid = wanted.getString("ssid");
            String passphrase = wanted.getString("password");
            int mode = wanted.getInt("security");
            int selectedBand = wanted.getInt("band");
            boolean hidden = wanted.getBoolean("hidden");
            boolean changeSecurity = security != mode
                    || !(password == null ? "" : password).equals(passphrase);
            if (ssid.trim().isEmpty() || utf8Length(ssid) > 32
                    || (selectedBand != band && selectedBand != 1 && selectedBand != 2)) {
                return result("invalid");
            }
            if (changeSecurity && (mode < 0 || mode > 3
                    || (mode != 0 && (utf8Length(passphrase) < 8 || utf8Length(passphrase) > 63)))) {
                return result("invalid");
            }

            Class<?> builderType = Class.forName("android.net.wifi.SoftApConfiguration$Builder");
            Object builder = builderType.getConstructor(config).newInstance(saved);
            builderType.getMethod("setSsid", String.class).invoke(builder, ssid);
            builderType.getMethod("setHiddenSsid", boolean.class).invoke(builder, hidden);
            if (changeSecurity) {
                builderType.getMethod("setPassphrase", String.class, int.class)
                        .invoke(builder, mode == 0 ? null : passphrase, mode);
            }
            if (selectedBand != band) {
                builderType.getMethod("setBand", int.class).invoke(builder, selectedBand);
            }
            Object next = builderType.getMethod("build").invoke(builder);
            Method set = manager.getMethod("setSoftApConfiguration", config);
            return result(Boolean.TRUE.equals(set.invoke(wifi, next)) ? "" : "unsupported");
        } catch (JSONException ignored) {
            return result("invalid");
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Some ROMs reserve these methods for Settings even when a helper can start tethering.
            return result("unsupported");
        }
    }

    private static int currentBand(Class<?> config, Object saved) {
        try {
            return (Integer) config.getMethod("getBand").invoke(saved);
        } catch (ReflectiveOperationException ignored) {
            return 0; // Older accessors reject a bridged multi-band configuration.
        }
    }

    private static int utf8Length(String value) {
        return value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static String result(String reason) {
        return reason.isEmpty() ? "{\"ok\":true}" : "{\"ok\":false,\"reason\":" + JSONObject.quote(reason) + "}";
    }
}
