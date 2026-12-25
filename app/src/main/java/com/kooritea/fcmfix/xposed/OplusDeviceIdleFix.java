package com.kooritea.fcmfix.xposed;

import android.app.PendingIntent;

import com.kooritea.fcmfix.libxposed.XC_MethodHook;
import com.kooritea.fcmfix.libxposed.XposedBridge;
import com.kooritea.fcmfix.libxposed.XposedHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import static com.kooritea.fcmfix.xposed.OplusHooks.describeMethod;
import static com.kooritea.fcmfix.xposed.OplusHooks.runHook;

/** Restores only the Google entries omitted by the ColorOS CN regional Doze list. */
public class OplusDeviceIdleFix extends XposedModule {

    private static final String OPLUS_DEVICE_IDLE_HELPER =
            "com.android.server.OplusDeviceIdleHelper";
    private static final String OPLUS_GOOGLE_RESTRICTION_HELPER =
            "com.android.server.OplusGoogleRestrictionHelper";
    private static final String OPLUS_GOOGLE_ALARM_RESTRICT =
            "com.android.server.alarm.OplusGoogleAlarmRestrict";
    private static final String OPLUS_DEEP_SLEEP_HELPER =
            "com.android.server.alarm.OplusDeepSleepHelper";
    private static final String[] GOOGLE_DOZE_PACKAGES = new String[]{
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.vending"
    };

    public OplusDeviceIdleFix(ClassLoader classLoader) {
        super(classLoader);
        runHook("Doze whitelist", this::startHook);
        runHook("Google alarm restrict", this::startHookGoogleAlarmRestrict);
        runHook("Google alarm type restore", this::startHookGoogleAlarmTypeRestore);
        runHook("deep-sleep alarm", this::startHookDeepSleepAlarm);
    }

