import Flutter
import UIKit

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate {
  private var originalBrightness: CGFloat?

  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }

  func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
    GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)
    let registrar = engineBridge.pluginRegistry.registrar(forPlugin: "PdPlayerDeviceControls")
    let channel = FlutterMethodChannel(
      name: "pd_player/device_controls",
      binaryMessenger: registrar.messenger()
    )
    channel.setMethodCallHandler { [weak self] call, result in
      switch call.method {
      case "getBrightness":
        let brightness = UIScreen.main.brightness
        self?.originalBrightness = self?.originalBrightness ?? brightness
        result(Double(brightness))
      case "setBrightness":
        guard
          let arguments = call.arguments as? [String: Any],
          let value = arguments["value"] as? Double
        else {
          result(FlutterError(code: "invalid_brightness", message: "Brightness is required.", details: nil))
          return
        }
        UIScreen.main.brightness = CGFloat(min(max(value, 0.0), 1.0))
        result(nil)
      case "resetBrightness":
        if let brightness = self?.originalBrightness {
          UIScreen.main.brightness = brightness
          self?.originalBrightness = nil
        }
        result(nil)
      default:
        result(FlutterMethodNotImplemented)
      }
    }
  }
}
