import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/app.dart';
import 'package:tasker_frontend/core/config/brand.dart';

/// The app opens and shows the welcome page.
void main() {
  testWidgets('a person who is not logged in sees the logo and three ways to go on', (tester) async {
    FlutterSecureStorage.setMockInitialValues({});

    await tester.pumpWidget(const ProviderScope(child: HomeServicesApp()));
    // The background moves all the time, so wait a fixed time instead of waiting for stillness.
    for (var i = 0; i < 40; i++) {
      await tester.pump(const Duration(milliseconds: 100));
    }

    expect(find.bySemanticsLabel(Brand.name), findsOneWidget);
    expect(find.text('Find someone'), findsOneWidget);
    expect(find.text('I already have an account'), findsOneWidget);
    expect(find.text(Brand.slogan), findsOneWidget);
  });
}
