package com.kooritea.fcmfix.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Self-check protocol and verdicts. The module app adds EXTRA_CHECK to the status query;
 * system_server then also answers the keys below, and the app turns them into verdicts.
 */
public final class SelfCheck {
    public static final String EXTRA_CHECK = "selfCheck";
    public static final String EXTRA_TRACE = "deliveryTrace";
    public static final String KEY_TRACE = "check.trace";
    public static final String KEY_TRACE_PACKED = "check.trace.gz";
    public static final String KEY_MONITOR_ID = "check.monitorId";
    public static final String KEY_SAMPLED_AT = "check.sampledAt";
    public static final String KEY_ELAPSED = "check.elapsed";
    public static final String KEY_IDLE = "check.idle";
    public static final String KEY_TRUNCATED = "check.truncated";
    public static final String APP_PROFILES = "profiles";
    public static final String APP_UID = "uid";
    /** Authenticated broadcast from the module app asking system_server to send GCM_RECONNECT. */
    public static final String ACTION_RECONNECT_SUFFIX = ".reconnect.fcm";

    public static final String KEY_CONFIG_LOADED = "check.configLoaded";
    public static final String KEY_MANUAL_COUNT = "check.manualCount";
    public static final String KEY_AUTO_ALLOW = "check.autoAllow";
    /** Installed FCM apps system_server knows of, or UNKNOWN when it has not scanned. */
    public static final String KEY_FCM_PACKAGES = "check.fcmPackages";
    public static final String KEY_GMS_POLICY = "check.gmsPolicy";
    public static final String KEY_GMS_BUCKET = "check.gmsBucket";
    public static final String KEY_GMS_DOZE = "check.gmsDoze";
    /** "name=value" lines of the ColorOS settings the issue guide asks about. */
    public static final String KEY_SETTINGS = "check.settings";
    /** Packages system_server lets through, each with an APP_PREFIX + package Bundle. */
    public static final String KEY_APPS = "check.apps";
    /** GMS's FCM socket as system_server saw it: FCM_* state, remote, first-seen time. */
    public static final String KEY_FCM_STATE = "check.fcmState";
    public static final String KEY_FCM_REMOTE = "check.fcmRemote";
    /** Why the established FCM socket looks dead; absent when it looks alive. */
    public static final String KEY_FCM_STALL = "check.fcmStall";
    public static final String KEY_FCM_SINCE = "check.fcmSince";
    /** Connections replaced between samples; any delivery gap between them is unknown. */
    public static final String KEY_FCM_RECONNECTS = "check.fcmReconnects";
    /** Samples that found no connection after one had been up, and the longest such gap. */
    public static final String KEY_FCM_OUTAGES = "check.fcmOutages";
    public static final String KEY_FCM_LONGEST_OUTAGE = "check.fcmLongestOutage";
    /** Wall time a connection was last seen up; 0 before the first one. */
    public static final String KEY_FCM_LAST_SEEN = "check.fcmLastSeen";
    public static final String KEY_FCM_MONITOR_START = "check.fcmMonitorStart";
    /** Timeline lines, oldest first: screen, deep Doze, network and FCM connection changes. */
    public static final String KEY_EVENTS = "check.events";
    /** Push lines, oldest first, kept apart so a busy chat cannot push the night out of KEY_EVENTS. */
    public static final String KEY_PUSH_EVENTS = "check.pushEvents";
    /** Timeline texts start with these; the app colours and filters lines by them. */
    public static final String EVENT_PUSH = "推送 → ";
    public static final String EVENT_FCM_UP = "FCM 已连接";
    public static final String EVENT_FCM_RECONNECT = "FCM 重连";
    public static final String EVENT_FCM_RESTORED = "FCM 恢复连接";
    public static final String EVENT_FCM_DOWN = "FCM 断线";
    public static final String EVENT_FCM_STALL = "FCM 无响应";
    public static final String EVENT_FCM_UNOBSERVABLE = "FCM 连接无法识别";
    public static final String EVENT_NETWORK = "网络";
    public static final String EVENT_SCREEN_ON = "亮屏";
    public static final String EVENT_SCREEN_OFF = "熄屏";
    public static final String EVENT_DOZE_ENTER = "进入深度 Doze";
    public static final String EVENT_DOZE_EXIT = "退出深度 Doze";

