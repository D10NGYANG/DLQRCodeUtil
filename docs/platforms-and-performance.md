# 平台、定制与性能

本文对应 1.0.0。版本调研日期：2026-11-30。已实现能力、工程验证和真实相机表现分别记录；不把单测或编译通过当作设备识别率结论。

## 平台选择

| 平台 | 最低系统 / 目标 | 相机与识别 | 交付方式 |
| --- | --- | --- | --- |
| Android | API 26 / Android 8.0 | 官方 CameraX + ZXing Java 3.5.4 | KMP Android 变体、AAR |
| iOS | iOS 15.4；设备 arm64、模拟器 arm64 | 官方 AVFoundation metadata | KMP iOS 变体、静态 XCFramework |
| 桌面 JVM | 未实现 | ZXing 可复用，但摄像头采集没有跨操作系统的官方统一入口 | 本版不发布空壳 target |
| Web | 未实现 | 摄像头权限、浏览器条码 API 的码型和兼容性需要独立验证 | 本版不发布空壳 target |
| macOS | 未实现 | AVFoundation 路线可行，仍需单独实现 AppKit 预览、权限与生命周期 | 不能直接把 iOS UIKit 实现当作 macOS 支持 |

Android 没有满足本项目包体目标且覆盖这些码型的系统解码 API，因此保留一个必要的第三方识别核心 ZXing。没有引入 ML Kit 的模型和多 ABI 原生解码库；iOS 直接使用系统识别，不额外带模型。库不发起网络请求或申请网络权限，识别无需 Google Play services。应用其他 SDK 的网络行为不属于本库能力声明。

Compose / SwiftUI 只用于宿主包装，不作为共享库的强依赖。此处共享的是业务数据和结果协议，平台相机各自遵循原生生命周期，避免为了统一 UI 引入整套跨平台 UI 运行时。

## 码型与载荷约定

两端公开同一组 13 种码型：QR_CODE、CODE_128、CODE_39、CODE_93、EAN_13、EAN_8、UPC_A、UPC_E、ITF、CODABAR、DATA_MATRIX、PDF_417、AZTEC。iOS 会检查当前相机可用的 metadata 类型；无法满足请求集合时返回 `UNSUPPORTED_FORMAT`，不会静默缩小集合。

`Barcode.rawText` 不做 trim、数字化、URL 解析或 SN 提取。Code 128 的 `00123456` 仍为 `00123456`。**UPC-A 是码制规范化例外**：iOS 以 EAN-13 提供 UPC-A 时会补一个 0；请求集合包含 UPC_A 且得到以 0 开头的 13 位 EAN-13 时，库只移除这一位补位并返回 UPC_A 的 12 位，保留载荷自身前导零。只请求 EAN_13 时保留完整 13 位；同时请求两者时 UPC_A 优先，与 Android ZXing 对齐。

格式集合不等于所有码型在各种尺寸、光照和设备上的识别率相同。前置相机可能缺少自动对焦；需要用实际标签验证前置场景。当前不承诺 GS1 业务字段解析、二进制载荷、同帧多码结果或跨引擎一致的错误容忍度。

## Android 嵌入与定制

内置 `ScanContract` 最简单；自定义界面使用 `BarcodeScannerView`。调用所有视图方法必须在主线程。宿主先取得 CAMERA 权限，再绑定正确的 `LifecycleOwner`；页面移除时 `close()`。绑定后成功/失败最多回调一次，回调在主线程，且本次相机用例已释放。

```kotlin
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.d10ng.qrcode.*

class CustomScanActivity : ComponentActivity() {
    private lateinit var scanner: BarcodeScannerView
    private val options = ScanOptions(formats = setOf(BarcodeFormat.CODE_128))
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startScanning()
        else onScanResult(ScanResult.Failure(ScanError.PERMISSION_DENIED))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scanner = BarcodeScannerView(this)
        setContentView(scanner) // 可放进宿主布局，并在其上叠加自定义控件。
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startScanning()
        } else if (savedInstanceState == null) {
            permission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startScanning() = scanner.bindToLifecycle(this, options, ::onScanResult)

    private fun onScanResult(result: ScanResult) {
        val text = when (result) {
            is ScanResult.Success -> result.barcode.rawText
            ScanResult.Cancelled -> "已取消"
            is ScanResult.Failure -> "扫描失败：${result.error}"
        }
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onDestroy() {
        if (::scanner.isInitialized) scanner.close()
        super.onDestroy()
    }
}
```

