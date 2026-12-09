package com.kooritea.fcmfix.util;

import java.util.List;
import java.util.Set;

/**
 * Picks GMS's FCM socket out of a sock_diag dump. FCM normally uses 5228-5230; where those are
 * blocked GMS falls back to 443 on the same mtalk.google.com host. GMS keeps many other 443
 * connections, so a 443 socket only counts when its remote is a known mtalk address: one seen
 * on 5228-5230 since boot, or one mtalk.google.com resolves to.
 */
public final class FcmSockets {
    public static final int FALLBACK_PORT = 443;

    private FcmSockets() {
    }

    /** FCM heartbeats run every few to 28 minutes; this much awake time without data means a dead socket. */
    public static final long SILENT_MS = 30 * 60_000;
    /** Consecutive RTO retransmissions of unacknowledged data. */
    public static final int STUCK_RETRANSMITS = 3;
    /** Recent push window used as fallback when a transparent proxy hides GMS's FCM socket. */
    public static final long RECENT_PUSH_MS = 30 * 60_000;

    /**
     * Why an established socket does not carry FCM, or null when it looks alive. The kernel can
     * keep a socket ESTABLISHED while GMS itself is still "Connecting" (issue #6).
     */
    public static String stall(InetDiag.Socket socket) {
        if (socket.unacked > 0 && socket.retransmits >= STUCK_RETRANSMITS) {
            return "发出的数据没有得到回应（已连续重传 " + socket.retransmits + " 次）";
        }
        if (socket.lastDataRecv >= SILENT_MS) {
            return "约 " + SelfCheck.duration(socket.lastDataRecv) + "没有收到任何数据（不计休眠时间）";
        }
        return null;
    }

    public static boolean isFcmPort(int port) {
        return port >= 5228 && port <= 5230;
    }

    /**
     * True when a push arrived after the last time a standard FCM socket was observed and within
     * RECENT_PUSH_MS, indicating GMS is connected through a path sock_diag cannot classify.
     */
    public static boolean hasRecentPush(long lastPushAt, long lastSeen, long now) {
        return lastPushAt > 0 && now >= lastPushAt && now - lastPushAt <= RECENT_PUSH_MS
                && (lastSeen == 0 || lastPushAt > lastSeen);
    }

    public static String formatEndpoint(InetDiag.Socket socket) {
        String host = socket.remote.getHostAddress();
        return host.indexOf(':') >= 0
                ? "[" + host + "]:" + socket.remotePort
                : host + ":" + socket.remotePort;
    }

    private static boolean isTokenLoopback(InetDiag.Socket socket) {
        byte[] address = socket.remote.getAddress();
        return address.length == 4 && address[0] == 127 && (address[1] & 0x80) != 0;
    }

    /** The established FCM socket and, failing that, one still connecting or a local-proxy loopback socket. */
    public static final class Pick {
        public InetDiag.Socket established;
        public InetDiag.Socket connecting;
        /** GMS has an established loopback socket (e.g. cgroup eBPF transparent proxy rewriting connect()). */
        public InetDiag.Socket loopback;
        /** GMS has established 443 sockets, none to a known mtalk address. */
        public boolean unknownFallback;
    }

    /** Also records every remote seen on an FCM port into mtalk. */
    public static Pick pick(List<InetDiag.Socket> sockets, int uid, String currentKey, Set<String> mtalk) {
        Pick pick = new Pick();
        for (InetDiag.Socket socket : sockets) {
            if (socket.uid != uid || !isFcmPort(socket.remotePort)) continue;
            if (!socket.remote.isLoopbackAddress()) mtalk.add(socket.remote.getHostAddress());
            // While GMS reconnects two sockets may coexist; keep following the current one.
            if (socket.state == InetDiag.TCP_ESTABLISHED
                    && (pick.established == null || socket.key().equals(currentKey))) pick.established = socket;
            else if (socket.state == InetDiag.TCP_SYN_SENT && pick.connecting == null) pick.connecting = socket;
        }
        if (pick.established != null) return pick;
        for (InetDiag.Socket socket : sockets) {
            if (socket.uid != uid || socket.state != InetDiag.TCP_ESTABLISHED) {
                continue;
            }
            if (socket.remote.isLoopbackAddress()) {
                if (pick.loopback == null || (!isTokenLoopback(pick.loopback) && isTokenLoopback(socket))) {
                    pick.loopback = socket;
                }
                continue;
            }
            if (socket.remotePort != FALLBACK_PORT) {
                continue;
            }
            if (!mtalk.contains(socket.remote.getHostAddress())) {
                pick.unknownFallback = true;
            } else if (pick.established == null || socket.key().equals(currentKey)) {
                pick.established = socket;
            }
        }
        if (pick.established != null) {
            pick.unknownFallback = false;
            pick.loopback = null;
        }
        return pick;
    }
}