    public enum EventKind { FCM_UP, FCM_RECONNECT, FCM_DOWN, FCM_INFO, NETWORK, SCREEN, DOZE, PUSH, OTHER }

    public static final int FCM_NONE = 0;
    public static final int FCM_CONNECTING = 1;
    public static final int FCM_CONNECTED = 2;
    public static final int FCM_UNOBSERVABLE = 3;
    public static final String APP_PREFIX = "check.app.";

    public static final String APP_AUTO = "auto";
    public static final String APP_NOTIFY = "notify";
    public static final String APP_BLOCKED_CHANNELS = "blockedChannels";
    public static final String APP_CLONE_NOTIFY = "cloneNotify";
    public static final String APP_CLONE_BLOCKED_CHANNELS = "cloneBlockedChannels";
    public static final String APP_BUCKET = "bucket";
    public static final String APP_STOPPED = "stopped";
    public static final String APP_RUNNING = "running";
    public static final String APP_LAST_PUSH = "lastPush";
    public static final String APP_PUSH_COUNT = "pushCount";

    /** Value of an int key that could not be read on this firmware. */
    public static final int UNKNOWN = -1;

    public enum Level { OK, INFO, WARN, FAIL, UNKNOWN }

    public static final class Verdict {
        public final Level level;
        public final String text;
        /** What to do about it; null when nothing is needed. */
        public final String hint;

        public Verdict(Level level, String text, String hint) {
            this.level = level;
            this.text = text;
            this.hint = hint;
        }
    }

    private SelfCheck() {
    }

    /** Oplus networking_control policy: a bitmask of 1 no mobile, 2 no Wi-Fi, 4 reject all. */
    public static Verdict gmsPolicy(int policy) {
        return CHINESE.gmsPolicy(policy);
    }

    public static String bucketName(int bucket) {
        return CHINESE.bucketName(bucket);
    }

    public static Verdict gmsBucket(int bucket) {
        return CHINESE.gmsBucket(bucket);
    }

    public static Verdict gmsDoze(int state) {
        return CHINESE.gmsDoze(state);
    }

    public static Verdict configSync(boolean remoteLoaded, int remoteManual, boolean remoteAuto,
                                     int localManual, boolean localAuto) {
        return CHINESE.configSync(remoteLoaded, remoteManual, remoteAuto, localManual, localAuto);
    }

    public static Verdict appNotify(int notify, int blockedChannels) {
        return CHINESE.appNotify(notify, blockedChannels);
    }

    /**
     * An auto-allowed app was not picked by the user, so notifications switched off are most
     * likely deliberate: report them without counting the app as a problem.
     */
    public static Verdict appNotify(int notify, int blockedChannels, boolean auto) {
        return CHINESE.appNotify(notify, blockedChannels, auto);
    }

    /** Clone (MultiApp / secondary user) notification status, or null when no clone is installed. */
    public static Verdict cloneNotify(int notify, int blockedChannels, boolean auto) {
        return CHINESE.cloneNotify(notify, blockedChannels, auto);
    }

    public static String duration(long millis) {
        return CHINESE.duration(millis);
    }

    /**
     * since is when system_server first saw the current socket and lastSeen when it last saw
     * one up; both come from samples about a minute apart while the CPU is awake.
     */
    public static Verdict fcmConnection(int state, String remote, long since, int reconnects, int outages,
                                        long longestOutage, long lastSeen, long monitorStart, long now) {
        return CHINESE.fcmConnection(state, remote, since, reconnects, outages, longestOutage, lastSeen, monitorStart, now);
    }

