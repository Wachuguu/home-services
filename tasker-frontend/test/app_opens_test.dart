import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/app.dart';
import 'package:tasker_frontend/core/config/brand.dart';

/// The app opens and shows the login screen.
void main() {
  testWidgets('a person who is not logged in reaches the login screen', (tester) async {
    FlutterSecureStorage.setMockInitialValues({});

    await tester.pumpWidget(const ProviderScope(child: HomeServicesApp()));
    // The background moves all the time, so wait a fixed time instead of waiting for stillness.
    for (var i = 0; i < 40; i++) {
      await tester.pump(const Duration(milliseconds: 100));
    }

    expect(find.text('Log In'), findsWidgets);
    expect(find.text(Brand.name), findsOneWidget);
    expect(find.text(Brand.slogan), findsOneWidget);
  });
}
