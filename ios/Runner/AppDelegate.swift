import Flutter
import UIKit
import UniformTypeIdentifiers

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate, UIDocumentPickerDelegate {
  private var originalBrightness: CGFloat?
  private var pendingFolderImport: FlutterResult?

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

    let externalRegistrar = engineBridge.pluginRegistry.registrar(forPlugin: "PdPlayerExternalMedia")
    let externalChannel = FlutterMethodChannel(
      name: "pd_player/external_media",
      binaryMessenger: externalRegistrar.messenger()
    )
    externalChannel.setMethodCallHandler { [weak self] call, result in
      guard call.method == "pickAndStageMedia" else {
        result(FlutterMethodNotImplemented)
        return
      }
      self?.pickAndStageMedia(result: result)
    }
  }

  private func pickAndStageMedia(result: @escaping FlutterResult) {
    guard pendingFolderImport == nil else {
      result(FlutterError(code: "import_in_progress", message: "A folder import is already open.", details: nil))
      return
    }
    guard let presenter = topViewController() else {
      result(FlutterError(code: "picker_unavailable", message: "Could not present the folder picker.", details: nil))
      return
    }
    pendingFolderImport = result
    let picker = UIDocumentPickerViewController(
      forOpeningContentTypes: [UTType.folder],
      asCopy: false
    )
    picker.delegate = self
    presenter.present(picker, animated: true)
  }

  private func topViewController() -> UIViewController? {
    let scene = UIApplication.shared.connectedScenes
      .compactMap { $0 as? UIWindowScene }
      .first { $0.activationState == .foregroundActive }
    var current = scene?.windows.first(where: \.isKeyWindow)?.rootViewController
    while let presented = current?.presentedViewController {
      current = presented
    }
    return current
  }

  func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
    let result = pendingFolderImport
    pendingFolderImport = nil
    result?(nil)
  }

  func documentPicker(
    _ controller: UIDocumentPickerViewController,
    didPickDocumentsAt urls: [URL]
  ) {
    guard let directoryURL = urls.first else {
      let result = pendingFolderImport
      pendingFolderImport = nil
      result?(nil)
      return
    }
    DispatchQueue.global(qos: .userInitiated).async { [weak self] in
      do {
        let files = try Self.stageMedia(in: directoryURL)
        DispatchQueue.main.async {
          let result = self?.pendingFolderImport
          self?.pendingFolderImport = nil
          result?(files)
        }
      } catch {
        DispatchQueue.main.async {
          let result = self?.pendingFolderImport
          self?.pendingFolderImport = nil
          result?(FlutterError(
            code: "folder_import_failed",
            message: error.localizedDescription,
            details: nil
          ))
        }
      }
    }
  }

  private static func stageMedia(in directoryURL: URL) throws -> [[String: String]] {
    guard directoryURL.startAccessingSecurityScopedResource() else {
      throw NSError(
        domain: "PdPlayerFolderImport",
        code: 1,
        userInfo: [NSLocalizedDescriptionKey: "Access to the selected folder was denied."]
      )
    }
    defer { directoryURL.stopAccessingSecurityScopedResource() }

    let stagingDirectory = FileManager.default.temporaryDirectory
      .appendingPathComponent("pd_player_folder_import_\(UUID().uuidString)", isDirectory: true)
    try FileManager.default.createDirectory(
      at: stagingDirectory,
      withIntermediateDirectories: true
    )
    let supportedExtensions: Set<String> = [
      "avi", "m4v", "mkv", "mov", "mp4", "mpeg", "mpg", "ts", "webm", "3gp",
      "aac", "aiff", "flac", "m4a", "mp3", "oga", "ogg", "opus", "wav", "wma"
    ]
    let keys: [URLResourceKey] = [.isRegularFileKey]
    guard let enumerator = FileManager.default.enumerator(
      at: directoryURL,
      includingPropertiesForKeys: keys,
      options: [.skipsHiddenFiles]
    ) else {
      try? FileManager.default.removeItem(at: stagingDirectory)
      throw NSError(
        domain: "PdPlayerFolderImport",
        code: 2,
        userInfo: [NSLocalizedDescriptionKey: "The selected folder could not be read."]
      )
    }

    var stagedFiles: [[String: String]] = []
    do {
      for case let fileURL as URL in enumerator {
        let values = try fileURL.resourceValues(forKeys: Set(keys))
        guard values.isRegularFile == true,
              supportedExtensions.contains(fileURL.pathExtension.lowercased()) else {
          continue
        }
        if stagedFiles.count >= 10_000 {
          throw NSError(
            domain: "PdPlayerFolderImport",
            code: 3,
            userInfo: [NSLocalizedDescriptionKey: "The selected folder contains too many media files."]
          )
        }
        let stagedURL = stagingDirectory.appendingPathComponent(
          "\(UUID().uuidString)_\(fileURL.lastPathComponent)"
        )
        var coordinationError: NSError?
        var copyError: Error?
        NSFileCoordinator(filePresenter: nil).coordinate(
          readingItemAt: fileURL,
          options: [],
          error: &coordinationError
        ) { coordinatedURL in
          do {
            try FileManager.default.copyItem(at: coordinatedURL, to: stagedURL)
          } catch {
            copyError = error
          }
        }
        if let coordinationError { throw coordinationError }
        if let copyError { throw copyError }
        stagedFiles.append([
          "name": fileURL.lastPathComponent,
          "path": stagedURL.path
        ])
      }
      if stagedFiles.isEmpty {
        try? FileManager.default.removeItem(at: stagingDirectory)
      }
      return stagedFiles
    } catch {
      try? FileManager.default.removeItem(at: stagingDirectory)
      throw error
    }
  }
}