    public static Verdict fcmConnection(int state, String remote, String stall, long since, int reconnects, int outages,
                                        long longestOutage, long lastSeen, long monitorStart, long now) {
        return CHINESE.fcmConnection(state, remote, stall, since, reconnects, outages, longestOutage, lastSeen, monitorStart, now);
    }

    static String fcmHistory(int reconnects, int outages, long longestOutage) {
        return CHINESE.fcmHistory(reconnects, outages, longestOutage);
    }

    public static EventKind eventKind(String text) {
        if (text.startsWith(EVENT_PUSH)) return EventKind.PUSH;
        if (text.startsWith(EVENT_FCM_UP) || text.startsWith(EVENT_FCM_RESTORED)) return EventKind.FCM_UP;
        if (text.startsWith(EVENT_FCM_RECONNECT)) return EventKind.FCM_RECONNECT;
        if (text.startsWith(EVENT_FCM_DOWN) || text.startsWith(EVENT_FCM_STALL)) return EventKind.FCM_DOWN;
        if (text.startsWith(EVENT_FCM_UNOBSERVABLE)) return EventKind.FCM_INFO;
        if (text.startsWith(EVENT_NETWORK)) return EventKind.NETWORK;
        if (text.startsWith(EVENT_SCREEN_ON) || text.startsWith(EVENT_SCREEN_OFF)) return EventKind.SCREEN;
        if (text.startsWith(EVENT_DOZE_ENTER) || text.startsWith(EVENT_DOZE_EXIT)) return EventKind.DOZE;
        return EventKind.OTHER;
    }

    /** Events with an "MM-dd HH:mm:ss " prefix, merged newest first; LogRing's "…" lines go to notes. */
    public static final class Timeline {
        public final List<String> lines = new ArrayList<>();
        public final List<String> notes = new ArrayList<>();
    }

    public static Timeline mergeEvents(List<String> events, List<String> pushes) {
        Timeline timeline = new Timeline();
        List<String> a = withoutNotes(events, "连接、网络、亮灭屏和 Doze 事件", timeline.notes);
        List<String> b = withoutNotes(pushes, "推送记录", timeline.notes);
        int i = a.size() - 1;
        int j = b.size() - 1;
        while (i >= 0 || j >= 0) {
            String line = j < 0 || (i >= 0 && newer(a.get(i), b.get(j))) ? a.get(i--) : b.get(j--);
            timeline.lines.add(displayLine(line));
        }
        return timeline;
    }

    // New wire lines have a shared sequence prefix. Older modules only provide month/day.
    private static boolean newer(String a, String b) {
        int ia = a.indexOf('|'), ib = b.indexOf('|');
        if (ia > 0 && ib > 0) {
            try {
                return Long.parseLong(a.substring(0, ia)) > Long.parseLong(b.substring(0, ib));
            } catch (NumberFormatException ignored) { }
        }
        if (a.length() < 14 || b.length() < 14) return a.compareTo(b) > 0;
        if (a.startsWith("01-") && b.startsWith("12-")) return true;
        if (a.startsWith("12-") && b.startsWith("01-")) return false;
        return a.substring(0, 14).compareTo(b.substring(0, 14)) > 0;
    }

    private static String displayLine(String line) {
        int split = line.indexOf('|');
        return split > 0 && line.indexOf(' ') > split ? line.substring(split + 1) : line;
    }

    private static List<String> withoutNotes(List<String> lines, String what, List<String> notes) {
        List<String> result = new ArrayList<>();
        if (lines == null) return result;
        for (String line : lines) {
            if (line.startsWith("…")) notes.add(what + "：" + line.replaceAll("[…（）]", ""));
            else result.add(line);
        }
        return result;
    }

    /** null when the bucket needs no comment. */
    public static Verdict appBucket(int bucket) {
        return CHINESE.appBucket(bucket);
    }

    private static final Checks CHINESE = new Checks(false);
    private static final Checks ENGLISH = new Checks(true);

