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
        window.begin(10001, 1000);
        // Service bind at +12s pushes deadline from 21s to 33s.
        assertTrue(window.extendIfActive(10001, 13_000));
        assertTrue(window.contains(10001, 32_999));
        // Second bind at +30s hits the 45s cap (1000 + 45000 = 46000).
        assertTrue(window.extendIfActive(10001, 31_000));
        assertTrue(window.contains(10001, 45_999));
        // Further extensions cannot bypass the 45s cap.
        assertFalse(window.extendIfActive(10001, 40_000));
        assertFalse(window.contains(10001, 46_000));
        // Expired window cannot be revived by extendIfActive.
        assertFalse(window.extendIfActive(10001, 46_000));
    }
}
