# iOS 示例

要求 Xcode、Apple Silicon Mac 和 iOS 15.4+。本工程使用 SwiftUI 包装原生扫码控制器，支持简单默认扫描和指定二维码格式两种入口。

先在仓库根目录生成框架：

```sh
./gradlew :library:assembleDLQRCodeUtilReleaseXCFramework
```

打开 `DLQRCodeDemo.xcodeproj`，选择 iPhone 模拟器或真机运行。真机需要在 Signing & Capabilities 选择自己的开发团队。示例仅配置 arm64，匹配框架的 iPhone 和 Apple Silicon 模拟器两个 slice。

命令行编译示例：

```sh
xcodebuild -project iosDemo/DLQRCodeDemo.xcodeproj \
  -scheme DLQRCodeDemo -configuration Debug \
  -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath /tmp/dlqrcode-ios-demo CODE_SIGNING_ALLOWED=NO build
```

模拟器不能替代真实相机识别测试；无相机时应返回 `CAMERA_UNAVAILABLE`，拒绝权限时应返回 `PERMISSION_DENIED`。Debug 构建可通过启动参数 `--scan-on-launch` 自动进入真实扫描流程，用于这些环境分支的验收；Release 不含此入口。

Debug 的 `--verify-navigation` 在真实 UIKit 应用宿主中执行导航回归：取消交互式返回不终止扫描，随后完成返回只回传一次 `Cancelled`。成功时画面显示 `Navigation regression PASS`，断言失败会终止进程。这个测试需要 `UIApplication` 宿主，不能放进 Kotlin/Native 命令行测试进程。

Debug 的 `--preview-scanner-ui` 展示真实内置控件，并标注“界面预览 · 无相机”；相机保持暂停。`--preview-landscape` 和 `--preview-torch-on` 仅切换这个模拟预览的方向及手电外观，不会产生扫描结果。

`NSCameraUsageDescription` 已在 Xcode 工程中设置。接入自己的项目时同样需要设置；扫描结果返回后由宿主关闭页面，嵌入模式移除时调用 `close()`。
