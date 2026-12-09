package com.kooritea.fcmfix.util;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class TargetUidsTest {
    @Test public void broadcastUserIdIndexRequiresTrailingPrimitiveInt() {
        assertEquals(2, TargetUids.broadcastUserIdIndex(new Class<?>[]{String.class, boolean.class, int.class}));
        assertEquals(-1, TargetUids.broadcastUserIdIndex(new Class<?>[]{String.class, boolean.class}));
        assertEquals(-1, TargetUids.broadcastUserIdIndex(new Class<?>[]{Integer.class}));
        assertEquals(-1, TargetUids.broadcastUserIdIndex(new Class<?>[0]));
        assertEquals(-1, TargetUids.broadcastUserIdIndex(null));
    }

    @Test public void concreteUserResolvesOnlyThatUserWithoutEnumerating() {
        List<Integer> queried = new ArrayList<>();
        int[] primary = TargetUids.resolve(0, u -> {
            queried.add(u);
            return u == 0 ? 10318 : 99910318;
        }, () -> {
            fail("must not enumerate users for concrete userId");
            return new int[0];
        });
        assertArrayEquals(new int[]{10318}, primary);
        assertEquals(Collections.singletonList(0), queried);

        queried.clear();
        int[] clone = TargetUids.resolve(999, u -> {
            queried.add(u);
            return u == 999 ? 99910318 : 10318;
        }, () -> {
            fail("must not enumerate users for concrete userId");
            return new int[0];
        });
        assertArrayEquals(new int[]{99910318}, clone);
        assertEquals(Collections.singletonList(999), queried);
    }

    @Test public void missingConcreteUserReturnsEmptyInsteadOfWakingPrimary() {
        int[] uids = TargetUids.resolve(999, u -> u == 0 ? 10318 : -1, () -> new int[]{0, 999});
        assertEquals(0, uids.length);
    }

    @Test public void wildcardUserResolvesPrimaryFirstThenSecondaryInstalls() {
        int[] uids = TargetUids.resolve(TargetUids.ALL_USERS, u -> {
            if (u == 0) return 10318;
            if (u == 999) return 99910318;
            if (u == 10) return 1010318;
            return -1;
        }, () -> new int[]{999, 0, 11, 10, 999, -1});
        assertArrayEquals(new int[]{10318, 99910318, 1010318}, uids);

        // USER_CURRENT (-2) also falls back to every install and tolerates null user enumeration.
        int[] fallback = TargetUids.resolve(-2, u -> u == 0 ? 10318 : -1, () -> null);
        assertArrayEquals(new int[]{10318}, fallback);
    }
}