示例 Activity 需在宿主 Manifest 注册。实际业务中应把结果交给自身结果/导航机制，并给权限被永久拒绝的用户提供设置入口。Fragment 使用 `viewLifecycleOwner`，在 `onDestroyView()` 关闭；Compose 使用 `AndroidView` 包装并在释放时关闭，不要在每次重组时重新绑定。

- `previewView`：公开 CameraX `PreviewView`，可调整 scaleType、观察预览状态、叠加宿主控件。
- `camera`：相机就绪后非空，可读取 CameraX 能力和缩放范围。
- `setTorchEnabled(Boolean)`：没有闪光灯或尚未就绪时返回 null；否则返回 Future，需处理控制失败。
- `setZoomRatio(Float)`：比率需有限且大于 0，CameraX 会通过 Future 报告超出硬件范围。
- `focusAt(x, y)`：坐标相对于 `previewView`，需在其宽高范围内。
- `close()`：停止分析并只解除当前实例的用例绑定，不调用全局 `unbindAll()`；不发取消结果。宿主自定义取消按钮自行回传取消。

视图脱离窗口会关闭会话，重新挂回时应再次 `bindToLifecycle`。后台/前台由 CameraX Lifecycle 控制；成功后再扫也要再次绑定。

### 自管相机或图像输入

Android `BarcodeDecoder` 可以在后台直接解码 8-bit Y/灰度平面，无需使用本库界面：

```kotlin
val decoder = BarcodeDecoder(
    formats = setOf(BarcodeFormat.CODE_128),
    tryHarder = false,
    tryInverted = false,
)
// 在后台线程执行；yBuffer 是 ByteBuffer，源图像的 row/pixel stride 必须真实正确。
val barcode = decoder.decode(
    luminance = yBuffer,
    width = width,
    height = height,
    rowStride = rowStride,
    pixelStride = pixelStride,
    rotationDegrees = 90,
)
```

没有识别结果返回 null；非法尺寸、旋转或缓冲范围抛出 `IllegalArgumentException`。支持 0/90/180/270 度及原始帧坐标内裁剪；输入 ByteBuffer 的当前位置是平面起点，调用不改变其位置。单实例内部串行化调用并复用缓冲，适合连续帧；不会自动释放调用方持有的图像。

已使用 CameraX `ImageAnalysis` 的宿主可以使用 `BarcodeAnalyzer(options, decoder, onResult)`，把它交给后台单线程 executor。Analyzer 会在所有路径关闭 ImageProxy，最终结果发生在该 executor，宿主需要切回主线程更新 UI。成功/错误是终态；结束时清除 analyzer、调用 `close()` 并关闭自己创建的 executor。回调和相机所有权应由同一个会话管理，不能和 `BarcodeScannerView` 的内部分析器同时接管同一帧。

`tryHarder` 和 `tryInverted` 是低层 Android 选项，默认关闭；它们可能增加每帧成本，不是假定适用于所有设备的性能优化。

## iOS 集成

Swift 导出入口为 `IosBarcodeScanner`，持有 `viewController: UIViewController`，避免直接向 Swift 导出 Kotlin 的 UIKit 子类。保留 scanner 引用以便控制或释放。所有公开控制方法和结果回调在主线程；一次实例只有一个结果，宿主负责关闭页面。

### UIKit 完整扫描页

```swift
import UIKit
import DLQRCodeUtil

final class HostViewController: UIViewController {
    private var scanner: IosBarcodeScanner?
    var onBarcode: ((String) -> Void)?
    var onError: ((ScanError) -> Void)?

    func scanBarcode() {
        guard scanner == nil else { return }
        let scanner = IosBarcodeScanner { [weak self] result in
            guard let self else { return }
            self.dismiss(animated: true)
            self.scanner = nil
            if let success = result as? ScanResult.Success {
                self.onBarcode?(success.barcode.rawText)
            } else if let failure = result as? ScanResult.Failure {
                self.onError?(failure.error)
            }
            // Cancelled 保留宿主原有输入。
        }
        self.scanner = scanner
        present(scanner.viewController, animated: true)
    }
}
```

指定码制时使用完整构造器，Swift 中 Kotlin 默认参数不会自动生成全部重载：

