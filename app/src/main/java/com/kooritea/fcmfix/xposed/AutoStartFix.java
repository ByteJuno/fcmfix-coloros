package com.kooritea.fcmfix.xposed;

import android.content.Intent;

import java.lang.reflect.Method;

import com.kooritea.fcmfix.libxposed.XC_MethodHook;
import com.kooritea.fcmfix.libxposed.XposedBridge;
import com.kooritea.fcmfix.libxposed.XposedHelpers;

import static com.kooritea.fcmfix.xposed.OplusHooks.findIntentArgument;
import static com.kooritea.fcmfix.xposed.OplusHooks.runHook;

public class AutoStartFix extends XposedModule {
    private static final String CLASS_OPLUS_STARTUP_MANAGER =
            "com.android.server.am.OplusAppStartupManager";
    private static final String CLASS_OPLUS_SCENE_MANAGER =
            "com.android.server.am.OplusSceneManager";
    private static final String CLASS_BROADCAST_QUEUE_EXT_IMPL =
            "com.android.server.am.BroadcastQueueModernImplExtImpl";

    public AutoStartFix(ClassLoader classLoader){
        super(classLoader);
        runHook("OplusAppStartupManager receiver restriction", this::startHook);
        runHook("OplusAppStartupManager process start", this::startHookProcessStart);
        runHook("OplusSceneManager receiver restriction", this::startHookSceneReceiverRestriction);
        runHook("BroadcastQueue skip receiver", this::startHookBroadcastQueueSkip);
    }

