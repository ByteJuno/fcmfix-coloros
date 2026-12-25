package com.kooritea.fcmfix.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class WifiHeartbeatPolicyTest {

    private static final long WIFI_1 = 1001L;
    private static final long WIFI_2 = 2002L;

    private static int triggerDeadProbe(WifiHeartbeatPolicy policy, long idleStart, long idleDurationMs) {
        // Complete any prior reconnect with a periodic heartbeat alarm (> 65s).
        policy.onHeartbeatAlarmScheduled(idleStart, idleStart + 300_000L, 120_000L);
        policy.onGmsWakeLockAcquired(WifiHeartbeatPolicy.TAG_READ_WAKELOCK, idleStart);
        long probeStart = idleStart + idleDurationMs;
        policy.onGmsWakeLockAcquired(WifiHeartbeatPolicy.TAG_HB_ALARM, probeStart);
        return policy.onGmsWakeLockAcquired(WifiHeartbeatPolicy.TAG_CONN_ALARM, probeStart + 60_000L);
    }

    private static void triggerHealthyProbe(WifiHeartbeatPolicy policy, long probeStart) {
        policy.onGmsWakeLockAcquired(WifiHeartbeatPolicy.TAG_HB_ALARM, probeStart);
        policy.onHeartbeatAlarmScheduled(probeStart + 1_000L, probeStart + 61_000L, 45_000L);
        policy.onHeartbeatAlarmScheduled(probeStart + 2_000L, probeStart + 300_000L, 120_000L);
        // Settle after grace window.
        policy.onGmsWakeLockAcquired(WifiHeartbeatPolicy.TAG_READ_WAKELOCK, probeStart + 12_000L);
    }

    @Test
    public void disabledOrNonWifiLeavesAlarmsUntouched() {
        WifiHeartbeatPolicy policy = new WifiHeartbeatPolicy();
        policy.onWifiChanged(WIFI_1, 0L);
        assertEquals(WifiHeartbeatPolicy.TIER_NONE, triggerDeadProbe(policy, 1_000L, 120_000L));
        assertEquals(WifiHeartbeatPolicy.TIER_NONE, triggerDeadProbe(policy, 200_000L, 120_000L));
        assertNull(policy.onHeartbeatAlarmScheduled(400_000L, 900_000L, 120_000L));

        policy.setEnabled(true, 500_000L);
        policy.onWifiChanged(0L, 500_000L);
        assertEquals(WifiHeartbeatPolicy.TIER_NONE, triggerDeadProbe(policy, 500_000L, 120_000L));
        assertEquals(WifiHeartbeatPolicy.TIER_NONE, triggerDeadProbe(policy, 700_000L, 120_000L));
        assertNull(policy.onHeartbeatAlarmScheduled(900_000L, 1_400_000L, 120_000L));
    }

    @Test
    public void healthyProbesClearSingleIsolatedFailure() {
        WifiHeartbeatPolicy policy = new WifiHeartbeatPolicy();
        policy.setEnabled(true, 0L);
        policy.onWifiChanged(WIFI_1, 0L);

        assertEquals(WifiHeartbeatPolicy.TIER_NONE, triggerDeadProbe(policy, 0L, 180_000L));
        // Reconnect completes with a periodic heartbeat alarm.
        policy.onHeartbeatAlarmScheduled(250_000L, 600_000L, 120_000L);
        triggerHealthyProbe(policy, 300_000L);
        triggerHealthyProbe(policy, 400_000L);
        triggerHealthyProbe(policy, 500_000L);
        // Single isolated failure was cleared, so one more failure does not escalate.
        assertEquals(WifiHeartbeatPolicy.TIER_NONE, triggerDeadProbe(policy, 600_000L, 180_000L));
        assertEquals(WifiHeartbeatPolicy.TIER_NONE, policy.currentTier());
    }

    @Test
    public void slowAgingEscalatesMildStandardStrictAndResetsOnWifiChange() {
        WifiHeartbeatPolicy policy = new WifiHeartbeatPolicy();
        policy.setEnabled(true, 0L);
        policy.onWifiChanged(WIFI_1, 0L);

        assertEquals(WifiHeartbeatPolicy.TIER_NONE, triggerDeadProbe(policy, 0L, 310_000L));
        assertEquals(WifiHeartbeatPolicy.TIER_MILD, triggerDeadProbe(policy, 400_000L, 310_000L));
        WifiHeartbeatPolicy.AlarmAdjustment mild =
                policy.onHeartbeatAlarmScheduled(800_000L, 1_400_000L, 180_000L);
        assertNotNull(mild);
        assertEquals(980_000L, mild.whenElapsed);
        assertEquals(30_000L, mild.windowLength);

        // One dead probe at MILD steps straight to STANDARD.
        assertEquals(WifiHeartbeatPolicy.TIER_STANDARD, triggerDeadProbe(policy, 900_000L, 180_000L));
        WifiHeartbeatPolicy.AlarmAdjustment std =
                policy.onHeartbeatAlarmScheduled(1_200_000L, 1_800_000L, 180_000L);
        assertNotNull(std);
        assertEquals(1_285_000L, std.whenElapsed);
        assertEquals(20_000L, std.windowLength);

        // ~60s ACK alarm keeps its trigger time and clamps only the batching window.
        WifiHeartbeatPolicy.AlarmAdjustment ack =
                policy.onHeartbeatAlarmScheduled(1_300_000L, 1_360_000L, 45_000L);
        assertNotNull(ack);
        assertEquals(1_360_000L, ack.whenElapsed);
        assertEquals(10_000L, ack.windowLength);

        // Two more failures advance STANDARD -> STRICT.
        assertEquals(WifiHeartbeatPolicy.TIER_NONE, triggerDeadProbe(policy, 1_400_000L, 90_000L));
        assertEquals(WifiHeartbeatPolicy.TIER_STRICT, triggerDeadProbe(policy, 1_600_000L, 90_000L));
        WifiHeartbeatPolicy.AlarmAdjustment strict =
                policy.onHeartbeatAlarmScheduled(1_800_000L, 2_400_000L, 120_000L);
        assertNotNull(strict);
        assertEquals(1_850_000L, strict.whenElapsed);
        assertEquals(10_000L, strict.windowLength);

        // Switching Wi-Fi clears the session tier.
        policy.onWifiChanged(WIFI_2, 2_000_000L);
        assertEquals(WifiHeartbeatPolicy.TIER_NONE, policy.currentTier());
        assertNull(policy.onHeartbeatAlarmScheduled(2_000_000L, 2_600_000L, 120_000L));
    }

    @Test
    public void fastAgingSkipsMildAndGoesDirectlyToStandard() {
        WifiHeartbeatPolicy policy = new WifiHeartbeatPolicy();
        policy.setEnabled(true, 0L);
        policy.onWifiChanged(WIFI_1, 0L);

        assertEquals(WifiHeartbeatPolicy.TIER_NONE, triggerDeadProbe(policy, 0L, 150_000L));
        assertEquals(WifiHeartbeatPolicy.TIER_STANDARD, triggerDeadProbe(policy, 250_000L, 150_000L));
    }
}