```swift
let options = ScanOptions(
    formats: [.qrCode, .code128],
    cameraFacing: .back,
    scanIntervalMillis: 100
)
let scanner = IosBarcodeScanner(options: options, showControls: true) { result in
    // 处理结果后由宿主关闭 scanner.viewController。
}
```

### SwiftUI 完整扫描页

```swift
import SwiftUI
import DLQRCodeUtil

struct BarcodeScannerScreen: UIViewControllerRepresentable {
    let onResult: (ScanResult) -> Void

    final class Coordinator {
        var scanner: IosBarcodeScanner?
        var deliver: ((ScanResult) -> Void)?
    }
    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> UIViewController {
        let coordinator = context.coordinator
        coordinator.deliver = onResult
        let scanner = IosBarcodeScanner { [weak coordinator] result in
            coordinator?.deliver?(result)
        }
        coordinator.scanner = scanner
        return scanner.viewController
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {
        context.coordinator.deliver = onResult
    }

    static func dismantleUIViewController(_ controller: UIViewController, coordinator: Coordinator) {
        coordinator.deliver = nil
        coordinator.scanner?.close()
        coordinator.scanner = nil
    }
}

struct ScanSnView: View {
    @State private var showingScanner = false
    @State private var sn = ""
    @State private var error: String?

    var body: some View {
        VStack {
            TextField("SN", text: $sn)
            Button("扫描 SN") { showingScanner = true }
            if let error { Text(error) }
        }
        .fullScreenCover(isPresented: $showingScanner) {
            BarcodeScannerScreen { result in
                showingScanner = false
                if let success = result as? ScanResult.Success {
                    sn = success.barcode.rawText
                    error = nil
                } else if let failure = result as? ScanResult.Failure {
                    error = failure.error.name
                }
            }
            .ignoresSafeArea()
        }
    }
}
```

### 嵌入与自定义控件

使用 `showControls: false` 隐藏内置关闭/手电筒/提示。按 UIKit 子控制器合同挂载并移除；不要只把 `view` 放进布局而省略控制器生命周期。

```swift
import UIKit
import DLQRCodeUtil

final class EmbeddedScannerHost: UIViewController {
    private var scanner: IosBarcodeScanner?
    var onResult: ((ScanResult) -> Void)?

    func startScanner(in container: UIView) {
        guard scanner == nil else { return }
        let options = ScanOptions(formats: [.code128], cameraFacing: .back, scanIntervalMillis: 100)
        let scanner = IosBarcodeScanner(options: options, showControls: false) { [weak self] result in
            self?.removeScanner()
            self?.onResult?(result)
        }
        self.scanner = scanner
        let child = scanner.viewController
        addChild(child)
        child.view.frame = container.bounds
        child.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        container.addSubview(child.view)
        child.didMove(toParent: self)
    }

    func removeScanner() {
        guard let scanner else { return }
        self.scanner = nil
        scanner.close() // 未完成时最终回调 Cancelled；完成后重复调用无效。
        let child = scanner.viewController
        child.willMove(toParent: nil)
        child.view.removeFromSuperview()
        child.removeFromParent()
    }
}
```

`pause()` / `resume()` 控制可恢复暂停；`close()` / `cancel()` 结束会话，不能再恢复。`setTorchEnabled(enabled:)`、`setZoomRatio(ratio:)`、`focusAt(x:y:)` 可接宿主按钮和手势；缩放必须是有限的且不小于 1，实际值会限制到硬件范围。`previewLayer` 可用于预览配置；`setRegionOfInterest(x:y:width:height:)` 在相机就绪及布局完成后使用控制器 view 坐标，区域必须与画面相交。每次方向/布局变化后重新计算需要固定视觉区域的 ROI。

缺少 `NSCameraUsageDescription` 返回 `INVALID_OPTIONS`；被拒绝/受限制返回 `PERMISSION_DENIED`。模拟器不能用于判断实物扫码识别率；没有相机时返回 `CAMERA_UNAVAILABLE`。弹出系统权限框、后台切换、页面不可见会影响会话运行，库会结合页面和应用状态处理。

## 性能策略与测量方法

默认 `scanIntervalMillis=100`：Android 最多每 100 ms 接受一帧进入解码，CameraX `KEEP_ONLY_LATEST` 丢弃积压帧，后台单线程解码，UI 线程负责结果和视图。iOS 使用系统 metadata 解码，应用层过滤过密回调，并尽可能把采集帧率调整到与间隔对应的硬件可用值；不能把它等同于系统引擎恰好只运行 10 FPS。

