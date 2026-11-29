// wardrobe_phone_cut core (iphone-cut/SPEC.md 5.1), shared by the iOS plugin
// (WardrobePhoneCutPlugin.swift) and the Mac check tool
// (iphone-cut/plugin/tools/mask-check.swift). Same pipeline as
// on-device/tools/lift.swift (all instances, 45/50 clean), but it returns
// only the MASK: an 8-bit grey PNG (colour type 0, no alpha, not interlaced)
// at the EXIF-upright size of the given JPEG. No network, no files, no logs.
import CoreGraphics
import CoreImage
import CoreVideo
import Foundation
import ImageIO
import Vision

public enum PhoneCutCore {
  public static let minSide = 64
  public static let maxSide = 4096
  public static let maxPixels = 12_000_000

  public static func fail(_ code: String) -> [String: Any] {
    return ["ok": false, "code": code]
  }

  /// {ok:true, mask_png: Data, width, height, instances, share} or
  /// {ok:false, code} with code in
  /// unsupported_os | simulator | no_subject | too_large | decode | vision_error | encode.
  public static func mask(jpeg: Data) -> [String: Any] {
    #if targetEnvironment(simulator)
      return fail("simulator")
    #else
      guard #available(iOS 17.0, macOS 14.0, *) else { return fail("unsupported_os") }
      return autoreleasepool { lift(jpeg) }
    #endif
  }

  @available(iOS 17.0, macOS 14.0, *)
  static func lift(_ jpeg: Data) -> [String: Any] {
    // 1. EXIF upright, like sharp .rotate() on the server.
    guard let src0 = CIImage(data: jpeg, options: [.applyOrientationProperty: true]) else {
      return fail("decode")
    }
    let e = src0.extent
    guard e.width.isFinite, e.height.isFinite, !e.isEmpty else { return fail("decode") }
    let w = Int(e.width.rounded())
    let h = Int(e.height.rounded())
    if w < minSide || h < minSide { return fail("decode") }
    if w > maxSide || h > maxSide || w * h > maxPixels { return fail("too_large") }
    let src = src0.transformed(by: CGAffineTransform(translationX: -e.minX, y: -e.minY))

    // 2. Subject lifting, every instance.
    let handler = VNImageRequestHandler(ciImage: src, options: [:])
    let request = VNGenerateForegroundInstanceMaskRequest()
    let buffer: CVPixelBuffer
    let instances: Int
    do {
      try handler.perform([request])
      guard let obs = request.results?.first, !obs.allInstances.isEmpty else {
        return fail("no_subject")
      }
      instances = obs.allInstances.count
      buffer = try obs.generateScaledMaskForImage(forInstances: obs.allInstances, from: handler)
    } catch {
      return fail("vision_error")
    }
    // Documented and seen on this Mac: one 32-bit float per pixel. A one-byte
    // buffer is taken as it is; any other format or size = vision_error.
    let format = CVPixelBufferGetPixelFormatType(buffer)
    guard format == kCVPixelFormatType_OneComponent32Float || format == kCVPixelFormatType_OneComponent8,
      CVPixelBufferGetWidth(buffer) == w, CVPixelBufferGetHeight(buffer) == h
    else { return fail("vision_error") }

    // 3. Float 0..1 -> UInt8 (round, clamp), row 0 = top, straight into bytes.
    var grey = [UInt8](repeating: 0, count: w * h)
    var on = 0
    CVPixelBufferLockBaseAddress(buffer, .readOnly)
    guard let base = CVPixelBufferGetBaseAddress(buffer) else {
      CVPixelBufferUnlockBaseAddress(buffer, .readOnly)
      return fail("vision_error")
    }
    let rowBytes = CVPixelBufferGetBytesPerRow(buffer)
    for y in 0..<h {
      if format == kCVPixelFormatType_OneComponent8 {
        let row = (base + y * rowBytes).assumingMemoryBound(to: UInt8.self)
        for x in 0..<w {
          let b = row[x]
          grey[y * w + x] = b
          if b >= 128 { on += 1 }
        }
        continue
      }
      let row = (base + y * rowBytes).assumingMemoryBound(to: Float32.self)
      for x in 0..<w {
        let v = row[x]
        let q: Float32 = v.isFinite ? min(max((v * 255).rounded(), 0), 255) : 0
        let b = UInt8(q)
        grey[y * w + x] = b
        if b >= 128 { on += 1 }
      }
    }
    CVPixelBufferUnlockBaseAddress(buffer, .readOnly)

    // 4. PNG, DeviceGray 8 bits per component, no alpha, no Core Image render.
    guard let png = greyPNG(grey, w, h) else { return fail("encode") }
    let share = (Double(on) / Double(w * h) * 10000).rounded() / 10000
    return ["ok": true, "mask_png": png, "width": w, "height": h, "instances": instances, "share": share]
  }

  static func greyPNG(_ grey: [UInt8], _ w: Int, _ h: Int) -> Data? {
    let space = CGColorSpaceCreateDeviceGray()
    guard let provider = CGDataProvider(data: Data(grey) as CFData),
      let image = CGImage(
        width: w, height: h, bitsPerComponent: 8, bitsPerPixel: 8, bytesPerRow: w,
        space: space, bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.none.rawValue),
        provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent)
    else { return nil }
    let out = NSMutableData()
    guard let dest = CGImageDestinationCreateWithData(out as CFMutableData, "public.png" as CFString, 1, nil)
    else { return nil }
    CGImageDestinationAddImage(dest, image, nil)
    guard CGImageDestinationFinalize(dest) else { return nil }
    return out as Data
  }
}
