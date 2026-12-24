import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/router.dart';
import 'package:tasker_frontend/core/network/dio_client.dart';

import 'support/fake_server.dart';

/// ACC-02: the login stays out of the way.
void main() {
  final amina = jsonEncode({'id': 'u1', 'fullName': 'Amina', 'phoneNumber': '+254711000001', 'role': 'CLIENT'});
  void savedLogin() =>
      FlutterSecureStorage.setMockInitialValues({'refresh_token': 'refresh-1', 'user': amina, 'device_id': 'd1'});
  Future<String?> stored(String key) => const FlutterSecureStorage().read(key: key);

  testWidgets('bug 1: opening without signal keeps the login', (tester) async {
    savedLogin();
    final server = FakeServer()..offline = true;
    await openApp(tester, server);

    expect(find.text('Hello, Amina'), findsOneWidget);
    expect(await stored('refresh_token'), 'refresh-1');
  });

  testWidgets('bug 2: there is no fixed wait at the start', (tester) async {
    savedLogin();
    await openApp(tester, FakeServer());
    expect(find.text('Hello, Amina'), findsOneWidget); // within 1.5 seconds
  });

  testWidgets('bug 3: the screen follows login and logout', (tester) async {
    FlutterSecureStorage.setMockInitialValues({});
    final server = FakeServer();
    await openApp(tester, server);
    await tester.enterText(find.widgetWithText(TextFormField, 'Phone number'), '0711 000 001');
    await tester.enterText(find.widgetWithText(TextFormField, 'Password'), 'password123');
    await tester.tap(find.text('Log In'));
    await wait(tester);
    expect(find.text('Hello, Amina'), findsOneWidget);
    expect(server.to('auth/login').single.data['phoneNumber'], '+254711000001');

    await tester.tap(find.text('Profile'));
    await wait(tester);
    server.offline = true; // logging out must work without signal too
    await tester.tap(find.text('Logout'));
    await wait(tester);
    expect(find.text('Log In'), findsOneWidget);
    expect(await stored('refresh_token'), isNull);
    expect(await stored('user'), isNull);
    expect(await stored('device_id'), isNotNull, reason: 'the next login is not from an unknown device');
  });

  testWidgets('bug 4: a login that ended is renewed on top, and typed text stays', (tester) async {
    savedLogin();
    final server = FakeServer();
    final app = await openApp(tester, server);
    app.read(routerProvider).push('/jobs/create/1');
    await wait(tester);
    await tester.enterText(find.widgetWithText(TextFormField, 'Task Title'), 'Clean two rooms');
    await tester.enterText(find.widgetWithText(TextFormField, 'Description'), 'And the kitchen');

    server.sessionEnded = true;
    await tester.tap(find.text('Find Providers'));
    await wait(tester);
    expect(find.text('Log In'), findsOneWidget);

    await tester.enterText(find.widgetWithText(TextFormField, 'Phone number'), '0711000001');
    await tester.enterText(find.widgetWithText(TextFormField, 'Password'), 'password123');
    await tester.tap(find.text('Log In'));
    await wait(tester);
    expect(find.text('Log In'), findsNothing);
    expect(find.text('Clean two rooms'), findsOneWidget);
    expect(find.text('And the kitchen'), findsOneWidget);
  });

  testWidgets('many requests at once renew only once, and all succeed', (tester) async {
    savedLogin();
    final server = FakeServer();
    final app = await openApp(tester, server);
    server.expireAccess();
    final before = server.renewals;
    // expireAccess changed the server's token without a renewal, so give the next one a new number.
    final dio = app.read(dioClientProvider);
    final answers = Future.wait([for (var i = 0; i < 5; i++) dio.get('me')]);
    await wait(tester);
    expect((await answers).map((a) => a.statusCode), everyElement(200));
    expect(server.renewals, before + 1);
  });

  testWidgets('losing signal during a renewal is not a logout', (tester) async {
    savedLogin();
    final server = FakeServer();
    final app = await openApp(tester, server);
    server.expireAccess();
    server.offline = true;
    final failed = app.read(dioClientProvider).get('me').then<Object>((r) => r, onError: (Object e) => e);
    await wait(tester);
    expect(await failed, isA<DioException>());
    expect(find.text('Hello, Amina'), findsOneWidget);
    expect(await stored('refresh_token'), isNotNull);
  });

  testWidgets('the first booking asks for one SMS code, then goes on', (tester) async {
    savedLogin();
    final server = FakeServer()..phoneVerified = false;
    final app = await openApp(tester, server);
    app.read(routerProvider).push('/jobs/create/1');
    await wait(tester);
    await tester.enterText(find.widgetWithText(TextFormField, 'Task Title'), 'Clean two rooms');
    await tester.enterText(find.widgetWithText(TextFormField, 'Description'), 'And the kitchen');
    await tester.tap(find.text('Find Providers'));
    await wait(tester);

    await tester.enterText(find.widgetWithText(TextField, 'Code'), '000000');
    await tester.tap(find.text('Continue'));
    await wait(tester);
    expect(find.text('That code is not right.'), findsOneWidget);
    await tester.enterText(find.widgetWithText(TextField, 'Code'), '123456');
    await tester.tap(find.text('Continue'));
    await wait(tester);
    expect(server.to('me/phone/code'), hasLength(1));
    expect(server.to('jobs').last.data['title'], 'Clean two rooms');
    expect(server.phoneVerified, isTrue);
    expect(find.text('Continue'), findsNothing);
  });

  testWidgets('a suspicious login asks for the SMS code', (tester) async {
    FlutterSecureStorage.setMockInitialValues({});
    final server = FakeServer()..loginAnswer = {'next': 'SMS_CODE', 'challengeId': 'c1'};
    await openApp(tester, server);
    await tester.enterText(find.widgetWithText(TextFormField, 'Phone number'), '0711000001');
    await tester.enterText(find.widgetWithText(TextFormField, 'Password'), 'password123');
    await tester.tap(find.text('Log In'));
    await wait(tester);
    await tester.enterText(find.widgetWithText(TextField, 'Code'), '123456');
    await tester.tap(find.text('Continue'));
    await wait(tester);
    expect(server.to('auth/login/code').single.data['challengeId'], 'c1');
    expect(find.text('Hello, Amina'), findsOneWidget);
  });

  testWidgets('services can be seen without an account', (tester) async {
    FlutterSecureStorage.setMockInitialValues({});
    await openApp(tester, FakeServer());
    await tester.tap(find.text('See services without an account'));
    await wait(tester);
    expect(find.text('House cleaning'), findsWidgets);
    await tester.tap(find.text('House cleaning').first);
    await wait(tester);
    expect(find.text('Log In'), findsOneWidget);
  });

  testWidgets('signing up from a service goes on with that service', (tester) async {
    FlutterSecureStorage.setMockInitialValues({});
    await openApp(tester, FakeServer());
    await tester.tap(find.text('See services without an account'));
    await wait(tester);
    await tester.tap(find.text('House cleaning').first);
    await wait(tester);
    await tester.tap(find.text("Don't have an account? Register"));
    await wait(tester);
    await tester.enterText(find.widgetWithText(TextFormField, 'Full Name'), 'Amina');
    await tester.enterText(find.widgetWithText(TextFormField, 'Phone Number'), '0711000001');
    await tester.enterText(find.widgetWithText(TextFormField, 'Password'), 'purple kettle roof');
    await tester.enterText(find.widgetWithText(TextFormField, 'Confirm Password'), 'purple kettle roof');
    await tester.tap(find.byType(CheckboxListTile));
    await wait(tester, steps: 5);
    await tester.tap(find.text('Register'));
    await wait(tester);
    expect(find.widgetWithText(TextFormField, 'Task Title'), findsOneWidget);
  });
}
