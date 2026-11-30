# DLQRCodeUtil 1.0.1

离线二维码与条形码扫描库，支持 **Android 8.0 / API 26+** 和 **iOS 15.4+**。Kotlin Multiplatform 共享配置、码型与结果；Android 使用 CameraX + ZXing Java，iOS 使用系统 AVFoundation。库本身不依赖 Compose、SwiftUI、Google Play services 或在线模型。

**1.0.0 是破坏性升级，已于 2026-11-30 发布到公共 Maven 与 Nexus。** 从 0.1.2 升级请先读[迁移说明](docs/migration-1.0.0.md)。

当前 `1.0.1` 恢复了原版沉浸式扫码界面、圆形控件和绿色扫线动画，接口兼容 `1.0.0`。内置扫码页的视觉约定与验证范围见[扫码界面说明](docs/scanner-ui.md)。

## 能力与范围

- 单次扫描：成功、取消、权限拒绝和相机错误有明确结果；成功后停止本次会话。
- 13 种码型：QR_CODE、CODE_128、CODE_39、CODE_93、EAN_13、EAN_8、UPC_A、UPC_E、ITF、CODABAR、DATA_MATRIX、PDF_417、AZTEC。
- 开箱即用的扫描页，也可嵌入原生预览，自定义按钮、提示、手电筒、缩放和对焦。
- 识别保留文本及有效前导零，不解析 SN、URL 或其他业务字段；UPC-A 统一返回标准 12 位。
- 首次安装即可离线识别；不下载模型。当前不提供相册入口、多码批量结果、Web 或桌面端实现。

两端使用不同引擎，不保证对模糊、反光、破损标签有相同识别率。性能策略、平台差异、深入定制与验证边界见[平台和性能说明](docs/platforms-and-performance.md)。

## 添加依赖

发布坐标为 `com.github.D10NGYANG:DLQRCodeUtil:1.0.1`。也可从源码生成本地 Maven 产物：

```shell
./gradlew :library:publishAllPublicationsToBuildRepository
```

产物位于 `build/maven/`。发布后的公共 Maven 地址沿用原项目仓库，在消费者的 `settings.gradle.kts` 中添加：

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        // 本地验证：maven { url = uri("/absolute/path/to/DLQRCodeUtil/build/maven") }
        maven { url = uri("https://raw.githubusercontent.com/D10NGYANG/maven-repo/main/repository") }
    }
}
```

Android 工程通过 Gradle metadata 自动选择 Android 变体：

```kotlin
dependencies {
    implementation("com.github.D10NGYANG:DLQRCodeUtil:1.0.1")
}
```

KMP 工程放在公共依赖中：

```kotlin
kotlin {
    sourceSets.commonMain.dependencies {
        implementation("com.github.D10NGYANG:DLQRCodeUtil:1.0.1")
    }
}
```

公共代码只能使用 `BarcodeFormat`、`CameraFacing`、`ScanOptions`、`Barcode`、`ScanResult` 和 `ScanError`；相机入口分别位于 `androidMain` / `iosMain`。不支持 Gradle metadata 的 Android 消费方式可显式选择 `DLQRCodeUtil-android:1.0.1`。不再需要 DLAppUtil、DLJetpackComposeUtil 或旧版全包 `-keep` / `-dontwarn` 规则。

### Android 消费者的 Kotlin 版本

本版使用 Kotlin 2.4.21 发布，消费者也按 **Kotlin Gradle plugin 2.4.21** 对齐。AGP 9.5 系列的内置 Kotlin 默认仍为 KGP 2.2.10；只升级到本版使用的 AGP 9.5.3 不足以读取本库的 Kotlin 2.4 metadata。已在独立 Android 消费工程复现默认版本的编译错误，显式对齐后通过 release/R8。

如果宿主尚未通过 KMP / Compose 等插件选定 KGP 2.4.21，可按 [Android 官方方式](https://developer.android.com/build/migrate-to-built-in-kotlin)在根 `build.gradle.kts` 的 `plugins` 块之前添加：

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

Android 模块继续只应用 `com.android.application`，使用 AGP 内置 Kotlin；不额外应用 `org.jetbrains.kotlin.android`，也不关闭 metadata 版本校验。已有 KMP / Compose 工程统一其 Kotlin 相关插件版本即可，避免同一构建混用多个 KGP 版本。

## Android：最简扫描页

库 Manifest 已声明相机权限和可选相机硬件，内置页面处理运行时权限。宿主无需先申请权限，也不要直接启动内部 Activity。

```kotlin
import androidx.activity.ComponentActivity
import com.d10ng.qrcode.ScanContract
import com.d10ng.qrcode.ScanOptions
import com.d10ng.qrcode.ScanResult

class MainActivity : ComponentActivity() {
    private val scan = registerForActivityResult(ScanContract()) { result ->
        when (result) {
            is ScanResult.Success -> showSn(result.barcode.rawText)
            ScanResult.Cancelled -> Unit // 保留原输入
            is ScanResult.Failure -> showError(result.error.name)
        }
    }

    fun onScanClicked() = scan.launch(ScanOptions())