    /** Immutable app-side formatter; hook callers keep the original wire language. */
    public static Checks forLanguage(String language) {
        return "zh".equals(language) ? CHINESE : ENGLISH;
    }

    public static final class Checks {
        private final boolean english;

        private Checks(boolean english) { this.english = english; }

        private String t(String chinese, String english) {
            return this.english ? english : chinese;
        }

        public Verdict gmsPolicy(int policy) {
            if (policy < 0) return new Verdict(Level.UNKNOWN, t("无法查询", "Unavailable"), t("当前固件可能没有该服务，可导出完整报告查看", "This firmware may not provide the service. Export a full report to investigate."));
            if (policy == 0) return new Verdict(Level.OK, t("不限制", "Unrestricted"), null);
            String text = (policy & 4) != 0 ? t("全部禁止", "All network access blocked")
                    : (policy & 3) == 3 ? t("禁止 Wi‑Fi 和移动数据", "Wi‑Fi and mobile data blocked")
                    : (policy & 2) != 0 ? t("禁止 Wi‑Fi", "Wi‑Fi blocked") : t("禁止移动数据", "Mobile data blocked");
            return new Verdict(Level.FAIL, text + t("（", " (") + policy + t("）", ")"),
                    t("确认已勾选电池作用域并重启；仍未恢复请按“提交问题”指南中“流量管理里没有 Google 入口”一节处理", "Select Battery in the LSPosed scope and reboot. If access is still blocked, see the troubleshooting guide about the missing Google network control."));
        }

        public String bucketName(int bucket) {
            switch (bucket) {
                case 5: return t("豁免", "Exempt");
                case 10: return t("活跃", "Active");
                case 20: return t("工作集", "Working set");
                case 30: return t("常用", "Frequent");
                case 40: return t("极少使用", "Rare");
                case 45: return t("受限", "Restricted");
                case 50: return t("从不", "Never");
                default: return String.valueOf(bucket);
            }
        }

        public Verdict gmsBucket(int bucket) {
            if (bucket < 0) return new Verdict(Level.UNKNOWN, t("无法查询", "Unavailable"), null);
            String text = bucketName(bucket) + t("（", " (") + bucket + t("）", ")");
            if (bucket <= 30) return new Verdict(Level.OK, text, null);
            return new Verdict(Level.FAIL, text, t("GMS 被系统降级，后台联网和任务会被推迟。重启后再看，仍是这样请导出报告反馈", "The system restricted GMS. Background network access and jobs may be delayed. Reboot and check again; export a report if this persists."));
        }

        public Verdict gmsDoze(int state) {
            if (state < 0) return new Verdict(Level.UNKNOWN, t("无法查询", "Unavailable"), null);
            if (state > 0) return new Verdict(Level.OK, t("已加入", "Allowlisted"), null);
            return new Verdict(Level.FAIL, t("未加入", "Not allowlisted"), t("系统框架的 Doze 白名单 Hook 可能没有生效，请导出报告反馈", "The system framework Doze allowlist hook may not be working. Export a report."));
        }

        public Verdict configSync(boolean remoteLoaded, int remoteManual, boolean remoteAuto,
                int localManual, boolean localAuto) {
            if (!remoteLoaded) {
                return new Verdict(Level.FAIL, t("系统框架没有读到配置", "The system framework has not loaded the configuration"), t("请在 FCMFix 中重新勾选一次应用，或重启手机", "Toggle an app in FCMFix again, or reboot."));
            }
            if (remoteManual != localManual || remoteAuto != localAuto) {
                return new Verdict(Level.WARN, t("系统框架的配置和这里不一致", "The system framework configuration is out of sync"),
                        t("Android 14 以下修改配置后需要重启；其他情况请重新打开 FCMFix 再查一次", "Android versions below 14 require a reboot after changes. Otherwise, reopen FCMFix and check again."));
            }
            return new Verdict(Level.OK, t("已同步", "In sync"), null);
        }