    /**
     * Backup for when OplusGoogleRestrictionHelper#isGoogleRestrct() is inlined by ART:
     * restore original wakeup alarm types (1/3 -> 0/2) and statsTag right at
     * OplusGoogleAlarmRestrict#updateGoogleAlarmTypeAndTag(Alarm).
     */
    private void startHookGoogleAlarmTypeRestore() throws Throwable {
        Class<?> restrictClass = XposedHelpers.findClassIfExists(OPLUS_GOOGLE_ALARM_RESTRICT, classLoader);
        if (restrictClass == null) {
            throw new OplusHooks.NotApplicable("固件不包含 OplusGoogleAlarmRestrict");
        }
        Class<?> alarmClass = XposedHelpers.findClassIfExists("com.android.server.alarm.Alarm", classLoader);
        if (alarmClass == null) {
            throw new OplusHooks.NotApplicable("固件不包含独立的 Alarm 类");
        }
        final Field type = alarmClass.getDeclaredField("type");
        final Field wakeup = alarmClass.getDeclaredField("wakeup");
        final Field operation = alarmClass.getDeclaredField("operation");
        final Field listenerTag = alarmClass.getDeclaredField("listenerTag");
        final Field statsTag = alarmClass.getDeclaredField("statsTag");
        for (Field field : new Field[]{type, wakeup, operation, listenerTag, statsTag}) {
            field.setAccessible(true);
        }
        final Method makeTag = XposedHelpers.findMethodExact(
                alarmClass, "makeTag", PendingIntent.class, String.class, int.class);
        Method updateAlarm = XposedHelpers.findMethodExact(
                restrictClass, "updateGoogleAlarmTypeAndTag", alarmClass);
        XposedBridge.hookMethod(updateAlarm, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Object alarm = param.args[0];
                try {
                    if (alarm != null && wakeup.getBoolean(alarm)) {
                        int currentType = type.getInt(alarm);
                        if (currentType == 1 || currentType == 3) {
                            int restoredType = currentType - 1;
                            Object restoredTag = makeTag.invoke(
                                    null, operation.get(alarm), listenerTag.get(alarm), restoredType);
                            type.setInt(alarm, restoredType);
                            statsTag.set(alarm, restoredTag);
                            printLog("Oplus Google wakeup alarm restored: type "
                                    + currentType + " -> " + restoredType, true);
                        }
                    }
                } catch (Throwable e) {
                    logOnce("Google alarm type restore failed: " + e);
                }
                param.setResult(null);
            }
        });
        printLog("Oplus Google alarm type restore hook active: " + describeMethod(updateAlarm));
    }

    /**
     * During battery deep sleep, alarms matching a network rule are held until the network is
     * restored. The battery hook keeps GMS on the deep-sleep network whitelist (like HeyTap
     * push), so its alarms must not wait for a restore that it does not need.
     */
    private void startHookDeepSleepAlarm() {
        Class<?> helperClass = XposedHelpers.findClassIfExists(OPLUS_DEEP_SLEEP_HELPER, classLoader);
        if (helperClass == null) throw new NoClassDefFoundError(OPLUS_DEEP_SLEEP_HELPER);

        int hooks = 0;
        for (Method method : helperClass.getDeclaredMethods()) {
            String name = method.getName();
            if ((!"filterDeepSleepAlarm".equals(name) && !"ruleMatchDeepSleepAlarm".equals(name))
                    || method.getReturnType() != boolean.class || method.getParameterTypes().length != 1) {
                continue;
            }
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args[0] == null) return;
                    Object packageName = XposedHelpers.getObjectField(param.args[0], "packageName");
                    if (GOOGLE_DOZE_PACKAGES[0].equals(packageName) || GOOGLE_DOZE_PACKAGES[1].equals(packageName)) {
                        param.setResult(false);
                    }
                }
            });
            hooks++;
            printLog("Oplus deep-sleep alarm hook active: " + describeMethod(method));
        }
        if (hooks == 0) throw new NoSuchMethodError(OPLUS_DEEP_SLEEP_HELPER + "#filterDeepSleepAlarm");
    }

    /**
     * ColorOS 17 OplusGoogleAlarmRestrict turns GMS *_WAKEUP alarms into non-wakeup ones
     * while this helper reports Google as restricted, which stalls the FCM heartbeat in
     * Doze. The battery-side hook clears the source broadcast; this covers a missing
     * battery scope. Reporting "not restricted" also restores already-downgraded alarms.
     */
    private void startHookGoogleAlarmRestrict() {
        Class<?> helperClass = XposedHelpers.findClassIfExists(
                OPLUS_GOOGLE_RESTRICTION_HELPER, classLoader);
        if (helperClass == null) throw new NoClassDefFoundError(OPLUS_GOOGLE_RESTRICTION_HELPER);

        int hooks = 0;
        for (Method method : helperClass.getDeclaredMethods()) {
            if (!"isGoogleRestrct".equals(method.getName())
                    || method.getParameterTypes().length != 0
                    || method.getReturnType() != boolean.class) {
                continue;
            }
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    param.setResult(false);
                }
            });
            hooks++;
            printLog("Oplus Google alarm restriction hook active: " + describeMethod(method));
        }
        if (hooks == 0) throw new NoSuchMethodError(OPLUS_GOOGLE_RESTRICTION_HELPER + "#isGoogleRestrct");
    }

    private void startHook() {
        Class<?> helperClass = XposedHelpers.findClassIfExists(
                OPLUS_DEVICE_IDLE_HELPER, classLoader);
        if (helperClass == null) {
            throw new NoClassDefFoundError(OPLUS_DEVICE_IDLE_HELPER);
        }

        int whitelistHooks = 0;
        int restrictSwitchHooks = 0;
        for (Method method : helperClass.getDeclaredMethods()) {
            // getNewWhiteList is a short private helper and may be inlined into updateWhiteList;
            // whiteListChangedHandle receives the same list and is too large to inline.
            if ("getNewWhiteList".equals(method.getName())
                    || "whiteListChangedHandle".equals(method.getName())) {
                final boolean before = "whiteListChangedHandle".equals(method.getName());
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (before) restoreGoogleEntries(findListArgument(param.args));
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (before) return;
                        List<String> whiteList = findListArgument(param.args);
                        if (whiteList == null && param.getResult() instanceof List) {
                            whiteList = (List<String>) param.getResult();
                        }
                        restoreGoogleEntries(whiteList);
                    }
                });
                whitelistHooks++;
                printLog("Oplus Doze whitelist hook active: " + describeMethod(method));
            } else if ("getGoogleRestrictSwitch".equals(method.getName())
                    && (method.getReturnType() == boolean.class
                    || method.getReturnType() == Boolean.class)) {
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        param.setResult(false);
                    }
                });
                restrictSwitchHooks++;
                printLog("Oplus Doze Google restriction hook active: " + describeMethod(method));
            }
        }
        if (whitelistHooks == 0) throw new NoSuchMethodError("getNewWhiteList/whiteListChangedHandle");
        if (restrictSwitchHooks == 0) {
            printLog("OplusDeviceIdleHelper#getGoogleRestrictSwitch not found");
        }
    }

    private void restoreGoogleEntries(List<String> whiteList) {
        if (whiteList == null) return;
        for (String packageName : GOOGLE_DOZE_PACKAGES) {
            if (!whiteList.contains(packageName)) {
                whiteList.add(packageName);
                printLog("Oplus Doze whitelist restored: " + packageName, true);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> findListArgument(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof List) return (List<String>) arg;
        }
        return null;
    }
}
