Pod::Spec.new do |s|
  s.name             = 'wardrobe_phone_cut'
  s.version          = '1.0.0'
  s.summary          = 'On-phone clothing outline (8-bit grey mask) for the Wardrobe app.'
  s.description      = 'Makes an 8-bit grey PNG mask of the clothing in a JPEG, at its upright size. No network, no files.'
  s.homepage         = 'https://example.invalid/wardrobe_phone_cut'
  s.license          = { :file => '../LICENSE' }
  s.author           = { 'Wardrobe' => 'wardrobe@example.invalid' }
  s.source           = { :path => '.' }
  s.source_files     = 'Classes/**/*.swift'
  s.resource_bundles = { 'wardrobe_phone_cut_privacy' => ['Resources/PrivacyInfo.xcprivacy'] }
  # Flutter itself is the only dependency every Flutter plugin has; nothing else.
  s.dependency 'Flutter'
  s.platform         = :ios, '13.0'
  s.frameworks       = 'CoreImage', 'CoreGraphics', 'ImageIO', 'CoreVideo', 'Vision'
  s.swift_version    = '5.0'
  s.pod_target_xcconfig = { 'DEFINES_MODULE' => 'YES', 'EXCLUDED_ARCHS[sdk=iphonesimulator*]' => 'i386' }
end
