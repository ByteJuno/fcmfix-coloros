package com.kooritea.fcmfix.xposed;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.SystemClock;

import com.kooritea.fcmfix.libxposed.XC_MethodHook;
import com.kooritea.fcmfix.libxposed.XposedBridge;
import com.kooritea.fcmfix.libxposed.XposedHelpers;
import com.kooritea.fcmfix.util.GoogleNetworkCompat;
import com.kooritea.fcmfix.util.GoogleUidCache;
import com.kooritea.fcmfix.util.NightNetworkWhitelist;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.IntUnaryOperator;

import static com.kooritea.fcmfix.xposed.OplusHooks.runHook;

/**
 * ColorOS Battery's GoogleRestrictionController applies POLICY_REJECT_ALL when its
 * Google connectivity probe fails. This intercepts every matching Google UID reject-all
 * write inside Battery's process (com.oplus.athena, shared with Athena), not exclusively that
 * controller's call site. Calls made directly by Settings/TrafficMonitor are outside this process.
 */
public class OplusBatteryNetworkFix extends XposedModule {

    private static final String NETWORK_CONTROL_MANAGER =
            "android.net.OplusNetworkingControlManager";
    private static final String GOOGLE_RESTRICT_CHANGE = "oplus.intent.action.google_restrict_change";
    private static final String EXTRA_RESTRICT_ENABLE = "restrict_enable";
    private static final String USER_CHANGE_GMS_NETWORK_CONTROL = "oplus_user_change_gms_network_control";
    private static final String IGNORE_GMS_USER_SET = "IgnoreGmsUserSet";
    private static final String BATTERY_PACKAGE = "com.oplus.battery";
    private static final String APP_NET_CONTROL_MANAGER = "android.nwpower.OAppNetControlManager";
    private static final int POLICY_REJECT_ALL = 4;
    private static final int POLICY_NONE = 0;
    private static final long[] RELEASE_RETRY_DELAYS_MS = new long[]{1_000L, 3_000L, 10_000L};
    private static final GoogleUidCache GOOGLE_UID_CACHE = new GoogleUidCache(
            GoogleUidCache.DEFAULT_PARTIAL_TTL_MS, GoogleUidCache.DEFAULT_PARTIAL_TTL_MS);
    private static final ScheduledThreadPoolExecutor RELEASE_EXECUTOR =
            new ScheduledThreadPoolExecutor(1, action -> {
                Thread thread = new Thread(action, "FCMFix-battery-release");
                thread.setDaemon(true);
                return thread;
            });
    private static final AtomicBoolean RELEASE_SCHEDULED = new AtomicBoolean();
    private static volatile OplusBatteryNetworkFix instance;

    static {
        RELEASE_EXECUTOR.setRemoveOnCancelPolicy(true);
        RELEASE_EXECUTOR.setKeepAliveTime(30, TimeUnit.SECONDS);
        RELEASE_EXECUTOR.allowCoreThreadTimeOut(true);
    }

    static final class ReleaseResult {
        final int verified;
        final int released;
        final int stillRestricted;

        ReleaseResult(int verified, int released, int stillRestricted) {
            this.verified = verified;
            this.released = released;
            this.stillRestricted = stillRestricted;
        }
    }

    public OplusBatteryNetworkFix(ClassLoader classLoader) {
        super(classLoader);
        instance = this;
        runHook("Oplus Battery GMS network policy", this::startHookGoogleNetworkPolicy);
        runHook("Oplus Battery Google restrict broadcast", this::startHookGoogleRestrictBroadcast);
        runHook("Oplus Battery GMS user-change flag", this::startHookIgnoredUserChange);
        runHook("Oplus Battery deep-sleep network whitelist", this::startHookDeepSleepNetworkWhitelist);
    }

    static void onBatteryContextReady() {
        OplusBatteryNetworkFix active = instance;
        if (active == null || !RELEASE_SCHEDULED.compareAndSet(false, true)) return;
        active.scheduleStartupRelease(0);
    }