Android 分析目标是 1280×720，优先选择最接近且较低的可用尺寸，再向更高尺寸回退；设备选择结果不保证正好 720p。iOS 仅在硬件支持时采用 1280×720 preset。小而密集的码需要足够像素，默认设置不保证能识别远处的所有标签；先靠近或缩放，再按实际数据决定是否自管相机分辨率。

Android 直接读取亮度 Y 平面、处理真实 stride/crop/旋转并复用缓存，不逐帧转 Bitmap/RGB，不在普通“没找到码”路径打印异常。竖向一维码会增加一次 90 度尝试；快速行解码失败后，仅对一维码执行局部阈值回退，以恢复相机重采样灰边。QR-only 不走该回退；旋转、反色和 tryHarder 都可能增加 CPU 成本。单个 720p 灰度数组约 0.88 MiB，但这不是进程总内存，也不包含 CameraX、ZXing 中间对象、GPU 预览或系统相机缓存。

包体应比较**同一宿主、同一 ABI、同一 minify/资源压缩配置**的 release APK/AAB；不能拿 ZXing JAR、AAR 或 XCFramework 文件大小直接当作最终安装包增量。iOS 系统 AVFoundation 不随应用重复打包，Kotlin/Native 运行时与桥接仍有成本。需要为同一手机、同一标签组记录成功率、首次识别耗时 p50/p95、稳定运行 CPU/PSS 与重复打开后资源回收情况。

## 工具链与验证记录

| 组件 | 本版配置 |
| --- | --- |
| Kotlin / KMP / demo Compose Compiler | 2.4.21 |
| AGP / Android KMP library 插件 | 9.5.3 |
| Gradle | 9.9.3，Wrapper 固定 SHA-256 |
| AndroidX CameraX / Activity / Core / Lifecycle | 1.7.0 / 1.13.0 / 1.19.1 / 2.11.1 |
| Android demo Compose BOM / Material3 | 2026.11.01 / BOM 管理 |
| ZXing Java | 3.5.4 |
| Android SDK | library compileSdk 37；demo compileSdk 37.1 / targetSdk 37 |
| Android 最低系统与字节码 | API 26 / Java 17 |
| iOS / Xcode | 最低 iOS 15.4；本机 Xcode 27.2 |

Kotlin 官方 KMP 表格对 2.4.21 明示的组合是 Gradle 7.6.3–9.7.0、AGP 8.5.2–9.3.1、Xcode 26.4；本版选择较新的稳定补丁组合，**超出该表格的明示验证范围**。本工程的实际编译、测试和链接记录只能证明测过的目标，不能改写为官方已保证支持整个新组合。没有通过关闭兼容性检查来替代实际构建。

2026-11-30 最终集成与发布结果：

| 验证项 | 状态 / 数据 |
| --- | --- |
| Android host tests / 格式、方向、stride、结果协议 | `:library:testAndroidHostTest` 12 项通过，覆盖 13 码型、4 方向、格式限制、步长和重采样灰边回归 |
| Android debug / release R8 / lint | AGP 9.5.3 下 `:app:assembleDebug :app:assembleRelease :app:lintDebug :library:lint` 通过；示例保留非阻断的旧 launcher 资源提示 |
| 华为真机 / Android 模拟器 | 华为 GOA-AL80U，Android 12 / API 31：库仪器测试 13 项、界面测试 3 项通过；API 36 arm64 独立模拟器：QR、Code 128 相机到 Activity Result 全链路通过 |
| 首装离线、实物标签、旋转、权限、前后台 | 模拟器首次安装前关闭 Wi-Fi/数据，QR 和 Code128 返回 `00123456`；码型拒绝、取消保留输入、横竖屏通过。华为实测相机预览、拒权、关闭、系统返回、连续三次打开、Activity 重建。未做实物标签/弱光/反光/运动识别率或长时间前后台压力测试 |
| iOS arm64 / arm64 Simulator 编译链接、格式测试 | `:library:assembleDLQRCodeUtilReleaseXCFramework :library:iosSimulatorArm64Test` 通过，7 项测试；Swift 6 demo 编译运行通过，iOS 27 模拟器验证拒权、无相机，以及真实 UIKit 取消/完成交互式返回 |
| Swift UIKit/SwiftUI 文档示例 | 本文 4 段 Swift 代码合并后，使用导出 XCFramework 对 `arm64-apple-ios15.4-simulator` 执行 `swiftc -typecheck` 通过；demo 构建与运行通过 |
| iPhone 真机相机扫描 | 未验证；本机无连接 iPhone，模拟器不能证明实物识别率 |
| APK/AAR/XCFramework 大小、CPU/PSS、识别延迟 | 独立同配置宿主：83,625 → 1,203,094 bytes，增加 1,119,469 bytes（1.0676 MiB）；AAR 52,516 bytes。解码耗时见下表；未做持续 CPU/PSS/耗电测量 |
| OCR delegate 检查与修复 | 32/32 个可审查文件完成，跳过 0；修复权限恢复、交互式返回与手电状态，详见 `review-1.0.0.json`。Markdown、Xcode 工程与生成 Wrapper 另行人工核对 |
| Maven / GitHub 1.0.0 发布 | 公共 Maven 与 Nexus 的 18 个 POM/module/AAR/KLIB/JAR 文件已回读并逐个核对 SHA-256；公共制品提交 `512276f0`。iOS XCFramework 归档随 GitHub `1.0.0` Release 提供 |

