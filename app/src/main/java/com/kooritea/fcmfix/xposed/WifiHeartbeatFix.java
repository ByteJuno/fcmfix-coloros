package com.kooritea.fcmfix.xposed;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.SystemClock;

import com.kooritea.fcmfix.libxposed.XC_MethodHook;
import com.kooritea.fcmfix.libxposed.XposedBridge;
import com.kooritea.fcmfix.libxposed.XposedHelpers;
import com.kooritea.fcmfix.util.ConfigSnapshot;
import com.kooritea.fcmfix.util.WifiHeartbeatPolicy;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;

import static com.kooritea.fcmfix.xposed.OplusHooks.describeMethod;
import static com.kooritea.fcmfix.xposed.OplusHooks.runHook;

/**
 * Tightens GMS's {@code GCM_HB_ALARM} delivery window on Wi-Fi sessions that exhibit repeated
 * silent NAT/proxy connection aging, without requiring GMS scope or SSID/location permissions.
 * Opt-in via {@link ConfigSnapshot#ADAPTIVE_WIFI_HEARTBEAT}.
 */
public class WifiHeartbeatFix extends XposedModule {
    private static final String POWER_MANAGER_SERVICE = "com.android.server.power.PowerManagerService";
    private static final String ALARM_MANAGER_SERVICE = "com.android.server.alarm.AlarmManagerService";
    private static final String ALARM_CLASS = "com.android.server.alarm.Alarm";

    private static volatile WifiHeartbeatFix instance;

    private final WifiHeartbeatPolicy policy = new WifiHeartbeatPolicy();
    private final LinkedHashSet<Long> activeWifiHandles = new LinkedHashSet<>();
    private long primaryWifiHandle = 0L;
    private volatile boolean networkCallbackRegistered = false;

    public WifiHeartbeatFix(ClassLoader classLoader) {
        super(classLoader);
        instance = this;
        runHook("Wi-Fi heartbeat wakelock", this::startWakeLockHook);
        runHook("Wi-Fi heartbeat alarm", this::startAlarmHook);
    }

    static void onConfigUpdated(ConfigSnapshot snapshot) {
        WifiHeartbeatFix active = instance;
        if (active == null || snapshot == null) return;
        boolean enabled = snapshot.adaptiveWifiHeartbeat();
        boolean changed = active.policy.isEnabled() != enabled;
        active.policy.setEnabled(enabled, SystemClock.elapsedRealtime());
        if (enabled) {
            active.ensureNetworkCallbackRegistered();
        }
        if (changed) {
            printLog("Adaptive Wi-Fi FCM heartbeat " + (enabled ? "enabled" : "disabled"));
        }
    }

    static String statusSummary() {
        WifiHeartbeatFix active = instance;
        if (active == null || !active.policy.isEnabled()) return "off";
        return "on(tier=" + active.policy.currentTier() + ")";
    }

    // Runs under the host system UID; the APK manifest does not govern this call.
    @SuppressLint("MissingPermission")
    private void ensureNetworkCallbackRegistered() {
        if (networkCallbackRegistered) return;
        Context sysContext = context;
        if (sysContext == null || sysContext.checkSelfPermission(android.Manifest.permission.ACCESS_NETWORK_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        synchronized (this) {
            if (networkCallbackRegistered) return;
            try {
                ConnectivityManager cm = sysContext.getSystemService(ConnectivityManager.class);
                if (cm == null) return;
                // Seed current Wi-Fi network immediately so toggling on while connected works right away.
                Network active = cm.getActiveNetwork();
                if (active != null) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                    if (caps != null
                            && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                            && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        updateWifiNetworks(active.getNetworkHandle(), true);
                    }
                }
                // NET_CAPABILITY_NOT_VPN is included by default in Builder, so handles stay stable
                // across TUN/TProxy restarts.
                NetworkRequest request = new NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build();
                cm.registerNetworkCallback(request, new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onAvailable(Network network) {
                        updateWifiNetworks(network.getNetworkHandle(), true);
                    }

                    @Override
                    public void onLost(Network network) {
                        updateWifiNetworks(network.getNetworkHandle(), false);
                    }
                });
                networkCallbackRegistered = true;
                printLog("Adaptive Wi-Fi FCM heartbeat network monitor active");
            } catch (Throwable error) {
                logOnce("Wi-Fi heartbeat network callback deferred: " + error.getMessage());
            }
        }
    }

