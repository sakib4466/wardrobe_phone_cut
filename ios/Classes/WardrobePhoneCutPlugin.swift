// wardrobe_phone_cut iOS plugin (iphone-cut/SPEC.md 5.1). Channel
// 'wardrobe/phone_cut', method 'mask', args {jpeg: FlutterStandardTypedData}.
// The work runs on a background queue; one call at a time (a second call
// while one runs answers {ok:false, code:'busy'}). No network, no files, no
// logging of content.
import Flutter
import Foundation

public class WardrobePhoneCutPlugin: NSObject, FlutterPlugin {
  private static let lock = NSLock()
  private static var running = false

  public static func register(with registrar: FlutterPluginRegistrar) {
    let channel = FlutterMethodChannel(name: "wardrobe/phone_cut", binaryMessenger: registrar.messenger())
    registrar.addMethodCallDelegate(WardrobePhoneCutPlugin(), channel: channel)
  }

  public func handle(_ call: FlutterMethodCall, result: @escaping FlutterResult) {
    guard call.method == "mask" else {
      result(FlutterMethodNotImplemented)
      return
    }
    guard let args = call.arguments as? [String: Any],
      let typed = args["jpeg"] as? FlutterStandardTypedData
    else {
      result(PhoneCutCore.fail("decode"))
      return
    }
    WardrobePhoneCutPlugin.lock.lock()
    if WardrobePhoneCutPlugin.running {
      WardrobePhoneCutPlugin.lock.unlock()
      result(PhoneCutCore.fail("busy"))
      return
    }
    WardrobePhoneCutPlugin.running = true
    WardrobePhoneCutPlugin.lock.unlock()
    let jpeg = typed.data
    DispatchQueue.global(qos: .userInitiated).async {
      var answer = PhoneCutCore.mask(jpeg: jpeg)
      if let png = answer["mask_png"] as? Data {
        answer["mask_png"] = FlutterStandardTypedData(bytes: png)
      }
      WardrobePhoneCutPlugin.lock.lock()
      WardrobePhoneCutPlugin.running = false
      WardrobePhoneCutPlugin.lock.unlock()
      DispatchQueue.main.async { result(answer) }
    }
  }
}
