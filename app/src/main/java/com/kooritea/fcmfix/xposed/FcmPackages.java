package com.kooritea.fcmfix.xposed;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.kooritea.fcmfix.util.FcmTrust;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Installed apps that can receive FCM, kept in system_server for the auto-allow option. The
 * delivery hooks only read the published set; scans run on one worker thread, never inside a
 * broadcast or AMS call.
 */
final class FcmPackages {
    private static final String MESSAGING_EVENT = "com.google.firebase.MESSAGING_EVENT";
    private static final int FLAGS = PackageManager.MATCH_DISABLED_COMPONENTS
            | PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;
    private static final ScheduledExecutorService worker =
            Executors.newSingleThreadScheduledExecutor(runnable -> new Thread(runnable, "FCMFix-fcm-apps"));
    private static final FcmAppScan scan = new FcmAppScan();

    private FcmPackages() {
    }

    static Set<String> current() {
        return scan.snapshot().packages;
    }

    static FcmAppScan.Snapshot snapshot() {
        return scan.snapshot();
    }

    static void requestScan(Context context, boolean manual) {
        if (context != null && scan.begin(manual)) worker.execute(() -> scanAll(context));
    }

    private static void scanAll(Context context) {
        Set<String> found = new HashSet<>();
        try {
            PackageManager pm = context.getPackageManager();
            for (ResolveInfo info : pm.queryBroadcastReceivers(new Intent(FcmTrust.RECEIVE), FLAGS)) {
                if (info.activityInfo != null && FcmTrust.isAppUid(info.activityInfo.applicationInfo.uid)) {
                    found.add(info.activityInfo.packageName);
                }
            }
            for (ResolveInfo info : pm.queryIntentServices(new Intent(MESSAGING_EVENT), FLAGS)) {
                if (info.serviceInfo != null && FcmTrust.isAppUid(info.serviceInfo.applicationInfo.uid)) {
                    found.add(info.serviceInfo.packageName);
                }
            }
        } catch (Throwable e) {
            int delay = scan.failed();
            if (delay > 0) worker.schedule(() -> scanAll(context), delay, TimeUnit.SECONDS);
            XposedModule.printLog("FCM app scan failed" + (delay > 0 ? ", retry in " + delay + "s" : ", retries exhausted") + ": " + e);
            return;
        }
        scan.complete(found);
        XposedModule.printLog("FCM apps scanned for auto-allow: " + found.size());
    }

    /** Re-checks one package after it was installed, updated, changed or removed. */
    static void onPackageChanged(Context context, String packageName) {
        if (packageName == null || context == null) return;
        worker.execute(() -> {
            if (scan.snapshot().count < 0) return;
            try {
                PackageManager pm = context.getPackageManager();
                boolean fcm = isAppPackage(pm, packageName)
                        && (!pm.queryBroadcastReceivers(new Intent(FcmTrust.RECEIVE).setPackage(packageName), FLAGS).isEmpty()
                        || !pm.queryIntentServices(new Intent(MESSAGING_EVENT).setPackage(packageName), FLAGS).isEmpty());
                if (scan.update(packageName, fcm) && fcm) {
                    XposedModule.printLog("FCM app added for auto-allow: " + packageName);
                }
            } catch (Throwable e) {
                XposedModule.printLog("FCM app check failed: " + packageName + ": " + e);
            }
        });
    }

    /** false for system-uid packages and for one that was just removed. */
    private static boolean isAppPackage(PackageManager pm, String packageName) {
        try {
            return FcmTrust.isAppUid(pm.getPackageUid(packageName, 0));
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