    private void updateWifiNetworks(long handle, boolean available) {
        if (handle == 0L) return;
        long selected;
        synchronized (activeWifiHandles) {
            if (available) {
                activeWifiHandles.add(handle);
                if (primaryWifiHandle == 0L) {
                    primaryWifiHandle = handle;
                }
            } else {
                activeWifiHandles.remove(handle);
                if (primaryWifiHandle == handle) {
                    primaryWifiHandle = activeWifiHandles.isEmpty()
                            ? 0L : activeWifiHandles.iterator().next();
                }
            }
            selected = primaryWifiHandle;
        }
        policy.onWifiChanged(selected, SystemClock.elapsedRealtime());
    }

    private void startWakeLockHook() throws OplusHooks.NotApplicable {
        Class<?> pmsClass = XposedHelpers.findClassIfExists(POWER_MANAGER_SERVICE, classLoader);
        if (pmsClass == null) {
            throw new NoClassDefFoundError(POWER_MANAGER_SERVICE);
        }
        int hooked = 0;
        for (Method method : pmsClass.getDeclaredMethods()) {
            if (!"acquireWakeLockInternal".equals(method.getName())) continue;
            Class<?>[] types = method.getParameterTypes();
            final int tagIdx = findNthParameter(types, String.class, 0);
            final int pkgIdx = findNthParameter(types, String.class, 1);
            if (tagIdx < 0 || pkgIdx < 0) continue;

            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!policy.isEnabled()) return;
                    Object rawTag = param.args[tagIdx];
                    if (!(rawTag instanceof String)) return;
                    String tag = (String) rawTag;
                    if (tag.length() < 8 || tag.charAt(0) != 'G') return;
                    if (!WifiHeartbeatPolicy.GMS_PACKAGE.equals(param.args[pkgIdx])) return;

                    if (!networkCallbackRegistered) ensureNetworkCallbackRegistered();
                    int newTier = policy.onGmsWakeLockAcquired(tag, SystemClock.elapsedRealtime());
                    if (newTier != WifiHeartbeatPolicy.TIER_NONE) {
                        printLog("Wi-Fi silent connection aging confirmed; tightened FCM heartbeat to tier "
                                + newTier, true);
                    }
                }
            });
            hooked++;
            printLog("Wi-Fi heartbeat wakelock hook active: " + describeMethod(method));
        }
        if (hooked == 0) {
            if (Build.VERSION.SDK_INT < 34) {
                throw new OplusHooks.NotApplicable("当前固件未找到兼容的 acquireWakeLockInternal，跳过 Wi-Fi 自适应心跳");
            }
            throw new NoSuchMethodError(POWER_MANAGER_SERVICE + "#acquireWakeLockInternal");
        }
    }

    private void startAlarmHook() throws Throwable {
        Class<?> amsClass = XposedHelpers.findClassIfExists(ALARM_MANAGER_SERVICE, classLoader);
        Class<?> alarmClass = XposedHelpers.findClassIfExists(ALARM_CLASS, classLoader);
        if (amsClass == null || alarmClass == null) {
            throw new OplusHooks.NotApplicable("Android 12 以下没有独立 AlarmManagerService 类，跳过 Wi-Fi 自适应心跳");
        }

        final Field packageNameField;
        final Field listenerTagField;
        final Field origWhenField;
        final Field windowLengthField;
        final Field whenElapsedField;
        final Field maxWhenElapsedField;
        final Method setImplLocked;
        try {
            packageNameField = alarmClass.getDeclaredField("packageName");
            listenerTagField = alarmClass.getDeclaredField("listenerTag");
            origWhenField = alarmClass.getDeclaredField("origWhen");
            windowLengthField = alarmClass.getDeclaredField("windowLength");
            whenElapsedField = alarmClass.getDeclaredField("mWhenElapsed");
            maxWhenElapsedField = alarmClass.getDeclaredField("mMaxWhenElapsed");
            setImplLocked = XposedHelpers.findMethodExact(amsClass, "setImplLocked", alarmClass);
        } catch (NoSuchFieldException | NoSuchMethodError e) {
            if (Build.VERSION.SDK_INT < 34) {
                throw new OplusHooks.NotApplicable("当前固件 Alarm 结构不同，跳过 Wi-Fi 自适应心跳");
            }
            throw e;
        }
        for (Field f : new Field[]{
                packageNameField, listenerTagField, origWhenField, windowLengthField,
                whenElapsedField, maxWhenElapsedField
        }) {
            f.setAccessible(true);
        }

        // Optional on Android 12-13; present on Android 14+/ColorOS 16-17.
        final Field policyWhenField = findDeclaredFieldIfExists(alarmClass, "mPolicyWhenElapsed");
        final Field requesterIdxField = findDeclaredFieldIfExists(alarmClass, "REQUESTER_POLICY_INDEX");
        final int requesterIndex;
        if (policyWhenField != null && requesterIdxField != null) {
            policyWhenField.setAccessible(true);
            requesterIdxField.setAccessible(true);
            requesterIndex = requesterIdxField.getInt(null);
        } else {
            requesterIndex = -1;
        }

        XposedBridge.hookMethod(setImplLocked, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                if (!policy.isEnabled()) return;
                Object alarm = param.args[0];
                if (alarm == null) return;
                try {
                    if (!WifiHeartbeatPolicy.TAG_HB_ALARM.equals(listenerTagField.get(alarm))) return;
                    if (!WifiHeartbeatPolicy.GMS_PACKAGE.equals(packageNameField.get(alarm))) return;

                    if (!networkCallbackRegistered) ensureNetworkCallbackRegistered();
                    long now = SystemClock.elapsedRealtime();
                    long requestedWhen = whenElapsedField.getLong(alarm);
                    long currentWindow = windowLengthField.getLong(alarm);
                    WifiHeartbeatPolicy.AlarmAdjustment adj =
                            policy.onHeartbeatAlarmScheduled(now, requestedWhen, currentWindow);
                    if (adj == null) return;

                    origWhenField.setLong(alarm, adj.whenElapsed);
                    if (policyWhenField != null && requesterIndex >= 0) {
                        Object policyWhenObj = policyWhenField.get(alarm);
                        if (policyWhenObj instanceof long[]) {
                            long[] policyWhen = (long[]) policyWhenObj;
                            if (requesterIndex < policyWhen.length) {
                                policyWhen[requesterIndex] = adj.whenElapsed;
                            }
                        }
                    }
                    windowLengthField.setLong(alarm, adj.windowLength);
                    whenElapsedField.setLong(alarm, adj.whenElapsed);
                    maxWhenElapsedField.setLong(alarm, adj.maxWhenElapsed);
                    printLog("Clamped Wi-Fi GCM_HB_ALARM to +" + ((adj.whenElapsed - now) / 1000L)
                            + "s (window " + (adj.windowLength / 1000L) + "s)", true);
                } catch (Throwable error) {
                    logOnce("Wi-Fi heartbeat alarm clamp failed: " + error);
                }
            }
        });
        printLog("Wi-Fi heartbeat alarm hook active: " + describeMethod(setImplLocked));
    }

    private static Field findDeclaredFieldIfExists(Class<?> clazz, String name) {
        try {
            return clazz.getDeclaredField(name);
        } catch (NoSuchFieldException ignored) {
            return null;
        }
    }

    private static int findNthParameter(Class<?>[] types, Class<?> target, int ordinal) {
        int seen = 0;
        for (int i = 0; i < types.length; i++) {
            if (types[i] == target) {
                if (seen == ordinal) return i;
                seen++;
            }
        }
        return -1;
    }
}