        public Verdict appNotify(int notify, int blockedChannels) {
            return appNotify(notify, blockedChannels, false);
        }

        public Verdict appNotify(int notify, int blockedChannels, boolean auto) {
            if (notify == 0 && auto) {
                return new Verdict(Level.INFO, t("通知已关闭", "Notifications off"),
                        t("自动放行的应用，需要它的推送时在系统设置中打开通知；不需要可在“应用”页关闭放行", "This app is allowed automatically. Enable its notifications if needed, or turn off its allow switch on Apps."));
            }
            if (notify == 0) return new Verdict(Level.FAIL, t("通知已关闭", "Notifications off"), t("在系统设置中打开该应用的通知", "Enable notifications for this app in system settings."));
            if (notify < 0) return new Verdict(Level.UNKNOWN, t("通知状态未知", "Notification status unknown"), null);
            if (blockedChannels > 0) {
                return new Verdict(Level.WARN, blockedChannels + t(" 个通知类别已关闭", " notification channels off"),
                        t("这些类别里的消息不会弹出，可在该应用的通知设置中检查", "Messages in these channels will not appear. Check the notification settings for this app."));
            }
            return new Verdict(Level.OK, t("通知已开启", "Notifications on"), null);
        }

        public Verdict cloneNotify(int notify, int blockedChannels, boolean auto) {
            if (notify < 0) return null;
            if (notify == 0 && auto) {
                return new Verdict(Level.INFO, t("分身通知已关闭", "Clone notifications off"),
                        t("自动放行的应用，需要分身推送时在系统设置中打开分身通知", "This app is allowed automatically. Enable notifications for the clone in system settings if needed."));
            }
            if (notify == 0) {
                return new Verdict(Level.FAIL, t("分身通知已关闭", "Clone notifications off"),
                        t("在系统设置中打开该应用分身的通知", "Enable notifications for the cloned app in system settings."));
            }
            if (blockedChannels > 0) {
                return new Verdict(Level.WARN, t("分身 ", "Clone: ") + blockedChannels + t(" 个通知类别已关闭", " notification channels off"),
                        t("这些类别里的分身消息不会弹出，可在分身的通知设置中检查", "Clone messages in these channels will not appear. Check the clone's notification settings."));
            }
            return new Verdict(Level.OK, t("分身通知已开启", "Clone notifications on"), null);
        }

        public String duration(long millis) {
            long minutes = Math.max(0, millis) / 60_000;
            if (minutes < 1) return t("不到 1 分钟", "less than 1 min");
            if (minutes < 60) return minutes + t(" 分钟", " min");
            return (minutes / 60) + t(" 小时 ", " hr ") + (minutes % 60) + t(" 分钟", " min");
        }

        public Verdict fcmConnection(int state, String remote, long since, int reconnects, int outages,
                long longestOutage, long lastSeen, long monitorStart, long now) {
            return fcmConnection(state, remote, null, since, reconnects, outages, longestOutage, lastSeen, monitorStart, now);
        }