    private fun showSn(text: String) { /* 回填宿主输入框 */ }
    private fun showError(message: String) { /* 宿主错误提示 */ }
}
```

像其他 Activity Result Contract 一样，在每次 Activity 创建时无条件注册，并保持注册顺序；不要在按钮回调里临时注册。宿主按钮应阻止重复启动。

Compose 可直接包装这个 Contract。下例只扫描已知的 Code 128 标签，保留取消前的输入：

```kotlin
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.d10ng.qrcode.*

@Composable
fun ScanSnButton(onSn: (String) -> Unit) {
    var scanning by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
        scanning = false
        when (result) {
            is ScanResult.Success -> onSn(result.barcode.rawText)
            ScanResult.Cancelled -> Unit
            is ScanResult.Failure -> error = "扫描失败：${result.error}"
        }
    }
    Column {
        Button(enabled = !scanning, onClick = {
            scanning = true
            error = null
            scan.launch(ScanOptions(formats = setOf(BarcodeFormat.CODE_128)))
        }) { Text("扫描 SN") }
        error?.let { Text(it) }
    }
}
```

不能根据 `00123456` 这样的文本推断码制。请用实际标签确认格式；未知码制可用默认的 13 种集合。Compose 依赖由宿主自行选择，库不会强制引入。

## iOS：UIKit / SwiftUI

构建供 Swift 使用的静态 XCFramework：

```shell
./gradlew :library:assembleDLQRCodeUtilReleaseXCFramework
```

将 `library/build/XCFrameworks/release/DLQRCodeUtil.xcframework` 加入 Xcode target，静态框架选择 **Do Not Embed**；支持 iPhone arm64 和 Apple Silicon 模拟器 arm64。在宿主 `Info.plist` 中声明：

```xml
<key>NSCameraUsageDescription</key>
<string>用于扫描设备条形码和二维码</string>
```

`IosBarcodeScanner` 提供可直接展示或嵌入的 `viewController`。UIKit 的最简入口与 SwiftUI 包装示例见[平台和性能说明中的 iOS 集成](docs/platforms-and-performance.md#ios-集成)。扫描器自己申请相机权限并返回结果，**宿主负责 dismiss 或移除控制器**。每个扫描器只完成一次扫描，再扫需新建实例。

## 配置与结果

```kotlin
val options = ScanOptions(
    formats = setOf(BarcodeFormat.QR_CODE, BarcodeFormat.CODE_128),
    cameraFacing = CameraFacing.BACK,
    scanIntervalMillis = 100,
)
```

`formats` 不允许为空；`scanIntervalMillis` 范围是 `0..10000`，默认 100 ms，0 关闭应用层节流。Android 最多每 100 ms 开始一次分析，不承诺固定 10 FPS；iOS 限制结果处理频率，并在硬件允许时调整采集帧率。不要将文本转换为数字后再回填 SN。

| 结果 | 含义 |
| --- | --- |
| `ScanResult.Success` | `barcode.rawText` 与 `barcode.format`；正常的空文本不等于取消 |
| `ScanResult.Cancelled` | 用户关闭或返回 |
| `Failure(PERMISSION_DENIED)` | 相机权限被拒绝；宿主提供说明或设置入口 |
| `Failure(CAMERA_UNAVAILABLE)` | 选择的相机不存在或不可用 |
| `Failure(CAMERA_ERROR)` | 相机/帧处理异常；可显示提示后重新开始新会话 |
| `Failure(INVALID_OPTIONS)` | 配置错误；iOS 也用于缺少相机用途声明 |
| `Failure(UNSUPPORTED_FORMAT)` | 当前相机无法提供请求的完整码型集合 |

`Failure.message` 是可空诊断信息，不应作为业务判断条件；按 `error` 判断。普通画面里没有识别到码不是失败结果，会继续扫描。详细的嵌入视图、低层解码器和资源释放约定见[定制说明](docs/platforms-and-performance.md#android-嵌入与定制)。

## 开发与验证

当前工具链版本统一在 `gradle/libs.versions.toml` 与 Gradle Wrapper 中维护。构建需要 JDK 17+；本次开发使用 JDK 21、Android SDK 37 / 37.1、Xcode 27.2。库 Android 字节码目标为 Java 17；demo 使用 Compose，要求 SDK 37.1。工具链矩阵与测试结果见[平台和性能说明](docs/platforms-and-performance.md#工具链与验证记录)。

```shell
./gradlew :library:testAndroidHostTest :app:assembleDebug :app:assembleRelease
./gradlew :library:compileKotlinIosArm64 :library:compileKotlinIosSimulatorArm64
./gradlew :library:iosSimulatorArm64Test
./gradlew :library:assembleDLQRCodeUtilReleaseXCFramework
```

真实相机识别率、低光和反光、冷启动离线、权限拒绝、旋转、前后台与重复打开需要设备验收；编译成功或合成条码单测不能代替这些结果。

## License

[MIT](LICENSE)。Android 解码使用 [ZXing](https://github.com/zxing/zxing)（Apache-2.0）；其他组件保留各自许可证。
