import SwiftUI
import DLQRCodeUtil
#if DEBUG
import AVFoundation
#endif

@main
struct DLQRCodeDemoApp: App {
    var body: some Scene {
        WindowGroup {
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains("--verify-navigation") {
                NavigationRegressionScreen()
            } else if ProcessInfo.processInfo.arguments.contains("--preview-scanner-ui") {
                ScannerOverlayPreviewScreen()
                    .ignoresSafeArea()
            } else {
                ScannerDemo()
            }
            #else
            ScannerDemo()
            #endif
        }
    }
}

#if DEBUG
/// A paused real scanner over a labelled mock background; never opens a camera or emits success.
private struct ScannerOverlayPreviewScreen: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController { ScannerOverlayPreviewController() }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

private final class ScannerOverlayPreviewController: UIViewController {
    private var scanner: IosBarcodeScanner?
    private let backdrop = CAGradientLayer()
    private let previewLabel = UILabel()
    private var previewTorch = false
    override var preferredStatusBarStyle: UIStatusBarStyle { .lightContent }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        let scanner = IosBarcodeScanner { [weak self] result in
            precondition(result is ScanResult.Cancelled, "UI preview must never fabricate a scan result")
            guard let self else { return }
            self.scanner?.viewController.willMove(toParent: nil)
            self.scanner?.viewController.view.removeFromSuperview()
            self.scanner?.viewController.removeFromParent()
            self.previewLabel.text = "已退出外观预览 · 未进行扫码"
        }
        self.scanner = scanner
        scanner.pause()
        let child = scanner.viewController
        addChild(child)
        child.view.frame = view.bounds
        child.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(child.view)
        child.didMove(toParent: self)
        backdrop.colors = [UIColor(white: 0.42, alpha: 1).cgColor, UIColor(white: 0.24, alpha: 1).cgColor, UIColor(white: 0.32, alpha: 1).cgColor]
        backdrop.startPoint = CGPoint(x: 0, y: 0.1)
        backdrop.endPoint = CGPoint(x: 1, y: 0.9)
        scanner.previewLayer.addSublayer(backdrop)
        previewLabel.text = "界面预览 · 无相机"
        previewLabel.font = .systemFont(ofSize: 12)
        previewLabel.textColor = .white.withAlphaComponent(0.7)
        previewLabel.textAlignment = .right
        view.addSubview(previewLabel)
        if let torch = findView("dlqr.torch", in: child.view) as? UIButton {
            torch.isHidden = false
            findView("dlqr.torchCaption", in: child.view)?.isHidden = false
            torch.addAction(UIAction { [weak self, weak torch] _ in
                guard let self, let torch else { return }
                self.previewTorch.toggle()
                torch.backgroundColor = self.previewTorch ? .white : .black.withAlphaComponent(0.32)
                torch.tintColor = self.previewTorch ? UIColor(white: 0.13, alpha: 1) : .white
                torch.setImage(UIImage(systemName: self.previewTorch ? "flashlight.on.fill" : "flashlight.off.fill", withConfiguration: UIImage.SymbolConfiguration(pointSize: 20)), for: .normal)
                (self.findView("dlqr.torchCaption", in: child.view) as? UILabel)?.text = self.previewTorch ? "关闭手电筒" : "打开手电筒"
            }, for: .touchUpInside)
            torch.superview?.setNeedsLayout()
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        backdrop.frame = view.bounds
        previewLabel.frame = CGRect(x: 84, y: view.safeAreaInsets.top + 20, width: view.bounds.width - view.safeAreaInsets.right - 108, height: 20)
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        if ProcessInfo.processInfo.arguments.contains("--preview-torch-on"), !previewTorch {
            DispatchQueue.main.async { [weak self] in
                guard let self, let child = self.scanner?.viewController,
                      let torch = self.findView("dlqr.torch", in: child.view) as? UIButton else { return }
                torch.sendActions(for: .touchUpInside)
            }
        }
        if ProcessInfo.processInfo.arguments.contains("--preview-landscape"), #available(iOS 16, *) {
            view.window?.windowScene?.requestGeometryUpdate(.iOS(interfaceOrientations: .landscapeRight))
        }
    }

    private func findView(_ identifier: String, in view: UIView) -> UIView? {
        if view.accessibilityIdentifier == identifier { return view }
        return view.subviews.lazy.compactMap { self.findView(identifier, in: $0) }.first
    }
}

/// This regression needs a real UIApplication host; Kotlin/Native's command-line test runner has none.
private struct NavigationRegressionScreen: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UINavigationController {
        UINavigationController(rootViewController: NavigationRegressionController())
    }
    func updateUIViewController(_ controller: UINavigationController, context: Context) {}
}

