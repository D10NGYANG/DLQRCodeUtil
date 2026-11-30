<h1 align="center">DLQRCodeUtil</h1>

<p align="center">
  <strong>Android · iOS 离线二维码与条形码扫描</strong><br>
  Kotlin Multiplatform 共享配置与结果，原生相机与可定制界面。
</p>

<p align="center">
  <a href="https://github.com/D10NGYANG/DLQRCodeUtil/releases/latest"><img src="https://img.shields.io/github/v/release/D10NGYANG/DLQRCodeUtil?label=release&amp;color=2563eb" alt="最新发布版本"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/D10NGYANG/DLQRCodeUtil?color=16a34a" alt="MIT License"></a>
  <a href="docs/platforms-and-performance.md#平台选择"><img src="https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&amp;logoColor=white" alt="Android API 26+"></a>
  <a href="docs/platforms-and-performance.md#平台选择"><img src="https://img.shields.io/badge/iOS-15.4%2B-111827?logo=apple&amp;logoColor=white" alt="iOS 15.4+"></a>
</p>

<p align="center">
  <a href="gradle/libs.versions.toml"><img src="https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?logo=kotlin&amp;logoColor=white" alt="Kotlin 2.4.21"></a>
  <a href="gradle/libs.versions.toml"><img src="https://img.shields.io/badge/CameraX-1.7.0-176B42" alt="CameraX 1.7.0"></a>
  <a href="gradle/libs.versions.toml"><img src="https://img.shields.io/badge/ZXing-3.5.4-2563eb" alt="ZXing 3.5.4"></a>
</p>

<p align="center">
  <a href="#界面预览">界面预览</a> ·
  <a href="#快速接入">快速接入</a> ·
  <a href="#android-使用">Android</a> ·
  <a href="#ios-使用">iOS</a> ·
  <a href="docs/platforms-and-performance.md">高级定制</a> ·
  <a href="docs/migration-1.0.0.md">迁移指南</a>
</p>

---

- **开箱即用**：直接打开内置扫描页，也可嵌入原生预览，自定义控件、手电筒、缩放与对焦。
- **首次安装即可离线扫描**：无需下载模型，不依赖 Google Play services。
- **13 种常见码型**：支持一维码与二维码，保留文本及有效前导零，适合设备 SN 输入。
- **明确的结果与生命周期**：区分成功、取消、权限拒绝和相机异常，结束后释放本次会话。
- **轻量接入**：库不强制引入 Compose 或 SwiftUI，Android 使用 CameraX + ZXing，iOS 使用系统 AVFoundation。

> **版本说明**：当前版本为 `1.0.1`。从 `0.1.2` 升级存在破坏性接口变化，请先阅读[迁移指南](docs/migration-1.0.0.md)。

## 界面预览

全屏相机、透明系统栏、绿色扫描线和圆形控件。以下图片由 **iOS 模拟器渲染真实内置 UI**，使用灰色模拟背景，**不调用相机、不包含实拍内容**；Android 内置页采用相同视觉风格。

<table align="center">
  <tr>
    <th align="center">默认扫码页</th>
    <th align="center">手电筒开启</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/screenshots/scanner-default.webp" width="260" alt="无相机模拟预览：白色关闭按钮、绿色扫描线和关闭状态的手电筒"></td>
    <td align="center"><img src="docs/assets/screenshots/scanner-torch.webp" width="260" alt="无相机模拟预览：手电筒开启时显示白色圆形按钮"></td>
  </tr>
</table>

<details>
<summary>查看横屏布局</summary>

<p align="center">
  <img src="docs/assets/screenshots/scanner-landscape.webp" width="720" alt="无相机模拟预览：横屏布局和手电筒开启状态">
</p>

</details>

[截图来源与隐私说明](docs/assets/screenshots/README.md) · [扫码页视觉约定](docs/scanner-ui.md)

## 快速接入

### 1. 添加公共 Maven 仓库

在消费者的 `settings.gradle.kts` 中添加：

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://raw.githubusercontent.com/D10NGYANG/maven-repo/main/repository")
        }
    }
}
```

### 2. 添加依赖

Android 项目：

```kotlin
dependencies {
    implementation("com.github.D10NGYANG:DLQRCodeUtil:1.0.1")
}
```

Kotlin Multiplatform 项目：

```kotlin
kotlin {
    sourceSets.commonMain.dependencies {
        implementation("com.github.D10NGYANG:DLQRCodeUtil:1.0.1")
    }
}
```

Gradle metadata 会选择对应平台变体。公共代码使用配置和结果模型，相机入口分别位于 `androidMain` / `iosMain`。只支持 Android AAR 的消费方式可显式选择 `DLQRCodeUtil-android:1.0.1`。

### 3. 对齐构建环境

| 项目 | 要求 / 已验证组合 |
| --- | --- |
| Android 运行环境 | Android 8.0 / API 26+ |
| iOS 运行环境 | iOS 15.4+；arm64 设备与 Apple Silicon 模拟器 |
| Kotlin 编译器 | **Kotlin Gradle plugin 2.4.21** |
| Android 消费者 | Java 17、compileSdk 37；已验证 AGP 9.5.3 + Gradle 9.9.3 |
| Android 示例 | 使用 Compose，compileSdk 37.1 |

**仅升级 AGP 不会自动对齐 Kotlin。** AGP 9.5 的内置 Kotlin 默认版本无法读取本库 Kotlin 2.4 metadata。已有 KMP / Compose 工程请统一 Kotlin 插件版本；普通 Android 工程按下面的官方方式配置。

<details>
<summary>普通 Android 工程如何选择 Kotlin 2.4.21</summary>

在根 `build.gradle.kts` 的 `plugins` 块之前添加：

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

Android 模块继续使用 AGP 内置 Kotlin，不额外应用 `org.jetbrains.kotlin.android`，也不关闭 metadata 版本校验。参考 [Android 官方说明](https://developer.android.com/build/migrate-to-built-in-kotlin)。

</details>

不再需要 `DLAppUtil`、`DLJetpackComposeUtil`，也不需要旧版的全包 `-keep` / `-dontwarn` 规则。

## Android 使用

在 `ComponentActivity` 中注册 Activity Result，按钮点击时启动：

```kotlin
private val scan = registerForActivityResult(ScanContract()) { result ->
    when (result) {
        is ScanResult.Success -> updateInput(result.barcode.rawText)
        ScanResult.Cancelled -> Unit // 保留原输入
        is ScanResult.Failure -> showError(result.error)
    }
}

