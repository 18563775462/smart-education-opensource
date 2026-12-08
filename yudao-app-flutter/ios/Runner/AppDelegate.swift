import Flutter
import MetricKit
import UIKit
import UserNotifications

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate, MXMetricManagerSubscriber {
  private var documentController: UIDocumentInteractionController?
  private var notificationChannel: FlutterMethodChannel?
  private var pendingNotificationPayload: String?
  private let exitReasonKey = "education.lastExitReason"

  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    UNUserNotificationCenter.current().delegate = self
    if #available(iOS 14.0, *) {
      MXMetricManager.shared.add(self)
    }
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }

  @available(iOS 14.0, *)
  func didReceive(_ payloads: [MXDiagnosticPayload]) {
    let reason: String?
    if payloads.contains(where: { !($0.crashDiagnostics ?? []).isEmpty }) {
      reason = "crash"
    } else if payloads.contains(where: { !($0.hangDiagnostics ?? []).isEmpty }) {
      reason = "hang"
    } else {
      reason = nil
    }
    if let reason { UserDefaults.standard.set(reason, forKey: exitReasonKey) }
  }

  func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
    GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)
    guard let registrar = engineBridge.pluginRegistry.registrar(forPlugin: "OpenFileChannel") else {
      return
    }
    let channel = FlutterMethodChannel(
      name: "cn.iocoder.yudao.education/appRetain",
      binaryMessenger: registrar.messenger()
    )
    notificationChannel = channel
    UNUserNotificationCenter.current().delegate = self
    channel.setMethodCallHandler { [weak self] call, result in
      switch call.method {
      case "openFilePath":
        self?.openFilePath(call: call, result: result)
      case "openWebsite":
        guard let value = call.arguments as? String, let url = URL(string: value),
              let scheme = url.scheme, ["https", "http"].contains(scheme), url.host != nil else {
          result(false)
          return
        }
        UIApplication.shared.open(url) { result($0) }
      case "requestNotificationPermission":
        UNUserNotificationCenter.current().requestAuthorization(
          options: [.alert, .badge, .sound]
        ) { granted, _ in
          DispatchQueue.main.async { result(granted) }
        }
      case "showNotification":
        let arguments = call.arguments as? [String: Any] ?? [:]
        let id = arguments["id"] as? Int ?? 0
        let title = arguments["title"] as? String ?? "智慧教育"
        let body = arguments["body"] as? String ?? ""
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        content.userInfo = ["payload": arguments["payload"] as? String ?? ""]
        let request = UNNotificationRequest(
          identifier: "edu-\(id)",
          content: content,
          trigger: nil
        )
        UNUserNotificationCenter.current().add(request) { error in
          DispatchQueue.main.async { result(error == nil) }
        }
      case "consumePendingNotificationTap":
        let pending = self?.pendingNotificationPayload
        self?.pendingNotificationPayload = nil
        result(pending)
      case "consumeLastExitReason":
        guard let key = self?.exitReasonKey else { result(nil); return }
        let reason = UserDefaults.standard.string(forKey: key)
        UserDefaults.standard.removeObject(forKey: key)
        result(reason)
      default:
        result(FlutterMethodNotImplemented)
      }
    }
  }

  private func openFilePath(call: FlutterMethodCall, result: @escaping FlutterResult) {
    guard
      let arguments = call.arguments as? [String: Any],
      let path = arguments["path"] as? String,
      FileManager.default.fileExists(atPath: path)
    else {
      result(false)
      return
    }
    let controller = UIDocumentInteractionController(url: URL(fileURLWithPath: path))
    documentController = controller
    DispatchQueue.main.async { [weak self] in
      guard let view = self?.window?.rootViewController?.view else {
        result(false)
        return
      }
      let presented = controller.presentOptionsMenu(
        from: view.bounds,
        in: view,
        animated: true
      )
      result(presented)
    }
  }

  override func userNotificationCenter(
    _ center: UNUserNotificationCenter,
    didReceive response: UNNotificationResponse,
    withCompletionHandler completionHandler: @escaping () -> Void
  ) {
    let payload = response.notification.request.content.userInfo["payload"] as? String
    if let payload, !payload.isEmpty {
      DispatchQueue.main.async { [weak self] in
        self?.pendingNotificationPayload = payload
        self?.notificationChannel?.invokeMethod("onNotificationTap", arguments: payload) { [weak self] ack in
          if (ack as? Bool) == true && self?.pendingNotificationPayload == payload {
            self?.pendingNotificationPayload = nil
          }
        }
      }
    }
    completionHandler()
  }

  override func userNotificationCenter(
    _ center: UNUserNotificationCenter,
    willPresent notification: UNNotification,
    withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
  ) {
    if #available(iOS 14.0, *) {
      completionHandler([.banner, .sound, .badge])
    } else {
      completionHandler([.alert, .sound, .badge])
    }
  }
}