private final class NavigationRegressionController: UIViewController {
    private var started = false
    private var scanner: IosBarcodeScanner?
    private let transition = CancelledPopTransition()
    private var results: [ScanResult] = []
    private var finalPop = false
    private let status = UILabel()

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        status.text = "Running navigation regression…"
        status.numberOfLines = 0
        status.frame = CGRect(x: 24, y: 160, width: 340, height: 140)
        view.addSubview(status)
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        guard !started, let navigation = navigationController else { return }
        started = true
        let scanner = IosBarcodeScanner { [weak self] result in
            guard let self else { return }
            self.results.append(result)
            precondition(self.finalPop, "A started or cancelled interactive pop must not finish scanning")
            precondition(result is ScanResult.Cancelled, "A completed pop must return Cancelled")
        }
        self.scanner = scanner
        scanner.pause()
        navigation.pushViewController(scanner.viewController, animated: false)
        navigation.delegate = transition
        navigation.popViewController(animated: true)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { [self] in
            precondition(transition.context != nil, "UIKit did not start the interactive pop")
            precondition(results.isEmpty, "Beginning an interactive pop finished scanning")
            transition.cancel()
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { [self] in
                precondition(navigation.topViewController === scanner.viewController, "Cancelled pop did not restore the scanner")
                precondition(results.isEmpty, "Cancelled pop finished scanning")
                navigation.delegate = nil
                finalPop = true
                navigation.popViewController(animated: false)
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.2) { [self] in
                    precondition(results.count == 1, "Completed pop must deliver exactly once")
                    scanner.close()
                    status.text = "Navigation regression PASS\nCancelled pop kept scanning.\nCompleted pop returned once."
                    print("DLQRCode navigation regression PASS")
                }
            }
        }
    }
}

private final class CancelledPopTransition: NSObject, UINavigationControllerDelegate,
    UIViewControllerAnimatedTransitioning, UIViewControllerInteractiveTransitioning {
    var context: UIViewControllerContextTransitioning?
    func navigationController(_ navigationController: UINavigationController, animationControllerFor operation: UINavigationController.Operation, from fromVC: UIViewController, to toVC: UIViewController) -> UIViewControllerAnimatedTransitioning? { self }
    func navigationController(_ navigationController: UINavigationController, interactionControllerFor animationController: UIViewControllerAnimatedTransitioning) -> UIViewControllerInteractiveTransitioning? { self }
    func transitionDuration(using transitionContext: UIViewControllerContextTransitioning?) -> TimeInterval { 0.1 }
    func animateTransition(using transitionContext: UIViewControllerContextTransitioning) {}
    func startInteractiveTransition(_ transitionContext: UIViewControllerContextTransitioning) { context = transitionContext }
    func cancel() {
        context?.cancelInteractiveTransition()
        context?.completeTransition(false)
    }
}
#endif

private struct ScannerDemo: View {
    @State private var showingScanner = false
    @State private var qrOnly = false
    @State private var result = "尚未扫描"

    var body: some View {
        VStack(alignment: .leading, spacing: 24) {
            Text("DLQRCodeUtil").font(.largeTitle.bold())
            Text("离线扫码 · 1.0.1").foregroundStyle(.secondary)
            Button("扫描二维码或条形码") {
                qrOnly = false
                showingScanner = true
            }
            .buttonStyle(.borderedProminent)
            .accessibilityIdentifier("scanAll")
            Button("仅扫描二维码") {
                qrOnly = true
                showingScanner = true
            }
            .buttonStyle(.bordered)
            Text("扫描结果").font(.headline)
            Text(result)
                .textSelection(.enabled)
                .accessibilityIdentifier("scanResult")
            Spacer()
        }
        .padding(28)
        .frame(maxWidth: .infinity, alignment: .leading)
        #if DEBUG
        .onAppear {
            if ProcessInfo.processInfo.arguments.contains("--scan-on-launch") {
                showingScanner = true
            }
        }
        #endif
        .fullScreenCover(isPresented: $showingScanner) {
            ScannerScreen(qrOnly: qrOnly) { scanResult in
                switch scanResult {
                case let success as ScanResult.Success:
                    result = "\(success.barcode.format.name)\n\(success.barcode.rawText)"
                case is ScanResult.Cancelled:
                    result = "已取消扫描"
                case let failure as ScanResult.Failure:
                    result = "\(failure.error.name)\n\(failure.message ?? "")"
                default:
                    result = "未知扫描结果"
                }
                showingScanner = false
            }
            .ignoresSafeArea()
        }
    }
}

private struct ScannerScreen: UIViewControllerRepresentable {
    let qrOnly: Bool
    let onResult: (ScanResult) -> Void

    final class Coordinator {
        var scanner: IosBarcodeScanner?
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> UIViewController {
        let scanner: IosBarcodeScanner
        if qrOnly {
            let options = ScanOptions(formats: [.qrCode], cameraFacing: .back, scanIntervalMillis: 100)
            scanner = IosBarcodeScanner(options: options, showControls: true, onResult: onResult)
        } else {
            scanner = IosBarcodeScanner(onResult: onResult)
        }
        context.coordinator.scanner = scanner
        return scanner.viewController
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}

    static func dismantleUIViewController(_ controller: UIViewController, coordinator: Coordinator) {
        coordinator.scanner?.close()
        coordinator.scanner = nil
    }
}
