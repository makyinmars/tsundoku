Pod::Spec.new do |s|
  s.name = 'Book'
  s.version = '1.0.0'
  s.summary = 'The book view and the library'
  s.license = 'Private'
  s.author = 'Private'
  s.homepage = 'https://example.com'
  s.source = { git: 'https://example.com' }
  s.platforms = { :ios => '17.0' }
  s.swift_version = '5.9'
  s.static_framework = true
  s.dependency 'ExpoModulesCore'
  s.source_files = '**/*.swift'
  s.exclude_files = 'Package.swift', 'tests/**/*'
  # Optimized in debug builds too: without that a page takes seconds.
  s.pod_target_xcconfig = { 'DEFINES_MODULE' => 'YES', 'SWIFT_OPTIMIZATION_LEVEL' => '-O' }
end