// 按钮点击时调用；已知设备使用 Code 128，就只识别该码型。
scan.launch(ScanOptions(formats = setOf(BarcodeFormat.CODE_128)))
```

相关类型位于 `com.d10ng.qrcode`；`updateInput` / `showError` 是宿主业务回调。每次 Activity 创建时都应注册，并阻止按钮重复启动。内置页面负责相机权限，宿主不必提前申请。

Compose 使用 `rememberLauncherForActivityResult(ScanContract())`。可运行示例见 [Android demo](app/src/main/java/com/d10ng/qrcode/demo/MainActivity.kt)；嵌入扫描与低层解码见[高级定制](docs/platforms-and-performance.md#android-嵌入与定制)。

## iOS 使用

从 [Releases](https://github.com/D10NGYANG/DLQRCodeUtil/releases/latest) 下载静态 XCFramework，加入 Xcode target 并选择 **Do Not Embed**。宿主 `Info.plist` 需要声明：

```xml
<key>NSCameraUsageDescription</key>
<string>用于扫描设备条形码和二维码</string>
```

在宿主 `UIViewController` 中打开内置扫描页：

```swift
let scanner = IosBarcodeScanner { [weak self] result in
    self?.dismiss(animated: true)
    if let success = result as? ScanResult.Success {
        self?.updateInput(success.barcode.rawText)
    } else if let failure = result as? ScanResult.Failure {
        self?.showError(failure.error)
    }
}
present(scanner.viewController, animated: true)
```

先 `import DLQRCodeUtil`；`updateInput` / `showError` 由宿主实现。宿主负责关闭页面，每次扫描创建新实例。SwiftUI 包装、指定码型与子控制器嵌入的完整示例见 [iOS 集成](docs/platforms-and-performance.md#ios-集成)，也可直接运行 [iOS demo](iosDemo)。

## 码型与结果

| 二维码 | 一维码 |
| --- | --- |
| QR Code、Data Matrix、PDF417、Aztec | Code 128、Code 39、Code 93、EAN-13、EAN-8、UPC-A、UPC-E、ITF、Codabar |

```kotlin
val options = ScanOptions(
    formats = setOf(BarcodeFormat.QR_CODE, BarcodeFormat.CODE_128),
    cameraFacing = CameraFacing.BACK,
    scanIntervalMillis = 100,
)
```

- 默认识别全部 13 种码型。已知码制时收窄 `formats`，减少解码工作。
- `rawText` 不做 trim、数字化或业务解析；`00123456` 仍保留前导零。UPC-A 统一返回标准 12 位。
- 默认扫描间隔为 100 ms，允许 `0..10000`；0 关闭应用层节流。
- 普通画面没有识别到码会继续扫描；空文本不等于取消。

| 结果 | 处理方式 |
| --- | --- |
| `Success` | 读取 `barcode.rawText` 和 `barcode.format` |
| `Cancelled` | 用户关闭或返回，保留宿主原输入 |
| `Failure` | 按 `error` 区分权限、相机、配置或码型问题 |

完整错误类型、各平台差异和资源释放约定见[平台说明](docs/platforms-and-performance.md)。当前聚焦单次相机扫码，不提供相册入口、多码批量结果、Web 或桌面端实现。

## 文档导航

| 内容 | 入口 |
| --- | --- |
| 从旧版迁移 | [0.1.2 → 1.x 迁移指南](docs/migration-1.0.0.md) |
| 自定义界面、相机控制、灰度解码 | [平台与高级定制](docs/platforms-and-performance.md) |
| 包体、解码耗时、兼容矩阵和验收边界 | [性能与验证记录](docs/platforms-and-performance.md#工具链与验证记录) |
| 内置扫码页与无相机截图 | [界面说明](docs/scanner-ui.md) |
| 发布变化 | [Changelog](CHANGELOG.md) |

## 从源码构建

```shell
# Android 示例、正式构建与宿主测试
./gradlew :library:testAndroidHostTest :app:assembleDebug :app:assembleRelease

# iOS 模拟器测试与设备/模拟器 XCFramework（需 macOS + Xcode）
./gradlew :library:iosSimulatorArm64Test :library:assembleDLQRCodeUtilReleaseXCFramework

# 生成本地 Maven 仓库，产物位于 build/maven/
./gradlew :library:publishAllPublicationsToBuildRepository
```

工具链统一维护在 [版本目录](gradle/libs.versions.toml)与 [Gradle Wrapper](gradle/wrapper/gradle-wrapper.properties)。两端使用不同识别引擎，实物标签、弱光、反光及运动场景需在目标设备验收；截图与合成码测试不代表实物识别率。

## License

[MIT](LICENSE)。Android 识别核心 [ZXing](https://github.com/zxing/zxing) 使用 Apache-2.0；其他组件保留各自许可证。
