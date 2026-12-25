package com.kooritea.fcmfix.xposed;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class OplusBatteryNetworkFixTest {

    @Test
    public void releasesOnlyRejectAllAndLeavesOtherPoliciesAlone() {
        Map<String, Integer> uids = new HashMap<>();
        uids.put("com.google.android.gms", 10123);
        uids.put("com.google.android.gsf", 10124);
        uids.put("com.android.vending", 10102);

        Map<Integer, Integer> policies = new HashMap<>();
        policies.put(10123, 4); // POLICY_REJECT_ALL -> released
        policies.put(10124, 0); // POLICY_NONE -> verified
        policies.put(10102, 2); // Wi-Fi only manual rule -> untouched

        OplusBatteryNetworkFix.ReleaseResult result = OplusBatteryNetworkFix.releaseStalePolicies(
                Arrays.asList("com.google.android.gms", "com.google.android.gsf",
                        "com.android.vending", "com.google.android.configupdater"),
                name -> uids.getOrDefault(name, -1),
                uid -> policies.getOrDefault(uid, -1),
                policies::put);

        assertEquals(1, result.verified);
        assertEquals(1, result.released);
        assertEquals(0, result.stillRestricted);
        assertEquals(Integer.valueOf(0), policies.get(10123));
        assertEquals(Integer.valueOf(0), policies.get(10124));
        assertEquals(Integer.valueOf(2), policies.get(10102));
    }

    @Test
    public void reportsStillRestrictedWhenPolicyWriteDoesNotStick() {
        OplusBatteryNetworkFix.ReleaseResult result = OplusBatteryNetworkFix.releaseStalePolicies(
                Arrays.asList("com.google.android.gms"),
                name -> 10123,
                uid -> 4,
                (uid, policy) -> {
                    // Simulate rejected write.
                });

        assertEquals(0, result.verified);
        assertEquals(0, result.released);
        assertEquals(1, result.stillRestricted);
    }
}
