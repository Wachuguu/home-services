import 'package:flutter/material.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/router.dart';

import 'support/fake_server.dart';

/// Applying for work, own prices, photos, and what an admin does.
void main() {
  Future<void> tap(WidgetTester tester, String text) async {
    await tester.ensureVisible(find.text(text).last);
    await wait(tester, steps: 2);
    await tester.tap(find.text(text).last);
    await wait(tester);
  }

  /// On Android the app asks where the photo comes from.
  Future<void> pickPhoto(WidgetTester tester, String button) async {
    await tap(tester, button);
    await tap(tester, 'Choose a photo');
  }

  testWidgets('a provider applies: photos, prices, two people, and one SMS code', (tester) async {
    savedLogin(role: 'PROVIDER', approved: false);
    final server = FakeServer()
      ..role = 'PROVIDER'
      ..approved = false
      ..phoneVerified = false;
    await openApp(tester, server);
    await tap(tester, 'Apply for work');
    expect(find.text('Add the 3 missing photos to go on.'), findsOneWidget);
    for (final photo in ['Front of your ID', 'Back of your ID', 'A photo of your face']) {
      await pickPhoto(tester, photo);
    }
    expect(server.to('me/application/files').map((r) => r.queryParameters['kind']), ['ID_FRONT', 'ID_BACK', 'SELFIE']);
    await tap(tester, 'Next: services and prices');

    await tester.enterText(field('price 1 7'), '9000');
    await tester.pump();
    expect(find.text('Choose KES 1,500 to 4,200'), findsOneWidget);
    await tap(tester, 'Next: two people we can call');
    expect(server.requests.where((r) => r.method == 'PUT'), isEmpty, reason: 'a price outside the range is not sent');
    await tester.enterText(field('price 1 7'), '2,500');
    await tester.pump();
    await tap(tester, 'Next: two people we can call');

    await tester.enterText(field('Name of person 1'), 'J. Otieno');
    await tester.enterText(field('Phone number of person 1'), '0711 000 006');
    await tester.enterText(field('Name of person 2'), 'P. Njeri');
    await tester.enterText(field('Phone number of person 2'), '0711000001');
    await tap(tester, 'Next: check and send');
    expect(find.text('This is your own number.'), findsOneWidget);
    await tester.enterText(field('Phone number of person 2'), '0711000007');
    await tap(tester, 'Next: check and send');

    await tap(tester, 'Send my application');
    await tester.enterText(field('Code'), '123456');
    await tap(tester, 'Send my application');
    final sent = server.to('me/application').where((r) => r.method == 'POST').single.data;
    expect(sent['services'], [
      {'serviceId': 1, 'sizeId': 7, 'priceKes': 2500},
      {'serviceId': 2, 'sizeId': null, 'priceKes': 350},
    ]);
    expect(sent['referees'], hasLength(2));
    expect(find.text('We are checking'), findsOneWidget);
  });

  testWidgets('a refused provider sees why', (tester) async {
    savedLogin(role: 'PROVIDER', approved: false);
    final server = FakeServer()
      ..role = 'PROVIDER'
      ..approved = false
      ..application = {'status': 'REJECTED', 'reason': 'The ID photo is not readable', 'photos': ['ID_FRONT', 'ID_BACK', 'SELFIE']};
    await openApp(tester, server);
    await tap(tester, 'Not approved yet');
    expect(find.textContaining('The ID photo is not readable', findRichText: true), findsOneWidget);
    await tap(tester, 'Correct it and send again');
    expect(find.text('Show us who you are'), findsOneWidget);
  });

  testWidgets('a photo goes with a booking, and a lost photo never loses the booking', (tester) async {
    savedLogin();
    final server = FakeServer()..job = testJob;
    final app = await openApp(tester, server);
    app.read(routerProvider).push('/jobs/create/1');
    await wait(tester);
    await pickPhoto(tester, 'Add a photo');
    await fillBooking(tester);
    expect(server.to('jobs/j1/photos'), hasLength(1));
    expect(find.text('Ask Mary'), findsOneWidget);
  });

  testWidgets('a missing answer that is out of sight is shown, not skipped', (tester) async {
    savedLogin();
    final server = FakeServer();
    final app = await openApp(tester, server, size: const Size(360, 640));
    app.read(routerProvider).push('/jobs/create/1');
    await wait(tester);
    await tester.tap(find.text('See who can come'));
    await wait(tester);
    expect(find.text('Write your estate.').hitTestable(), findsOneWidget);
    expect(server.to('jobs').where((r) => r.method == 'POST'), isEmpty);
  });

  testWidgets('another size is changed on the server and the prices are loaded again', (tester) async {
    savedLogin();
    final server = FakeServer()..job = testJob;
    final app = await openApp(tester, server);
    app.read(routerProvider).push('/jobs/j1/providers');
    await wait(tester);
    await tap(tester, '1 bedroom');
    expect(server.requests.singleWhere((r) => r.method == 'PATCH').data, {'sizeId': 7});
    expect(server.to('jobs/j1/providers'), hasLength(2));
  });

  testWidgets('an admin logs in with a password and an authenticator code, every time', (tester) async {
    FlutterSecureStorage.setMockInitialValues({});
    final server = FakeServer()
      ..role = 'ADMIN'
      ..loginAnswer = {'next': 'SET_UP_AUTHENTICATOR', 'challengeId': 'c1', 'setupKey': 'ABCDEFGH'};
    await openApp(tester, server);
    await goToLogin(tester);
    await tester.enterText(field('Phone number'), '0711000001');
    await tester.enterText(field('Password'), 'password123');
    await tap(tester, 'Log in');
    expect(find.text('ABCD EFGH'), findsOneWidget);
    expect(find.text('To do'), findsNothing);
    await tester.enterText(field('6 numbers from the app'), '402 719');
    await tap(tester, 'Log in');
    expect(server.to('auth/login/code').single.data, {'challengeId': 'c1', 'code': '402719'});
    expect(find.text('New provider: Mary Atieno'), findsOneWidget);
  });

  testWidgets('an admin must compare, call and write a reason before approving', (tester) async {
    savedLogin(role: 'ADMIN');
    final server = FakeServer()..role = 'ADMIN';
    await openApp(tester, server);
    await tap(tester, 'New provider: Mary Atieno');
    Iterable<Object?> decisions() => server.requests.where((r) => r.path.endsWith('/approve')).map((r) => r.data);
    Iterable<String> photos() => server.requests.map((r) => r.path).where((p) => p.contains('/files/'));
    expect(photos(), isEmpty, reason: 'every opening is recorded, so nothing opens by itself');
    await tap(tester, 'Approve Mary');
    await tap(tester, 'I compared the ID with the face photo');
    await tap(tester, 'Approve Mary');
    await tap(tester, 'I called both people');
    await tap(tester, 'Approve Mary');
    expect(decisions(), isEmpty, reason: 'still no reason');
    await tester.enterText(field('Why?'), 'ID matches');
    await tester.ensureVisible(find.text('Open').first);
    await tap(tester, 'Open');
    expect(photos(), hasLength(1));
    await tap(tester, 'Approve Mary');
    expect(decisions(), [{'idChecked': true, 'refereesCalled': true, 'reason': 'ID matches'}]);
    expect(find.text('To do'), findsWidgets);
  });

  testWidgets('a short page starts right below its header', (tester) async {
    savedLogin(role: 'PROVIDER');
    await openApp(tester, FakeServer()..role = 'PROVIDER');
    expect(tester.getTopLeft(find.text('No requests yet')).dy, lessThan(250));
  });

  testWidgets('a client cannot open admin pages', (tester) async {
    savedLogin();
    final server = FakeServer();
    final app = await openApp(tester, server);
    app.read(routerProvider).go('/admin');
    await wait(tester);
    expect(find.text('Need it done?'), findsOneWidget);
    expect(server.requests.where((r) => r.path.startsWith('admin')), isEmpty);
  });

  for (final state in ['ENTER_PIN', 'CHECKING', 'REVIEW', 'PAID', 'FAILED']) {
    testWidgets('a payment that is $state fits a small phone with large letters', (tester) async {
      savedLogin();
      tester.platformDispatcher.textScaleFactorTestValue = 1.3;
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      final server = FakeServer()
        ..job = {...testJob, 'status': state == 'PAID' ? 'BOOKED' : 'ACCEPTED', 'priceKes': 2500, 'provider': {'name': 'Mary Wanjiku'}, 'payBy': '2027-01-04T06:30:00Z', 'steps': []}
        ..payments = [{'id': 'p1', 'chargeId': 'c1', 'state': state, 'amountKes': 2500, 'phoneNumber': '+254711000001', 'reason': 'The payment was cancelled on the phone.', 'receipt': null}];
      final app = await openApp(tester, server, size: const Size(360, 640));
      app.read(routerProvider).go('/payment/j1');
      await wait(tester);
      expect(tester.takeException(), isNull);
      expect(find.text('Test mode'), findsOneWidget);
    });
  }

  // A layout that does not fit makes the test fail by itself.
  for (final (role, page) in [
    ('CLIENT', '/client-home'), ('CLIENT', '/jobs/create/1'), ('CLIENT', '/jobs/j1'), ('CLIENT', '/jobs/j1/providers'), ('CLIENT', '/payment/j1'),
    ('PROVIDER', '/provider-home'), ('PROVIDER', '/jobs/j1'), ('PROVIDER', '/prices'), ('PROVIDER', '/apply'),
    ('ADMIN', '/admin'), ('ADMIN', '/admin/providers/p9'), ('', '/welcome'), ('', '/login'), ('', '/register'),
  ]) {
    testWidgets('$page fits a small phone with large letters ($role)', (tester) async {
      role.isEmpty ? FlutterSecureStorage.setMockInitialValues({}) : savedLogin(role: role);
      tester.platformDispatcher.textScaleFactorTestValue = 1.3;
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      final server = FakeServer()
        ..role = role
        ..job = {...testJob, 'status': 'ACCEPTED', 'priceKes': 2500, 'provider': {'name': 'Mary Wanjiku'}, 'payBy': '2027-01-04T06:30:00Z',
          'photos': ['x1'], 'steps': ['PAY', 'CANCEL'], if (role == 'PROVIDER') ...{'client': null, 'youGetKes': 2250}};
      final app = await openApp(tester, server, size: const Size(360, 640));
      app.read(routerProvider).go(page);
      await wait(tester);
      expect(tester.takeException(), isNull);
    });
  }
}
