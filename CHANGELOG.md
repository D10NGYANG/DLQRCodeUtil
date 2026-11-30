# Changelog

## 1.0.0 — 2026-11-30

这是从 0.1.2 升级的破坏性版本。公共 Maven 与 Nexus 制品已发布并逐文件校验；完整测试、审查与未验证边界见平台说明。

- 改为 Kotlin Multiplatform 库，共享码型、配置与结果，提供 Android 与 iOS 原生相机入口。
- Android 提供 Activity Result 扫描页、可嵌入 `BarcodeScannerView` 和可复用灰度解码器；iOS 提供 `IosBarcodeScanner` 与可展示或嵌入的原生控制器。
- 支持 13 种常见一维/二维码及显式格式筛选；保留原始载荷，统一 UPC-A 结果。
- 修复旧实现格式 hints 被重置、主线程解码、帧方向及 stride 处理不完整、关闭后结果等待不结束、权限拒绝无明确结果等问题。
- 默认节流、后台分析、丢弃旧帧、复用灰度缓冲；按会话释放相机，避免全局取消宿主用例。
- 删除全局挂起扫描管理器、DLAppUtil / DLJetpackComposeUtil 依赖、无用 kapt / parcelize 配置及旧构建版本常量。
- 更新到 Kotlin 2.4.21、AGP 9.5.3、Gradle 9.9.3、CameraX 1.7.0、ZXing 3.5.4 等稳定依赖，构建与消费者兼容性分别验证。
- 新增使用、迁移、平台差异、性能策略和验证记录文档。

迁移步骤见 [migration-1.0.0.md](docs/migration-1.0.0.md)。
