package com.kooritea.fcmfix.xposed;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.UserManager;

import com.kooritea.fcmfix.libxposed.XposedHelpers;
import com.kooritea.fcmfix.util.HookStatus;
import com.kooritea.fcmfix.util.TargetUids;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Reflection helpers shared by the ColorOS system_server hooks. */
final class OplusHooks {
    /** Hook groups installed in this process; reported to the module app on request. */
    static final HookStatus STATUS = new HookStatus();

    private OplusHooks() {
    }

    interface HookAction {
        void run() throws Throwable;
    }

    /** Only for a positively identified firmware variant without the relevant restriction. */
    static final class NotApplicable extends Exception {
        NotApplicable(String reason) {
            super(reason);
        }
    }

    /**
     * Installs one hook group; a firmware mismatch is logged and leaves the system behavior.
     * A group must throw when nothing hooked. A known absent feature uses NotApplicable;
     * unknown classes/signatures and installation errors remain failures.
     */
    static void runHook(String name, HookAction action) {
        try {
            action.run();
            STATUS.recordActive(name);
        } catch (NotApplicable e) {
            STATUS.recordSkipped(name, e.getMessage());
            XposedModule.printLog("hook not applicable " + name + ": " + e.getMessage());
        } catch (Throwable e) {
            String reason = e.getClass().getSimpleName() + ": " + e.getMessage();
            STATUS.recordFailed(name, reason);
            XposedModule.printLog("hook error " + name + ": " + reason);
        }
    }

    /** Cached hidden API: PackageManager#getPackageUidAsUser(String, int). */
    private static volatile boolean sPackageUidAsUserChecked;
    private static volatile Method sPackageUidAsUserMethod;

    /** Primary-user (user 0) UID; use resolveTargetUids for cross-user FCM delivery. */
    static int getTargetUidFromPackageName(String packageName) {
        if (packageName != null && XposedModule.context != null) {
            try {
                return XposedModule.context.getPackageManager().getPackageUid(packageName, 0);
            } catch (PackageManager.NameNotFoundException e) {
                XposedModule.printLog("error: Package not found: " + packageName);
            }
        }
        return -1;
    }

    /**
     * Resolves the target UID(s) for a package. A concrete {@code userId >= 0} (e.g. 0 for
     * primary or 999 for ColorOS MultiApp) resolves only that user's UID; {@code userId < 0}
     * (e.g. USER_ALL / unknown) resolves every installed user with primary first.
     */
    static int[] resolveTargetUids(String packageName, int userId) {
        if (packageName == null || XposedModule.context == null) return new int[0];
        return TargetUids.resolve(
                userId,
                u -> lookupPackageUidForUser(packageName, u),
                OplusHooks::allUserIds);
    }

    private static int lookupPackageUidForUser(String packageName, int userId) {
        if (userId == 0) return getTargetUidFromPackageName(packageName);
        if (XposedModule.context == null) return -1;
        Method method = packageUidAsUserMethod();
        if (method == null) {
            // Hidden API absent on this build: fall back to computing the shared appId in userId.
            int primary = getTargetUidFromPackageName(packageName);
            return primary >= 0 ? userId * 100_000 + (primary % 100_000) : -1;
        }
        try {
            Object uid = method.invoke(XposedModule.context.getPackageManager(), packageName, userId);
            return uid instanceof Integer ? (Integer) uid : -1;
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof PackageManager.NameNotFoundException) {
                return -1;
            }
            XposedModule.logOnce("getPackageUidAsUser failed for " + packageName + " (user " + userId + "): " + e.getCause());
            return -1;
        } catch (Throwable e) {
            XposedModule.logOnce("getPackageUidAsUser failed for " + packageName + " (user " + userId + "): " + e);
            return -1;
        }
    }

    private static Method packageUidAsUserMethod() {
        if (!sPackageUidAsUserChecked) {
            try {
                Method method = PackageManager.class.getMethod("getPackageUidAsUser", String.class, int.class);
                method.setAccessible(true);
                sPackageUidAsUserMethod = method;
            } catch (Throwable e) {
                XposedModule.logOnce("PackageManager#getPackageUidAsUser unavailable: " + e);
            }
            sPackageUidAsUserChecked = true;
        }
        return sPackageUidAsUserMethod;
    }

    private static int[] allUserIds() {
        if (XposedModule.context == null) return new int[0];
        try {
            UserManager userManager = XposedModule.context.getSystemService(UserManager.class);
            if (userManager == null) return new int[0];
            Object users = userManager.getClass().getMethod("getUsers").invoke(userManager);
            if (!(users instanceof Iterable)) return new int[0];
            List<Integer> ids = new ArrayList<>();
            for (Object info : (Iterable<?>) users) {
                if (info == null) continue;
                try {
                    Object id = info.getClass().getField("id").get(info);
                    if (id instanceof Integer) ids.add((Integer) id);
                } catch (Throwable ignored) {
                }
            }
            int[] result = new int[ids.size()];
            for (int i = 0; i < ids.size(); i++) result[i] = ids.get(i);
            return result;
        } catch (Throwable e) {
            XposedModule.logOnce("UserManager#getUsers unavailable: " + e);
            return new int[0];
        }
    }

    static String getIntentTarget(Intent intent) {
        if (intent.getComponent() != null) {
            return intent.getComponent().getPackageName();
        }
        return intent.getPackage();
    }

    static boolean isBooleanType(Class<?> type) {
        return type == boolean.class || type == Boolean.class;
    }

    static Intent findIntentArgument(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof Intent) {
                return (Intent) arg;
            }
        }
        for (Object arg : args) {
            if (arg == null) continue;
            try {
                Object nestedIntent = XposedHelpers.getObjectField(arg, "intent");
                if (nestedIntent instanceof Intent) {
                    return (Intent) nestedIntent;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    static String describeMethod(Method method) {
        StringBuilder result = new StringBuilder(method.getDeclaringClass().getName())
                .append('#').append(method.getName()).append('(');
        Class<?>[] types = method.getParameterTypes();
        for (int i = 0; i < types.length; i++) {
            if (i > 0) result.append(',');
            result.append(types[i].getSimpleName());
        }
        return result.append("): ").append(method.getReturnType().getSimpleName()).toString();
    }
}
