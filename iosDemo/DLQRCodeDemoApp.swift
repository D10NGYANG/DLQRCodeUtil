import SwiftUI
import DLQRCodeUtil

@main
struct DLQRCodeDemoApp: App {
    var body: some Scene {
        WindowGroup {
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains("--verify-navigation") {
                NavigationRegressionScreen()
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
            Text("离线扫码 · 1.0.0").foregroundStyle(.secondary)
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
