package com.kooritea.fcmfix.ui.model

import java.util.Locale

/** Presentation only. Stored event strings remain compatible with older hook processes. */
class ReportLanguage(val locale: Locale) {
    val chinese: Boolean = locale.language == "zh"

    fun text(chinese: String, english: String): String = if (this.chinese) chinese else english

    fun relativeTime(time: Long, now: Long = System.currentTimeMillis()): String {
        val minutes = (maxOf(0, now - time) / 60_000)
        return when {
            minutes < 1 -> text("刚刚", "just now")
            minutes < 60 -> text("$minutes 分钟前", "$minutes min ago")
            minutes < 1440 -> text("${minutes / 60} 小时前", "${minutes / 60} hr ago")
            else -> text("${minutes / 1440} 天前", "${minutes / 1440} d ago")
        }
    }

    /** Known protocol fragments only; unknown firmware messages are preserved verbatim. */
    fun wire(value: String?): String? {
        if (value == null || chinese) return value
        return wireFragments.fold(value) { result, (from, to) -> result.replace(from, to) }
    }

    companion object {
        private val wireFragments = listOf(
            "固件没有弱信号联网限制（没有 Hans 联网管控，Hans 中也没有弱信号场景）" to "No weak-signal network restriction in this firmware (no Hans network control or weak-signal scene)",
            "已识别 ColorOS 16 蓝牙管控实现，未包含此弱信号限制功能" to "Recognized the ColorOS 16 Bluetooth controller; this weak-signal restriction is absent",
            "固件的可疑组件名单只拦截 Activity 启动，不拦截广播和服务" to "The firmware blocks suspicious activities only, not broadcasts or services",
            "FCM 恢复连接" to "FCM connection restored",
            "FCM 已连接" to "FCM connected",
            "FCM 重连" to "FCM reconnected",
            "FCM 断线" to "FCM disconnected",
            "FCM 无响应" to "FCM unresponsive",
            "FCM 连接无法识别" to "FCM connection unobservable",
            "检测到本机回环连接 " to "local loopback connection ",
            "近期仍有推送到达" to "pushes received recently",
            "推送 → " to "Push → ",
            "网络断开" to "Network disconnected",
            "进入深度 Doze" to "Entered deep Doze",
            "退出深度 Doze" to "Left deep Doze",
            "亮屏" to "Screen on",
            "熄屏" to "Screen off",
            "不是当前默认网络" to "not the default network",
            "移动数据" to "Mobile data",
            "以太网" to "Ethernet",
            "网络" to "Network",
            "其他" to "Other",
            "旧连接最后一次见到于 " to "previous connection last seen at ",
            "旧连接持续 " to "previous connection lasted ",
            " 时还在线，此前已连接 " to " last seen connected, after ",
            "发出的数据没有得到回应" to "sent data received no response",
            "已连续重传 " to "consecutive retransmissions: ",
            "没有收到任何数据" to " without incoming data",
            "不计休眠时间" to "excluding sleep time",
            "断线约 " to "disconnected for about ",
            "无响应约 " to "unresponsive for about ",
            "不到 1 分钟" to "less than 1 min",
            "约 " to "about ",
            " 小时 " to " hr ",
            " 分钟" to " min",
            " 次" to "",
            "更早的 " to "Earlier entries: ",
            " 条已丢弃" to " discarded",
            " 条已删除" to " discarded",
            "（分身）" to " (clone)",
            "（用户未知）" to " (unknown user)",
            "（" to " (",
            "）" to ")",
            "，" to ", ",
            "：" to ": ",
        )
    }
}
