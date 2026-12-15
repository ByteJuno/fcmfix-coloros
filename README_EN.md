# FCMFix ColorOS

[简体中文](README.md) | **English**

An LSPosed module that fixes **China-ROM ColorOS 16 / 17** blocking Google FCM push notifications, so apps still receive push messages promptly after being swiped away or stopped by the system.
Requires **Root + LSPosed** (libxposed API 100 or higher).

Based on [kooritea/fcmfix](https://github.com/kooritea/fcmfix) v53. Verified on OnePlus 15 (`PLK110`). Other ColorOS 16 / 17 devices may work, though they have not received the same level of verification. If you are not running China-ROM ColorOS, use the upstream version instead.

## Installation

1. Install the APK from [Releases](https://github.com/ByteJuno/fcmfix-coloros/releases/latest) or the LSPosed Module Repository.
2. Enable the module in LSPosed, select **both** **System Framework** and **Battery (`com.oplus.battery`)** in its scope, then reboot your device.
3. Open FCMFix, allow the apps that need push notifications (or enable **Auto-allow apps using FCM**), and make sure notification permissions are enabled for those apps.

The UI, self-check results, and timeline support both **English** and **简体中文**, following the system language by default. You can switch languages in **Settings → Language** (Android 13+ also supports the system per-app language picker). Raw system logs are kept unchanged.

Do not enable two FCMFix modules at the same time. When migrating from legacy package names `com.fcmfix.coloros` or `com.kooritea.fcmfix.op15`, an in-place upgrade is not supported — disable and uninstall the old version first.

Update announcements: follow the Telegram channel [@ByteJuno](https://t.me/ByteJuno) for new releases and build notifications.

## What It Fixes

- Apps swiped away from recents, cleared by the system, or placed in the "stopped" state can still be woken up by FCM to deliver notifications.
- After a push arrives, the app is not immediately frozen or cut off from the network again, giving it time to fetch message contents.
- Core Google services such as GMS and Play Store are no longer blocked from network access and stay connected during screen-off, Doze, and Sleep Standby Optimization.

## What It Cannot Fix

- GMS failing to connect to FCM servers: commonly caused by DNS pollution or blocked ports 5228–5230, which requires fixing your network setup ([how to diagnose](docs/report-issue.md#fcm-断开网络问题还是系统限制), in Chinese).
- Apps that do not use FCM, servers that did not send a message, or Google Play Services being disabled or signed out.
- System-wide network disconnection (e.g., deep sleep disabling Wi-Fi / mobile data outright).
- Push notifications in Work Profiles, App Cloner, or multi-user environments (not guaranteed).

This module does not install or replace GMS, and it is not a push relay, proxy, or keep-alive tool.

## Diagnostics and reports

Use **Diagnostics** to test a single app or clone for five minutes, review local trends for today, 7 or 30 days, and start overnight monitoring. The first check after four hours produces an overnight summary. Counts track GMS delivery attempts. Confirm notification display manually. Clear local history on this tab.

**Status** compares hook results after firmware updates. For public feedback, export the redacted summary. Full reports require root and contain raw logs and network information.

## Risks & Privacy

- This module hooks into `system_server`. Before installing, make sure you have a recovery path (such as Safe Mode or disabling LSPosed modules). If an OTA update changes firmware internals and causes a hook mismatch, the module falls back to default system behavior and reports the mismatch on the **Status** page.
- The APK does not request the `INTERNET` permission and never relays traffic through any server. Exported diagnostic reports stay strictly on your device until you choose to share them.

## Documentation

> Note: Detailed docs are currently written in Chinese.

- [Troubleshooting & Reporting Issues](docs/report-issue.md): self-check, exporting reports, FAQ
- [How It Works](docs/how-it-works.md): where ColorOS restricts FCM, what this module changes, and differences from upstream
- [Firmware Verification Notes](docs/firmware-notes.md): hook points and real-device test notes per firmware
- [Development Guide](docs/development.md): trust boundaries, building, and releasing

## License

Both this project and upstream `fcmfix` are licensed under the [MIT License](LICENSE). See [NOTICE](NOTICE) for third-party components.
