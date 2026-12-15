# wardrobe_phone_cut (internal)

Flutter plugin (iOS and Android) for the Wardrobe app (contract: `bulk-import/iphone-cut/SPEC.md` 5.1).

- Channel `wardrobe/phone_cut`, method `mask`, argument `{jpeg: FlutterStandardTypedData}` (the exact JPEG bytes the
  app uploaded).
- Answer `{ok:true, mask_png, width, height, instances, share}`: an 8-bit grey PNG (colour type 0, no alpha, not
  interlaced) at the EXIF-upright size of the JPEG, made with the system's subject lifting (all instances), or
  `{ok:false, code}` with code `unsupported_os | simulator | no_subject | too_large | decode | vision_error | encode |
  busy` (`busy`: a call is already running; one at a time).
- iOS: iOS 17+ on a real device only. Simulator, older iOS and web get no answer from it (the app then makes no
  mask, and the server's own way runs).
- No network, no files, no logging. Work runs on a background queue.
- Android 7+ with Play services (`android/`): the same channel, method and answer. Uses the on-device subject tool
  `play-services-mlkit-subject-segmentation` (beta); its model is asked for at install, and again on the first call if it
  is not there yet. Extra codes: `no_model` (not downloaded yet, or no Play services) and `doubtful` (a big hole or odd
  size). Small things next to the clothing that do not touch it are removed (`PhoneCutClean.java`).
- No Dart API: the app calls the channel itself (`PhoneCutMask` in `bulk_import_flow.dart`).

Check on a Mac (same core file): see `../tools/mask-check.swift` and `bulk-import/iphone-cut/APP-NOTES.md`.

Delivery (owner's yes needed for each step): a public GitHub repo of the owner, pinned in FlutterFlow by a
40-character commit SHA in `settings.dart` (`pubDependencies`).