    protected void startHook(){
        // OOS/COS 15/16: ColorOS updates have changed the parameter count.
        // Hook every boolean overload and discover the Intent at runtime.
        Class<?> startupManager = XposedHelpers.findClass(
                CLASS_OPLUS_STARTUP_MANAGER, classLoader);
        int hookCount = 0;
        String[] methodNames = new String[]{
                "shouldPreventSendReceiverReal",
                "shouldPreventSendReceiver"
        };
        for (Method method : startupManager.getDeclaredMethods()) {
            if (!contains(methodNames, method.getName())) {
                continue;
            }
            if (method.getReturnType() != boolean.class
                    && method.getReturnType() != Boolean.class) {
                continue;
            }
            XposedBridge.hookMethod(method,new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam methodHookParam) {
                    Intent intent = findIntentArgument(methodHookParam.args);
                    if (intent == null || !isFCMIntent(intent)) {
                        return;
                    }
                    String target = intent.getComponent() == null
                            ? intent.getPackage()
                            : intent.getComponent().getPackageName();
                    if (target == null) {
                        target = findAllowedPackageArgument(methodHookParam.args);
                    }
                    if (trustedDelivery(intent, target, methodHookParam)) {
                        printLog("Oplus auto-start bypass: pkg=" + target
                                + ", method=" + method.getName(), true);
                        methodHookParam.setResult(false);
                    }
                }
            });
            hookCount++;
            printLog("Oplus auto-start hook active: " + method.getName()
                    + "/" + method.getParameterCount());
        }
        if (hookCount == 0) {
            throw new NoSuchMethodError("OplusAppStartupManager#shouldPreventSendReceiver(Real)");
        }
    }

    /**
     * ColorOS 16 (incl. PHK110): shouldPreventStartProcess(AMS, ProcessRecord) carries no
     * Intent, so exempt only a UID inside an active FCM delivery window. On ColorOS 17
     * (SDK 37+) this method only blocks forged process records, so skip it there.
     */
    private void startHookProcessStart() throws OplusHooks.NotApplicable {
        if (android.os.Build.VERSION.SDK_INT >= 37) {
            throw new OplusHooks.NotApplicable("ColorOS 17 上 shouldPreventStartProcess 仅用于拦截伪造进程记录，不对其放行");
        }
        Class<?> startupManager = XposedHelpers.findClassIfExists(CLASS_OPLUS_STARTUP_MANAGER, classLoader);
        int hookCount = 0;
        if (startupManager != null) {
            for (Method method : startupManager.getDeclaredMethods()) {
                if (!"shouldPreventStartProcess".equals(method.getName())
                        || !OplusHooks.isBooleanType(method.getReturnType())
                        || method.getParameterCount() != 2) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Object processRecord = param.args.length > 1 ? param.args[1] : null;
                        Integer uid = extractProcessRecordUid(processRecord);
                        if (uid == null || !OplusProxyFix.isInFcmDeliveryWindow(uid)) return;
                        printLog("Oplus process-start bypass (delivery window): uid=" + uid, true);
                        param.setResult(false);
                    }
                });
                hookCount++;
                printLog("Oplus shouldPreventStartProcess hook active: " + OplusHooks.describeMethod(method));
            }
        }
        if (hookCount == 0) {
            throw new OplusHooks.NotApplicable("固件不包含 OplusAppStartupManager#shouldPreventStartProcess");
        }
    }

    /**
     * ColorOS 16/17 (incl. PHK110): OplusSceneManager#checkReceiverIfRestricted(BroadcastRecord, Object)
     * may block FCM receivers before process start. Strictly gated by trustedDelivery.
     */
    private void startHookSceneReceiverRestriction() throws OplusHooks.NotApplicable {
        Class<?> sceneManager = XposedHelpers.findClassIfExists(CLASS_OPLUS_SCENE_MANAGER, classLoader);
        int hookCount = 0;
        if (sceneManager != null) {
            for (Method method : sceneManager.getDeclaredMethods()) {
                if (!"checkReceiverIfRestricted".equals(method.getName())
                        || !OplusHooks.isBooleanType(method.getReturnType())) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Intent intent = findIntentArgument(param.args);
                        if (intent == null || !isFCMIntent(intent)) return;
                        String target = OplusHooks.getIntentTarget(intent);
                        if (target == null) target = findAllowedPackageArgument(param.args);
                        if (target != null && trustedDelivery(intent, target, param)) {
                            printLog("Oplus scene receiver-restriction bypass: pkg=" + target, true);
                            param.setResult(false);
                        }
                    }
                });
                hookCount++;
                printLog("Oplus checkReceiverIfRestricted hook active: " + OplusHooks.describeMethod(method));
            }
        }
        if (hookCount == 0) {
            throw new OplusHooks.NotApplicable("固件不包含 OplusSceneManager#checkReceiverIfRestricted");
        }
    }

    /**
     * ColorOS 16/17 (incl. PHK110): BroadcastQueueModernImplExtImpl#skipScheduleReceiver*
     * returns a SKIP_REASON_* String (null = do not skip). Strictly gated by trustedDelivery.
     */
    private void startHookBroadcastQueueSkip() throws OplusHooks.NotApplicable {
        Class<?> extImpl = XposedHelpers.findClassIfExists(CLASS_BROADCAST_QUEUE_EXT_IMPL, classLoader);
        int hookCount = 0;
        if (extImpl != null) {
            for (Method method : extImpl.getDeclaredMethods()) {
                if (!method.getName().startsWith("skipScheduleReceiver")) continue;
                Class<?> returnType = method.getReturnType();
                if (returnType != String.class && !OplusHooks.isBooleanType(returnType)) continue;
                final boolean isString = returnType == String.class;
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Intent intent = findIntentArgument(param.args);
                        if (intent == null || !isFCMIntent(intent)) return;
                        String target = OplusHooks.getIntentTarget(intent);
                        if (target == null) target = findAllowedPackageArgument(param.args);
                        if (target != null && trustedDelivery(intent, target, param)) {
                            printLog("Oplus broadcast-queue skip bypass: pkg=" + target
                                    + ", method=" + method.getName(), true);
                            param.setResult(isString ? null : Boolean.FALSE);
                        }
                    }
                });
                hookCount++;
                printLog("Oplus skipScheduleReceiver hook active: " + OplusHooks.describeMethod(method));
            }
        }
        if (hookCount == 0) {
            throw new OplusHooks.NotApplicable("固件不包含 BroadcastQueueModernImplExtImpl#skipScheduleReceiver*");
        }
    }

    private static Integer extractProcessRecordUid(Object processRecord) {
        if (processRecord == null) return null;
        for (String field : new String[]{"uid", "mUid", "appId"}) {
            try {
                Object value = XposedHelpers.getObjectField(processRecord, field);
                if (value instanceof Integer && (Integer) value >= 10_000) {
                    return (Integer) value;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private boolean contains(String[] values, String wanted) {
        for (String value : values) {
            if (value.equals(wanted)) return true;
        }
        return false;
    }
}