        public Verdict fcmConnection(int state, String remote, String stall, long since, int reconnects, int outages,
                long longestOutage, long lastSeen, long monitorStart, long now) {
            String history = fcmHistory(reconnects, outages, longestOutage);
            if (state == FCM_CONNECTED && stall != null) {
                return new Verdict(Level.WARN, t("TCP 连接 ", "TCP connection ") + remote + t(" 还在，但", " still exists, but ") + stall + "\n" + history,
                        t("GMS 可能并没有连上 FCM，打开 FCM Diagnostics 确认；一直如此可在亮屏时切换一次网络让 GMS 重连", "GMS may not be connected to FCM. Check FCM Diagnostics. If this persists, switch networks while the screen is on to let GMS reconnect."));
            }
            if (state == FCM_CONNECTED) {
                String age = since - monitorStart < 120_000
                        ? t("FCMFix 开始监测时已连接，至今 ", "Connected before monitoring started; observed for ") + duration(now - since)
                        : t("已持续 ", "Connected for ") + duration(now - since);
                return new Verdict(Level.OK, t("已连接 ", "Connected to ") + remote + "\n" + age + "\n" + history, null);
            }
            if (state == FCM_UNOBSERVABLE) {
                String reason = remote != null
                        ? t("检测到 GMS 本机回环连接 ", "GMS has a local loopback connection to ") + remote
                        : t("近期仍有推送到达", "pushes were still received recently");
                return new Verdict(Level.INFO,
                        t("无法通过系统框架识别 FCM 连接（", "Cannot identify FCM connection from system framework (")
                                + reason + t("）", ")") + "\n" + history,
                        t("改写目标地址的透明代理（如 cgroup eBPF）或经代理走 443 端口时，系统框架无法识别原始连接；不影响推送，请以 FCM Diagnostics 和实际推送为准",
                                "Transparent proxies that rewrite the destination (such as cgroup eBPF) or proxied port 443 connections hide the original endpoint from the system framework. Delivery is unaffected; verify with FCM Diagnostics and actual pushes."));
            }
            String down = lastSeen > 0 ? t("，已断线约 ", "; disconnected for about ") + duration(now - lastSeen) : "";
            if (state == FCM_CONNECTING) {
                return new Verdict(Level.WARN, t("正在连接 ", "Connecting to ") + remote + t("，尚未成功", "; not connected yet") + down + "\n" + history,
                        t("一直停在这里，通常是 5228 端口被封或代理不通", "If this persists, port 5228 may be blocked or the proxy may be unavailable."));
            }
            if (state == FCM_NONE) {
                return new Verdict(Level.WARN, t("GMS 当前没有连接 FCM 服务器（5228–5230 端口，或 443 端口的 mtalk.google.com）", "GMS has no detected FCM connection (ports 5228–5230, or mtalk.google.com on port 443)")
                        + down + "\n" + history,
                        t("刚亮屏或刚切换网络时可能正在重连，稍后再查；一直如此通常是网络问题。经代理走 443 端口，或使用改写目标地址的透明代理（如 cgroup eBPF）时可能识别不到，以 FCM Diagnostics 和实际推送为准", "GMS may be reconnecting after wake-up or a network change. Check again shortly. A persistent failure usually indicates a network issue. Proxied port 443 connections or transparent proxies that rewrite the destination (such as cgroup eBPF) may not be detected; check FCM Diagnostics and actual push delivery."));
            }
            return new Verdict(Level.UNKNOWN, t("无法检测", "Cannot detect"), null);
        }

        public String fcmHistory(int reconnects, int outages, long longestOutage) {
            if (reconnects == 0 && outages == 0) return t("开机以来没有断线或重连", "No disconnections or reconnects observed since boot");
            StringBuilder text = new StringBuilder(t("开机以来", "Since boot: "));
            if (reconnects > 0) text.append(t("重连 ", "Reconnects: ")).append(reconnects).append(t(" 次", " times"));
            if (outages > 0) {
                if (reconnects > 0) text.append(t("，", ", "));
                text.append(t("断线 ", "Disconnections: ")).append(outages).append(t(" 次（最长约 ", " times (longest about ")).append(duration(longestOutage)).append(t("）", ")"));
            }
            if (outages == 0) text.append(t("，采样时未发现无连接；不能排除采样间隔内断线或推送延迟", "; every sample had a connection. Disconnections or push delays between samples cannot be ruled out."));
            return text.toString();
        }

        public Verdict appBucket(int bucket) {
            if (bucket == 45 || bucket == 50) {
                return new Verdict(Level.WARN, t("待机分组：", "Standby bucket: ") + bucketName(bucket),
                        t("系统会严格推迟该应用的后台任务，可能拉取不到消息内容。在应用的耗电设置中允许后台行为", "The system heavily delays background jobs for this app, which may prevent message retrieval. Allow background activity in its battery settings."));
            }
            return null;
        }
    }
}
