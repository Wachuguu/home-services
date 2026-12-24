import 'dart:io';

import 'package:tasker_frontend/core/config/brand.dart';

/// Each file outside the app that shows the name, and the text to replace in it.
final Map<String, List<(RegExp, String)>> places = {
  '../tasker-backend/src/main/resources/application.yml': [
    (RegExp(r'\n  name: .*'), '\n  name: ${Brand.name}'),
  ],
  'web/index.html': [
    (RegExp(r'<title>.*</title>'), '<title>${Brand.name}</title>'),
    (RegExp(r'<p class="brand">.*</p>'), '<p class="brand">${Brand.name}. ${Brand.slogan}</p>'),
  ],
  'web/manifest.json': [
    (RegExp(r'"name": "[^"]*"'), '"name": "${Brand.name}"'),
    (RegExp(r'"short_name": "[^"]*"'), '"short_name": "${Brand.name}"'),
  ],
  'android/app/src/main/AndroidManifest.xml': [
    (RegExp(r'android:label="[^"]*"'), 'android:label="${Brand.name}"'),
  ],
  'linux/runner/my_application.cc': [
    (RegExp(r'set_title\(header_bar, "[^"]*"\)'), 'set_title(header_bar, "${Brand.name}")'),
    (RegExp(r'set_title\(window, "[^"]*"\)'), 'set_title(window, "${Brand.name}")'),
  ],
  'ios/Runner/Info.plist': [
    (RegExp(r'<key>CFBundleDisplayName</key>\s*<string>[^<]*</string>'),
        '<key>CFBundleDisplayName</key>\n\t<string>${Brand.name}</string>'),
    (RegExp(r'<key>CFBundleName</key>\s*<string>[^<]*</string>'),
        '<key>CFBundleName</key>\n\t<string>${Brand.name}</string>'),
  ],
};

void main() {
  places.forEach((path, changes) {
    final file = File(path);
    var text = file.readAsStringSync();
    for (final (pattern, replacement) in changes) {
      if (!pattern.hasMatch(text)) throw StateError('$path has no $pattern');
      text = text.replaceFirst(pattern, replacement);
    }
    file.writeAsStringSync(text);
    stdout.writeln('Updated $path');
  });
}