### 本次可复测的测量口径

独立消费者使用相同 applicationId、原生 ComponentActivity / Button（无 Compose）、AGP 9.5.3、KGP 2.4.21、SDK 37、minSdk 26、Java 17、四 ABI、R8 和资源压缩；差别为真实扫描入口及库依赖。根坐标正确选择 Android 变体，release 构建通过。此增量不保证适用于所有宿主。CameraX 仍带少量辅助 JNI：四 ABI 共 8 文件、168,364 bytes，不能把 ZXing 无 JNI 说成整个扫码方案没有原生库。

华为 GOA-AL80U 仪器测试，预热 10 次、采样 60 次，单实例灰度解码，结果单位 ms：

| 输入 / 格式配置 | p50 | p95 |
| --- | ---: | ---: |
| 640×340 合成 QR / QR-only | 1.364 | 1.525 |
| 640×340 合成 Code128 / Code128-only | 0.120 | 0.204 |
| 720×160 相机重采样 Code128 / 默认全码型 | 4.732 | 5.333 |
| 1280×720 空白帧 / 默认全码型 | 23.606 | 25.204 |

这些数值不包含相机启动、自动对焦、UI 或传输时间；不代表真实标签成功率或总识别延迟。空白帧也有成本，因此业务已知码制时应收窄 formats，保留默认节流。原始回归样本是模拟器图片相机生成的 `00123456` 条码亮度单行（720 bytes），复制为多行后覆盖快速行阈值失败与局部阈值成功，不包含用户相机照片。

## 官方来源

以下来源于 2026-11-30 核对，用于版本与平台行为依据；仓库实际锁定版本以版本目录与 Wrapper 为准。

- [Kotlin Releases](https://kotlinlang.org/docs/releases.html)、[KMP 兼容矩阵](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html)、[Kotlin/Native targets](https://kotlinlang.org/docs/native-target-support.html)
- [AGP 9.5 release notes](https://developer.android.com/build/releases/agp-9-5-0-release-notes)、[Android KMP library 插件](https://developer.android.com/kotlin/multiplatform/plugin)
- [Gradle release notes](https://docs.gradle.org/current/release-notes.html)、[Gradle 兼容矩阵](https://docs.gradle.org/current/userguide/compatibility.html)
- [CameraX](https://developer.android.com/jetpack/androidx/releases/camera)、[Activity](https://developer.android.com/jetpack/androidx/releases/activity)、[Core](https://developer.android.com/jetpack/androidx/releases/core)、[Lifecycle](https://developer.android.com/jetpack/androidx/releases/lifecycle)
- [Compose BOM](https://developer.android.com/develop/ui/compose/bom)、[Material3](https://developer.android.com/jetpack/androidx/releases/compose-material3)、[ZXing 3.5.4](https://github.com/zxing/zxing/releases/tag/zxing-3.5.4)
- [Activity Result](https://developer.android.com/training/basics/intents/result)、[CameraX 图像分析](https://developer.android.com/media/camera/camerax/analyze)
- [AVCaptureMetadataOutput](https://developer.apple.com/documentation/avfoundation/avcapturemetadataoutput)、[相机访问授权](https://developer.apple.com/documentation/avfoundation/capture-setup/requesting-authorization-to-capture-and-save-media)