    private void scheduleStartupRelease(int attempt) {
        if (attempt >= RELEASE_RETRY_DELAYS_MS.length) return;
        long delayMs = RELEASE_RETRY_DELAYS_MS[attempt];
        RELEASE_EXECUTOR.schedule(() -> {
            if (!releaseExistingRestrictions() && attempt + 1 < RELEASE_RETRY_DELAYS_MS.length) {
                scheduleStartupRelease(attempt + 1);
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    private boolean releaseExistingRestrictions() {
        if (context == null) return false;
        if (!batteryIgnoresGmsUserSet()) {
            logOnce("Oplus Battery startup release skipped (IgnoreGmsUserSet=false)");
            return true;
        }
        try {
            Class<?> managerClass = XposedHelpers.findClassIfExists(NETWORK_CONTROL_MANAGER, classLoader);
            if (managerClass == null) return true;
            Object manager = XposedHelpers.callStaticMethod(managerClass, "getOplusNetworkingControlManager");
            if (manager == null) return false;
            PackageManager pm = context.getPackageManager();
            ReleaseResult result = releaseStalePolicies(
                    GoogleUidCache.PACKAGES,
                    name -> lookupUid(pm, name),
                    uid -> readPolicy(manager, uid),
                    (uid, policy) -> writePolicy(manager, uid, policy));
            if (result.verified + result.released + result.stillRestricted == 0) {
                return false;
            }
            printLog("Oplus Battery startup Google policy check: verified=" + result.verified
                    + ", released=" + result.released
                    + ", stillRestricted=" + result.stillRestricted,
                    result.released > 0 || result.stillRestricted > 0);
            return true;
        } catch (Throwable error) {
            logOnce("Oplus Battery startup policy check failed: " + error);
            return false;
        }
    }

    static ReleaseResult releaseStalePolicies(List<String> packages,
                                              GoogleUidCache.UidLookup uidLookup,
                                              IntUnaryOperator getPolicy,
                                              BiConsumer<Integer, Integer> setPolicy) {
        int verified = 0;
        int released = 0;
        int stillRestricted = 0;
        for (String name : packages) {
            int uid = uidLookup.getPackageUid(name);
            if (uid < 0) continue;
            int policy = getPolicy.applyAsInt(uid);
            if (policy == POLICY_REJECT_ALL) {
                setPolicy.accept(uid, POLICY_NONE);
                int after = getPolicy.applyAsInt(uid);
                if (after == POLICY_NONE) {
                    released++;
                } else if (after == POLICY_REJECT_ALL) {
                    stillRestricted++;
                }
            } else if (policy == POLICY_NONE) {
                verified++;
            }
        }
        return new ReleaseResult(verified, released, stillRestricted);
    }

    private static int readPolicy(Object manager, int uid) {
        Object policy = XposedHelpers.callMethod(manager, "getUidPolicy", uid);
        return policy instanceof Integer ? (Integer) policy : -1;
    }

    private static void writePolicy(Object manager, int uid, int policy) {
        XposedHelpers.callMethod(manager, "setUidPolicy", uid, policy);
    }

    private static int lookupUid(PackageManager pm, String packageName) {
        try {
            return pm.getPackageUid(packageName, 0);
        } catch (PackageManager.NameNotFoundException ignored) {
            return -1;
        }
    }

    /**
     * Battery deep sleep cuts the network for everything except its whitelists, which keep
     * HeyTap push (com.heytap.mcs), VoWiFi, P2P and opted-in IM apps online. Give the GMS UID
     * (shared with GSF) the same treatment so FCM is not the only push channel dropped at night.
     * Hook the cross-jar manager call used by both ColorOS 16 and 17, after all whitelist
     * builders. ColorOS 16 has no addPkgWhiteArray/addUidWhiteArray, and ColorOS 17's private
     * builders may be inlined. The system_server hook remains a second boundary check.
     */
    private void startHookDeepSleepNetworkWhitelist() {
        Class<?> managerClass = XposedHelpers.findClassIfExists(APP_NET_CONTROL_MANAGER, classLoader);
        if (managerClass == null) throw new NoClassDefFoundError(APP_NET_CONTROL_MANAGER);

        int hooks = 0;
        for (Method method : managerClass.getDeclaredMethods()) {
            if (!GoogleNetworkCompat.isNetworkWhitelist(method)) continue;
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if ((Integer) param.args[1] == 1
                            || !(param.args[0] instanceof java.util.List) || context == null) return;
                    int uid;
                    try {
                        uid = context.getPackageManager().getPackageUid(GoogleUidCache.GMS_PACKAGE, 0);
                    } catch (PackageManager.NameNotFoundException e) {
                        return;
                    }
                    if (uid < 0) return;
                    java.util.List<Object> whitelist =
                            NightNetworkWhitelist.withUid((java.util.List<?>) param.args[0], uid);
                    if (whitelist == null) return;
                    param.args[0] = whitelist;
                    printLog("Oplus Battery deep-sleep network whitelist: GMS uid=" + uid, true);
                }
            });
            hooks++;
            printLog("Oplus Battery deep-sleep whitelist hook active: " + method);
        }
        if (hooks == 0) throw new NoSuchMethodError(APP_NET_CONTROL_MANAGER + "#networkDisableWhiteList(List,int): int");
    }

    /**
     * GoogleRestrictionController skips packages flagged in oplus_user_change_gms_network_control,
     * so a stale reject-all from an older UI survives every boot. When the battery APK declares
     * IgnoreGmsUserSet=true (ColorOS 17), Traffic Monitor hides these toggles and refuses user
     * changes, so the flag can no longer reflect a user choice. Only then report it as unset,
     * letting the controller rewrite the policy (which the hook above turns into POLICY_NONE).
     */
    private void startHookIgnoredUserChange() {
        Class<?> global = XposedHelpers.findClass("android.provider.Settings$Global", classLoader);
        int hooks = 0;
        for (Method method : global.getDeclaredMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (!"getInt".equals(method.getName()) || parameters.length < 2
                    || parameters[1] != String.class) {
                continue;
            }
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!USER_CHANGE_GMS_NETWORK_CONTROL.equals(param.args[1])
                            || !batteryIgnoresGmsUserSet()) {
                        return;
                    }
                    param.setResult(0);
                    logOnce("Oplus Battery ignores stale GMS user-change flag (IgnoreGmsUserSet)");
                }
            });
            hooks++;
        }
        if (hooks == 0) throw new NoSuchMethodError("Settings.Global#getInt(ContentResolver,String...)");
        printLog("Oplus Battery GMS user-change hooks active: " + hooks);
    }

    private static volatile Boolean ignoresGmsUserSet;

    /**
     * True when Traffic Monitor hides the Google network toggles, so no Google network
     * policy can come from the user. Lookup failures are not cached.
     */
    static boolean batteryIgnoresGmsUserSet() {
        Boolean cached = ignoresGmsUserSet;
        if (cached != null) return cached;
        if (context == null) return false;
        boolean ignores;
        try {
            android.os.Bundle metaData = context.getPackageManager()
                    .getApplicationInfo(BATTERY_PACKAGE, PackageManager.GET_META_DATA).metaData;
            Object value = metaData == null ? null : metaData.get(IGNORE_GMS_USER_SET);
            // Traffic Monitor compares the value's string form with "true".
            ignores = value != null && "true".equals(value.toString());
        } catch (Throwable e) {
            printLog("Cannot read " + IGNORE_GMS_USER_SET + ": " + e.getMessage());
            return false;
        }
        ignoresGmsUserSet = ignores;
        return ignores;
    }

    /**
     * The same failed Google probe also broadcasts google_restrict_change. On ColorOS 17
     * system_server then downgrades GMS wakeup alarms (OplusGoogleAlarmRestrict) and puts
     * Google packages in the RARE standby bucket, so the FCM heartbeat/reconnect stops in
     * Doze. Clear only the restrict_enable=true flag; list updates pass through unchanged.
     */
    private void startHookGoogleRestrictBroadcast() {
        Class<?> contextImpl = XposedHelpers.findClass("android.app.ContextImpl", classLoader);
        int hooks = 0;
        for (Method method : contextImpl.getDeclaredMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (!method.getName().startsWith("sendBroadcast")
                    || parameters.length == 0 || parameters[0] != Intent.class) {
                continue;
            }
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Intent intent = (Intent) param.args[0];
                    if (intent == null || !GOOGLE_RESTRICT_CHANGE.equals(intent.getAction())
                            || !intent.getBooleanExtra(EXTRA_RESTRICT_ENABLE, false)) {
                        return;
                    }
                    intent.putExtra(EXTRA_RESTRICT_ENABLE, false);
                    printLog("Oplus Battery Google restrict broadcast cleared", true);
                }
            });
            hooks++;
        }
        if (hooks == 0) throw new NoSuchMethodError("ContextImpl#sendBroadcast(Intent...)");
        printLog("Oplus Battery Google restrict broadcast hooks active: " + hooks);
    }

    private void startHookGoogleNetworkPolicy() {
        Class<?> managerClass = XposedHelpers.findClassIfExists(
                NETWORK_CONTROL_MANAGER, classLoader);
        if (managerClass == null) {
            throw new NoClassDefFoundError(NETWORK_CONTROL_MANAGER);
        }

        int hooks = 0;
        for (Method method : managerClass.getDeclaredMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (!"setUidPolicy".equals(method.getName())
                    || parameters.length != 2
                    || parameters[0] != int.class
                    || parameters[1] != int.class) {
                continue;
            }

            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    int uid = (Integer) param.args[0];
                    int policy = (Integer) param.args[1];
                    if (policy != POLICY_REJECT_ALL || !isGoogleNetworkUid(uid)) {
                        return;
                    }

                    // Let the original method clear any stale reject-all state in netd.
                    param.args[1] = POLICY_NONE;
                    printLog("Oplus Battery GMS network reject bypass: uid=" + uid, true);
                }
            });
            hooks++;
            printLog("Oplus Battery network hook active: " + method);
        }

        if (hooks == 0) {
            throw new NoSuchMethodError(NETWORK_CONTROL_MANAGER + "#setUidPolicy(int,int)");
        }
    }

    private boolean isGoogleNetworkUid(int uid) {
        if (context == null) {
            printLog("Oplus Battery network hook skipped before context initialization");
            return false;
        }

        PackageManager packageManager = context.getPackageManager();
        return GOOGLE_UID_CACHE.isGoogleNetworkUid(
                uid, name -> lookupUid(packageManager, name), SystemClock.elapsedRealtime());
    }
}
