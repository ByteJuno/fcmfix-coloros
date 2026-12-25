package com.kooritea.fcmfix.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** One immutable view of one RemotePreferences read; partial updates are never published. */
public final class ConfigSnapshot {
    public static final String AUTO_ALLOW_FCM = "autoAllowFcm";
    public static final String KEEP_NOTIFICATIONS = "disableAutoCleanNotification";
    public static final String ICE_BOX = "includeIceBoxDisableApp";
    public static final String ADAPTIVE_WIFI_HEARTBEAT = "adaptiveWifiHeartbeat";
    public static final String EXTRA_RESCAN = "config.rescan";
    // Older hooked processes only return manualCount and autoAllow. Version the digest key
    // so an app update can recognize an older comparison format until the next reboot.
    public static final String KEY_DIGEST = "check.configDigest.v1";
    public static final String KEY_SCAN_STATE = "check.fcmScanState";
    public static final int SCAN_IDLE = 0;
    public static final int SCAN_RUNNING = 1;
    public static final int SCAN_READY = 2;
    public static final int SCAN_FAILED = 3;

    /** Apps the user ticked by hand. */
    public final Set<String> allowList;
    /** FCM apps the user unticked while auto-allow is on; they stay out of the automatic set. */
    public final Set<String> excludeList;
    public final Map<String, Boolean> options;

    public ConfigSnapshot(Map<String, ?> values) {
        allowList = packageSet(values, "allowList");
        excludeList = packageSet(values, "excludeList");
        Map<String, Boolean> flags = new HashMap<>();
        for (String key : new String[]{KEEP_NOTIFICATIONS, ICE_BOX, AUTO_ALLOW_FCM, ADAPTIVE_WIFI_HEARTBEAT}) {
            Object value = values.get(key);
            if (value != null && !(value instanceof Boolean)) throw new IllegalArgumentException("Invalid " + key);
            flags.put(key, Boolean.TRUE.equals(value));
        }
        options = Collections.unmodifiableMap(flags);
    }

    public boolean autoAllowFcm() {
        return options.get(AUTO_ALLOW_FCM);
    }

    public boolean adaptiveWifiHeartbeat() {
        return options.get(ADAPTIVE_WIFI_HEARTBEAT);
    }

    public String digest() {
        return digest(allowList, excludeList, autoAllowFcm(),
                options.get(KEEP_NOTIFICATIONS), options.get(ICE_BOX), options.get(ADAPTIVE_WIFI_HEARTBEAT));
    }

    /** Shared by the app and system_server. Only computed for self-checks, off the delivery path. */
    public static String digest(Set<String> allowed, Set<String> excluded, boolean automatic,
                                boolean keepNotifications, boolean iceBox) {
        return digest(allowed, excluded, automatic, keepNotifications, iceBox, false);
    }

    public static String digest(Set<String> allowed, Set<String> excluded, boolean automatic,
                                boolean keepNotifications, boolean iceBox, boolean adaptiveWifiHeartbeat) {
        StringBuilder text = new StringBuilder();
        appendPackages(text, allowed);
        appendPackages(text, excluded);
        text.append(automatic ? '1' : '0')
                .append(keepNotifications ? '1' : '0')
                .append(iceBox ? '1' : '0')
                .append(adaptiveWifiHeartbeat ? '1' : '0');
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void appendPackages(StringBuilder text, Set<String> packages) {
        text.append(packages.size()).append(':');
        for (String name : new TreeSet<>(packages)) text.append(name.length()).append(':').append(name);
    }

    /** Whether a push to this package is let through; fcmPackages are the installed FCM apps. */
    public boolean allows(String packageName, Set<String> fcmPackages) {
        if (packageName == null) return false;
        if (allowList.contains(packageName)) return true;
        return autoAllowFcm() && !excludeList.contains(packageName) && fcmPackages.contains(packageName);
    }

    private static Set<String> packageSet(Map<String, ?> values, String key) {
        Set<String> packages = new HashSet<>();
        Object raw = values.get(key);
        if (raw != null) {
            if (!(raw instanceof Set<?>)) throw new IllegalArgumentException("Invalid " + key);
            for (Object name : (Set<?>) raw) {
                if (!(name instanceof String)) throw new IllegalArgumentException("Invalid package name");
                packages.add((String) name);
            }
        }
        return Collections.unmodifiableSet(packages);
    }
}
