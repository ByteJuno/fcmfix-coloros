package com.kooritea.fcmfix.util;

import java.util.LinkedHashSet;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;

/**
 * Resolves the target UID(s) for an FCM delivery. ColorOS MultiApp installs cloned apps under a
 * secondary user (typically user 999) with the same package name but a different UID.
 */
public final class TargetUids {
    public static final int ALL_USERS = -1;
    private static final int[] EMPTY = new int[0];

    private TargetUids() {
    }

    /**
     * Index of the trailing {@code int userId} parameter in {@code broadcastIntentWithFeature},
     * or -1 if the signature does not end with a primitive int.
     */
    public static int broadcastUserIdIndex(Class<?>[] parameterTypes) {
        if (parameterTypes == null || parameterTypes.length == 0) return -1;
        int last = parameterTypes.length - 1;
        return parameterTypes[last] == int.class ? last : -1;
    }

    /**
     * Resolves only {@code userId} when it identifies a concrete user ({@code >= 0}), avoiding
     * waking clones when user 0 receives a push and vice versa. Falls back to every user install
     * (primary user first) only for wildcard/unknown user IDs ({@code < 0}).
     */
    public static int[] resolve(int userId, IntUnaryOperator uidForUser, Supplier<int[]> allUserIds) {
        if (userId >= 0) {
            int uid = uidForUser.applyAsInt(userId);
            return uid >= 0 ? new int[]{uid} : EMPTY;
        }
        LinkedHashSet<Integer> uids = new LinkedHashSet<>();
        int primary = uidForUser.applyAsInt(0);
        if (primary >= 0) uids.add(primary);
        int[] users = allUserIds.get();
        if (users != null) {
            for (int id : users) {
                if (id <= 0) continue;
                int uid = uidForUser.applyAsInt(id);
                if (uid >= 0) uids.add(uid);
            }
        }
        if (uids.isEmpty()) return EMPTY;
        int[] result = new int[uids.size()];
        int i = 0;
        for (int uid : uids) result[i++] = uid;
        return result;
    }
}
