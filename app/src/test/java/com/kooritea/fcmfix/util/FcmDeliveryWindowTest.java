package com.kooritea.fcmfix.util;

import org.junit.Test;
import static org.junit.Assert.*;

public class FcmDeliveryWindowTest {
    @Test public void invalidUidCannotCreateWindow() {
        FcmDeliveryWindow window = new FcmDeliveryWindow();
        window.begin(-1, 100);
        assertFalse(window.contains(-1, 101));
    }

    @Test public void concurrentRenewalAndExpiryPreserveLatestDeadline() throws Exception {
        FcmDeliveryWindow window = new FcmDeliveryWindow();
        window.begin(10001, 0);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        Thread renewal = new Thread(() -> {
            try { start.await(); } catch (InterruptedException e) { throw new AssertionError(e); }
            for (int i = 0; i < 10000; i++) window.begin(10001, 30000 + i);
        });
        Thread expiry = new Thread(() -> {
            try { start.await(); } catch (InterruptedException e) { throw new AssertionError(e); }
            for (int i = 0; i < 10000; i++) window.contains(10001, 20000);
        });
        renewal.start(); expiry.start(); start.countDown(); renewal.join(); expiry.join();
        assertTrue(window.contains(10001, 59998));
        assertFalse(window.contains(10001, 59999));
    }
    @Test public void expiresAtBoundaryAndIsolatesUids() {
        FcmDeliveryWindow window = new FcmDeliveryWindow();
        assertFalse(window.contains(10001, 0));
        window.begin(10001, 100);
        assertTrue(window.contains(10001, 20099));
        assertFalse(window.contains(10002, 100));
        assertFalse(window.contains(10001, 20100));
    }

    @Test public void lateOlderUpdateCannotShortenWindow() {
        FcmDeliveryWindow window = new FcmDeliveryWindow();
        window.begin(10001, 100);
        window.begin(10001, 500);
        window.begin(10001, 200);
        assertTrue(window.contains(10001, 20499));
        assertFalse(window.contains(10001, 20500));
    }

    @Test public void activeWindowExtendsOnDemandUpToMaxCap() {
        FcmDeliveryWindow window = new FcmDeliveryWindow();
        assertFalse(window.extendIfActive(10001, 1000));
        window.begin(10001, "com.example.chat", 1000);
        // Service bind at +12s pushes deadline from 21s to 33s.
        assertTrue(window.extendIfActive(10001, 13_000));
        assertTrue(window.contains(10001, "com.example.chat", 32_999));
        // Second bind at +30s pushes deadline to 51s.
        assertTrue(window.extendIfActive(10001, 31_000));
        assertTrue(window.contains(10001, "com.example.chat", 50_999));
        // Third bind at +45s hits the 60s cap (1000 + 60000 = 61000).
        assertTrue(window.extendIfActive(10001, 46_000));
        assertTrue(window.contains(10001, "com.example.chat", 60_999));
        // Further extensions cannot bypass the 60s cap.
        assertFalse(window.extendIfActive(10001, 55_000));
        assertFalse(window.contains(10001, "com.example.chat", 61_000));
        // Expired window cannot be revived by extendIfActive.
        assertFalse(window.extendIfActive(10001, 61_000));
    }

    @Test public void sharedUidCannotBorrowAnotherPackagesWindow() {
        FcmDeliveryWindow window = new FcmDeliveryWindow();
        window.begin(10001, "app.a", 100);
        assertTrue(window.contains(10001, "app.a", 101));
        assertFalse(window.contains(10001, "app.b", 101));
        assertFalse(window.contains(10001, null, 101));
        assertFalse(window.contains(10002, "app.a", 101));
        assertEquals("app.a", window.packageName(10001, 101));
        window.begin(10001, "app.b", 200);
        assertFalse(window.contains(10001, "app.a", 201));
        assertTrue(window.contains(10001, "app.b", 20199));
        assertFalse(window.contains(10001, "app.b", 20200));
    }

    @Test public void fastPathSaturatesOverflowPrunesAndRemovesPackage() {
        FcmDeliveryWindow window = new FcmDeliveryWindow();
        assertFalse(window.hasActiveWindow(0L));
        for (int i = 0; i < 40; i++) {
            window.begin(10_000 + i, "app." + i, 1_000L);
        }
        window.begin(20_000, "app.fresh", 30_000L);
        assertTrue(window.hasActiveWindow(30_000L));
        assertNull(window.packageName(10_000, 30_000L));
        assertEquals("app.fresh", window.packageName(20_000, 30_000L));
        window.removePackage("app.fresh");
        assertNull(window.packageName(20_000, 30_000L));

        window.begin(20_001, "app.edge", Long.MAX_VALUE - 5_000L);
        assertTrue(window.hasActiveWindow(Long.MAX_VALUE - 1L));
        assertEquals("app.edge", window.packageName(20_001, Long.MAX_VALUE - 1L));
        assertFalse(window.hasActiveWindow(Long.MAX_VALUE));
    }
}
