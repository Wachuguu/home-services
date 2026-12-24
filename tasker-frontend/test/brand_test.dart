import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

import '../tool/apply_brand.dart';

void main() {
  places.forEach((path, changes) {
    test('$path shows the name from brand.dart', () {
      final text = File(path).readAsStringSync();
      for (final (_, expected) in changes) {
        expect(text, contains(expected), reason: 'Run: dart run tool/apply_brand.dart');
      }
    });
  });
}
