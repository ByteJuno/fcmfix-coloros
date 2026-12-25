package com.kooritea.fcmfix.xposed;

import com.kooritea.fcmfix.util.SelfCheck;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SelfCheckCollectorTest {

    public interface InternalApi {
        boolean areNotificationsEnabledForPackage(String packageName, int uid);
    }

    public interface BinderApi {
        boolean areNotificationsEnabledForPackage(String packageName, int uid);
    }

    /** Intentionally package-private to mirror NotificationManagerService$NotificationManagerInternalImpl. */
    static final class PrivateInternalImpl implements InternalApi {
        private final boolean enabled;

        PrivateInternalImpl(boolean enabled) {
            this.enabled = enabled;
        }

        @Override
        public boolean areNotificationsEnabledForPackage(String packageName, int uid) {
            return enabled;
        }
    }

    private static SelfCheckCollector.MethodCall internalCall(InternalApi target) throws Exception {
        Method method = InternalApi.class.getMethod("areNotificationsEnabledForPackage", String.class, int.class);
        return new SelfCheckCollector.MethodCall(target, method);
    }

    private static SelfCheckCollector.MethodCall binderCall(BinderApi target) throws Exception {
        Method method = BinderApi.class.getMethod("areNotificationsEnabledForPackage", String.class, int.class);
        return new SelfCheckCollector.MethodCall(target, method);
    }

    @Test
    public void prefersInternalServiceOverBinderFallback() throws Exception {
        BinderApi failingBinder = (pkg, uid) -> {
            throw new SecurityException("INTERACT_ACROSS_USERS");
        };

        assertEquals(1, SelfCheckCollector.notificationsEnabled(
                internalCall(new PrivateInternalImpl(true)),
                binderCall(failingBinder),
                "com.tencent.mm",
                99910328));
        assertEquals(0, SelfCheckCollector.notificationsEnabled(
                internalCall(new PrivateInternalImpl(false)),
                binderCall(failingBinder),
                "com.tencent.mm",
                99910328));
    }

    @Test
    public void fallsBackToBinderWhenInternalMissingOrFailing() throws Exception {
        BinderApi okBinder = (pkg, uid) -> true;
        InternalApi failingInternal = (pkg, uid) -> {
            throw new IllegalStateException("internal unavailable");
        };

        assertEquals(1, SelfCheckCollector.notificationsEnabled(
                null,
                binderCall(okBinder),
                "com.google.android.gms",
                10123));
        assertEquals(1, SelfCheckCollector.notificationsEnabled(
                internalCall(failingInternal),
                binderCall(okBinder),
                "com.google.android.gms",
                10123));
    }

    @Test
    public void returnsUnknownWhenBothFail() throws Exception {
        InternalApi failingInternal = (pkg, uid) -> {
            throw new IllegalStateException("boom");
        };
        BinderApi failingBinder = (pkg, uid) -> {
            throw new SecurityException("INTERACT_ACROSS_USERS");
        };

        assertEquals(SelfCheck.UNKNOWN, SelfCheckCollector.notificationsEnabled(
                internalCall(failingInternal),
                binderCall(failingBinder),
                "com.tencent.mm",
                99910328));
        assertEquals(SelfCheck.UNKNOWN, SelfCheckCollector.notificationsEnabled(
                null,
                null,
                "com.tencent.mm",
                99910328));
    }

    @Test
    public void unwrapsInvocationTargetExceptionCause() {
        SecurityException cause = new SecurityException("INTERACT_ACROSS_USERS");
        InvocationTargetException wrapped = new InvocationTargetException(cause);
        assertSame(cause, SelfCheckCollector.unwrap(wrapped));
        assertSame(cause, SelfCheckCollector.unwrap(cause));
        InvocationTargetException empty = new InvocationTargetException(null);
        assertSame(empty, SelfCheckCollector.unwrap(empty));
    }
}
