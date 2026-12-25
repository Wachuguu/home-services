import 'package:flutter/material.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/router.dart';
import 'package:tasker_frontend/core/config/demo.dart';

import 'support/fake_server.dart';

/// The demo is another build, so run these with: flutter test --dart-define=DEMO=true test/demo_test.dart
void main() {
  setUp(() => FlutterSecureStorage.setMockInitialValues({}));

  testWidgets('the real app has nothing of the demo', (tester) async {
    await openApp(tester, FakeServer());
    expect(find.text('Demo. No real money.'), findsNothing);
    expect(find.text('Try as a client'), findsNothing);
    expect(find.text('Find someone'), findsOneWidget);
  }, skip: Demo.on);

  group('demo', () {
    testWidgets('starts with two buttons, and the line is on every page', (tester) async {
      final server = FakeServer();
      final app = await openApp(tester, server);
      expect(find.text('Demo. No real money.'), findsOneWidget);
      expect(find.text('I already have an account'), findsNothing);
      await tester.tap(find.text('Try as a client'));
      await wait(tester);
      expect(server.to('demo/start').single.data, {'as': 'CLIENT'});
      expect(find.text('My jobs'), findsWidgets);
      for (final page in ['/jobs/create/1', '/jobs']) {
        app.read(routerProvider).push(page);
        await wait(tester);
        expect(find.text('Demo. No real money.'), findsOneWidget, reason: page);
      }
      await wait(tester, steps: 1); // the last look for messages
    });

    testWidgets('shows the pretend SMS until it is closed', (tester) async {
      final server = FakeServer()..role = 'PROVIDER'..pages = {'demo/messages': [{'id': 2, 'text': 'Zeidi code: 123456'}]};
      await openApp(tester, server);
      await tester.tap(find.text('Try as a worker'));
      await wait(tester, steps: 40);
      expect(find.text('Pretend SMS: Zeidi code: 123456'), findsOneWidget);
      expect(find.semantics.byLabel(RegExp('Pretend SMS')), findsOne, reason: 'also for screen readers');
      await tester.tap(find.byIcon(Icons.close));
      await wait(tester, steps: 40);
      expect(find.textContaining('Pretend SMS'), findsNothing);
      await wait(tester, steps: 1);
    });

    testWidgets('has no login or sign-up page', (tester) async {
      final app = await openApp(tester, FakeServer());
      for (final page in ['/login', '/register', '/admin', '/client-home']) {
        app.read(routerProvider).go(page);
        await wait(tester);
        expect(find.text('Try as a client'), findsOneWidget, reason: page);
      }
    });

    testWidgets('fits a small phone with large letters', (tester) async {
      tester.platformDispatcher.textScaleFactorTestValue = 1.6;
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      await openApp(tester, FakeServer(), size: const Size(320, 640));
      expect(tester.takeException(), isNull);
    });
  }, skip: !Demo.on);
}
