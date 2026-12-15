# FCMFix ColorOS

**简体中文** | [English](README_EN.md)

修复**国行 ColorOS 16 / 17** 拦截 Google FCM 推送的 LSPosed 模块：应用被划掉或被系统停止后，仍能及时收到推送。
需要 **Root + LSPosed**（libxposed API 100 及以上）。

基于 [kooritea/fcmfix](https://github.com/kooritea/fcmfix) 53 版。已在一加 15（PLK110）上验证，其他 ColorOS 16 / 17 机型可能可用，
但未经同等级验证。不是 ColorOS 国行请用上游版本。

## 安装

1. 从 [Release](https://github.com/ByteJuno/fcmfix-coloros/releases/latest) 或 LSPosed 模块仓库安装。
2. 在 LSPosed 中启用模块，作用域**同时勾选**“系统框架”和“电池（`com.oplus.battery`）”，然后重启手机。
3. 打开 FCMFix，放行需要推送的应用，或开启“自动放行包含 FCM 的应用”，并确认这些应用的通知权限已开启。

界面支持简体中文和 English，默认跟随系统；可在“设置 → 语言 / Language”中切换。
Android 13 及以上也可以在系统的应用语言设置中切换。自查结果和时间线会使用所选语言，原始系统日志保留原文。

不要同时启用两个 FCMFix。从旧包名 `com.fcmfix.coloros` 或 `com.kooritea.fcmfix.op15` 迁移时不能覆盖安装，请先停用并卸载旧版。

更新通知：Telegram 频道 [@ByteJuno](https://t.me/ByteJuno)，新版本发布、构建结果都会推送，欢迎关注。

## 能解决什么

- 划掉后台、被系统清理或处于“已停止”状态的应用，FCM 仍能唤醒它并显示通知；
- 推送到达后，应用不会马上被再次冻结或断网，能及时拉取消息内容；
- GMS、Play 商店等 Google 核心服务不再被禁止联网，熄屏、Doze 和“睡眠待机优化”期间保持连接。

## 不能解决什么

- GMS 连不上 FCM 服务器：常见于 DNS 污染或 5228–5230 端口被封，需要自行解决网络（[判断方法](docs/report-issue.md#fcm-断开网络问题还是系统限制)）；
- 应用不使用 FCM、服务器没有发送消息，或 Google Play 服务未登录、被禁用；
- 系统整机断网，例如深度睡眠直接关闭 Wi‑Fi / 移动数据；
- 工作资料、应用分身和多用户下的推送（未承诺支持）。

本模块不安装或替代 GMS，也不是推送服务器、代理或保活工具。

## 诊断与反馈

“诊断”页可以选择主应用或分身做 5 分钟投递测试，查看今天、近 7 天和近 30 天的投递统计。睡前开启夜间诊断，满 4 小时后首次自查会生成摘要。统计和时间线记录 GMS 发起的投递，通知是否出现由你确认。历史保存在本机，可从诊断页清空。

“状态”页可在 OTA 后对比 Hook 变化。公开反馈优先导出脱敏摘要，完整报告需要 Root 且包含原始日志和网络信息。详见[自查和反馈](docs/report-issue.md)。

## 风险与隐私

- 这是 system_server 级别的 Hook，安装前请保留进入安全模式或禁用 LSPosed 模块的恢复手段。
  OTA 后 Hook 可能与固件不匹配，此时保持系统原行为，并在“状态”页显示失配；
- APK 不申请 `INTERNET` 权限，不经过任何服务器中转；导出的报告只保存在本机，由你决定是否分享。

## 文档

- [遇到问题](docs/report-issue.md)：自查、导出报告、常见问题
- [工作原理](docs/how-it-works.md)：ColorOS 的限制位置、模块改了什么、与上游的区别
- [固件核对记录](docs/firmware-notes.md)：各固件上的 Hook 点与实测
- [开发说明](docs/development.md)：信任边界、构建与发布

## 许可证

本项目和上游 fcmfix 都以 [MIT](LICENSE) 授权，第三方组件见 [NOTICE](NOTICE)。
