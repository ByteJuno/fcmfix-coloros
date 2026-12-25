package com.kooritea.fcmfix.ui.data

import com.kooritea.fcmfix.util.ConfigSnapshot

/** The options in LSPosed's remote preferences; system_server reads them through ConfigSnapshot. */
data class ModuleConfig(
    val allowList: Set<String> = emptySet(),
    /** FCM apps unticked while auto-allow is on. */
    val excludeList: Set<String> = emptySet(),
    val autoAllowFcm: Boolean = false,
    /** disableAutoCleanNotification */
    val keepNotifications: Boolean = false,
    /** includeIceBoxDisableApp */
    val iceBox: Boolean = false,
    /** adaptiveWifiHeartbeat */
    val adaptiveWifiHeartbeat: Boolean = false,
) {
    fun digest(): String = ConfigSnapshot.digest(
        allowList, excludeList, autoAllowFcm, keepNotifications, iceBox, adaptiveWifiHeartbeat,
    )

    /** Same rule as ConfigSnapshot.allows in system_server. */
    fun allows(packageName: String, includeFcm: Boolean): Boolean =
        packageName in allowList || (autoAllowFcm && includeFcm && packageName !in excludeList)

    /** Allowed by the auto-allow switch rather than ticked by hand. */
    fun allowsAutomatically(packageName: String, includeFcm: Boolean): Boolean =
        packageName !in allowList && allows(packageName, includeFcm)

    /**
     * With auto-allow on, an FCM app is ticked by leaving the exclude list and unticked by
     * joining it; other apps use the manual allow list either way.
     */
    fun withAllowed(packageName: String, includeFcm: Boolean, allowed: Boolean): ModuleConfig {
        val automatic = autoAllowFcm && includeFcm
        return if (allowed) {
            copy(
                excludeList = excludeList - packageName,
                allowList = if (automatic) allowList else allowList + packageName,
            )
        } else {
            copy(
                allowList = allowList - packageName,
                excludeList = if (automatic) excludeList + packageName else excludeList,
            )
        }
    }
}
