# 从 0.1.2 迁移到 1.0.0

1.0.0 是破坏性升级，旧的全局扫描管理器不再提供兼容入口。本文对应 2026-11-30 发布的 1.0.0；实际验收范围见平台说明。

## 依赖与构建

- 使用 `com.github.D10NGYANG:DLQRCodeUtil:1.0.0`，Gradle 根据目标平台选择变体；Android 专用坐标为 `DLQRCodeUtil-android:1.0.0`。
- 旧库要求宿主额外引入的 `DLAppUtil`、`DLJetpackComposeUtil` 已移除。只有宿主其他功能仍使用它们时才保留。
- ZXing 由库内部依赖提供，不再作为公开 API 暴露；不要依赖旧库传递引入的 `com.google.zxing` 类型。自定义低层解码请使用本库 `BarcodeDecoder`，或在宿主显式声明所需 ZXing 依赖。
- Android 最低版本仍为 API 26；Android 字节码目标升级到 Java 17。宿主需要可消费当前 AndroidX 的 compileSdk / AGP，具体 AAR 要求应由 Gradle 校验。
- 消费者 Kotlin Gradle plugin 对齐 **2.4.21**。AGP 9.5 系列内置 Kotlin 默认的 KGP 2.2.10 无法读取本库 Kotlin 2.4 metadata；这已在独立消费者构建中复现，不可用关闭 metadata 校验来绕过。本版构建使用 AGP 9.5.3。
- iOS 为新增能力，最低 iOS 15.4，支持 arm64 设备和 arm64 模拟器。Swift 使用静态 XCFramework；KMP 使用根坐标。
- 移除 README 旧示例中的 `-keep class com.d10ng.qrcode.** { *; }` 和 `-dontwarn com.d10ng.qrcode.**`。正常引用无须保留整个包；应以宿主 release/R8 构建结果验证。

依赖来源、构建命令与权限声明见 [README](../README.md)。1.0.0 已提供公共 Maven 产物，也可从源码生成本地 Maven 产物验证消费者。

普通 Android 工程如果没有 KMP / Compose 插件帮助对齐 Kotlin，在根 `build.gradle.kts` 的 `plugins` 块前增加以下 [官方支持的版本选择](https://developer.android.com/build/migrate-to-built-in-kotlin)：

```kotlin
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
    }
}
```

保留 AGP 内置 Kotlin，不重新应用 `org.jetbrains.kotlin.android`。已有 Kotlin 插件的项目应统一这些插件的版本。实测 AGP 9.5.3 + KGP 2.4.21 + Gradle 9.9.3、SDK 37 / Java 17 的独立 Android 宿主可通过根坐标解析 Android 变体，并完成 release/R8 构建；这不等同于所有更旧宿主已兼容。

## 接口替换

| 0.1.2 | 1.0.0 | 调用方需要调整 |
| --- | --- | --- |
| `QRCodeScanManager.instant.startScanActivity(activity)` | `registerForActivityResult(ScanContract())` | 在创建时注册，在按钮中 `launch(ScanOptions())` |
| 旧 README 中不存在的 `scanQRCode(activity)` | 同上 | 不再照旧方法名接入 |
| 挂起等待 `String`，空字符串表示取消/失败 | `ScanResult.Success / Cancelled / Failure` | 明确处理结果分支 |
| 全局 SharedFlow 和 Activity 弱引用 | Activity Result Registry | 不再共享扫描结果或持有扫描 Activity |
| `QRCodeScanView` / `CameraPreviewView` | `BarcodeScannerView` | 自定义页面管理权限、生命周期及释放 |
| `QRCodeAnalyzer` | `BarcodeAnalyzer` / `BarcodeDecoder` | 后台执行、自管相机时明确资源所有权 |
| 只面向 Android Compose | 公共模型 + 平台原生 UI | Compose / SwiftUI 包装各平台入口 |

旧代码：

```kotlin
scope.launch {
    val result = QRCodeScanManager.instant.startScanActivity(activity)
    if (result.isNotEmpty()) updateInput(result)
}
```

新代码应注册在 `ComponentActivity` 的成员初始化或创建阶段：

```kotlin
private val scan = registerForActivityResult(ScanContract()) { result ->
    when (result) {
        is ScanResult.Success -> updateInput(result.barcode.rawText)
        ScanResult.Cancelled -> Unit
        is ScanResult.Failure -> showError(result.error)
    }
}

// 按钮回调：旧业务仅扫二维码时显式保留二维码限制。
scan.launch(ScanOptions(formats = setOf(BarcodeFormat.QR_CODE)))
```

上述代码中的 `updateInput` / `showError` 是宿主业务回调。Compose 可运行示例见 [Android demo](../app/src/main/java/com/d10ng/qrcode/demo/MainActivity.kt)。不要重新把新接口封装成全局 SharedFlow；Activity Result 的恢复需要稳定注册，不能保证进程死亡前任意调用协程继续执行。

## 行为变化

1. **默认识别 13 种码型。** 要保持“仅二维码”请传 `setOf(BarcodeFormat.QR_CODE)`。已知设备标签码制时收窄集合可减少解码工作。
2. **成功、取消、失败分开。** 空字符串可以是合法载荷，不再以 `isEmpty()` 判定取消。权限拒绝会返回 `PERMISSION_DENIED`；普通画面没有检测到码会继续扫描。
3. **文本不做业务清洗。** 前导零、空白由库保留；SN 回填方按真实业务规则决定是否去首尾空白，不能转换为数字。UPC-A 在两端统一 12 位，仅去掉 iOS 以 EAN-13 表示 UPC-A 时附加的那一位 0。
4. **一次会话只有一个最终结果。** 成功或失败后会释放相机用例；再次扫描重新 `launch` / `bindToLifecycle` / 创建 iOS 扫描器。关闭和返回不再留下挂起等待者。
5. **相机由实例管理。** Android `BarcodeScannerView.close()` 释放资源且不发取消回调；自定义页面自己决定取消行为。iOS `close()` / `cancel()` 会在未完成时返回 `Cancelled`，宿主仍需关闭界面。
6. **不再锁定竖屏。** 预览及帧方向跟随设备/窗口变化；实际横竖屏识别仍需用目标手机和标签验收。

## 消费者验收清单

- 确认依赖解析、debug 与 release/R8 构建；删除旧 API 调用和不再需要的工具库。
- 用真实 QR 和业务条形码确认格式、原始字符串、前导零；不要只测二维码。
- 确认系统返回、界面关闭、权限拒绝/设置恢复、连续打开不会覆盖原有输入或重复回调。
- 确认旋转、后台/前台、切走页面与结束会话后，相机资源可供宿主其他功能使用。
- 首次安装后断网识别，不预热联网；回到业务页后蓝牙搜索/筛选仍能正常工作。
- iOS 确认 Info.plist 用途声明、宿主 dismiss、嵌入子控制器生命周期与 `close()`。

库的测试与发布状态、尚未验证的边界统一记录在[平台和性能说明](platforms-and-performance.md#工具链与验证记录)。
