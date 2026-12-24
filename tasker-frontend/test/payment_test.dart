import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/router.dart';

import 'support/fake_server.dart';

/// PAY-02: the screen says exactly what M-Pesa's result is, and never asks for money twice.
void main() {
  Map<String, dynamic> payment(String state, {String? reason, String? receipt, String charge = 'c1'}) => {
        'id': 'p1', 'chargeId': charge, 'state': state, 'amountKes': 2500, 'phoneNumber': '+254711000001', 'reason': reason, 'receipt': receipt,
      };
  FakeServer waitingForMoney() => FakeServer()
    ..job = {...testJob, 'status': 'ACCEPTED', 'priceKes': 2500, 'provider': {'name': 'Mary Wanjiku'}, 'payBy': '2027-01-04T06:30:00Z', 'steps': ['PAY', 'CANCEL']};

  Future<void> open(WidgetTester tester, FakeServer server, [String page = '/payment/j1']) async {
    savedLogin();
    final app = await openApp(tester, server);
    app.read(routerProvider).push(page);
    await wait(tester);
  }

  testWidgets('from the prompt to booked, without touching anything', (tester) async {
    final server = waitingForMoney();
    await open(tester, server);
    expect(find.text('Test mode'), findsOneWidget);
    await tester.tap(find.text('Pay KES 2,500'));
    await wait(tester);
    final sent = server.to('jobs/j1/payments').where((r) => r.method == 'POST').single;
    expect(sent.data, {'chargeId': 'c1', 'phoneNumber': '+254711000001'}, reason: 'the server knows the price');
    expect(sent.headers['Idempotency-Key'], hasLength(32));
    expect(find.text('Check your phone'), findsOneWidget);
    expect(find.textContaining('0711 000 001'), findsOneWidget);

    server.payments = [payment('CHECKING')];
    await wait(tester, steps: 40);
    expect(find.text('We are checking'), findsOneWidget);
    expect(find.textContaining('Do not pay again'), findsOneWidget);
    expect(find.text('Try again'), findsNothing);

    server
      ..payments = [payment('PAID', receipt: 'RCPT1')]
      ..job = {...server.job!, 'status': 'BOOKED', 'steps': []};
    await wait(tester, steps: 40);
    expect(find.text('You’re booked'), findsOneWidget);
    expect(find.textContaining('RCPT1'), findsOneWidget);
  });

  testWidgets('opening the app again shows the same state, and no second prompt', (tester) async {
    final server = waitingForMoney()..payments = [payment('ENTER_PIN')];
    await open(tester, server);
    expect(find.text('Check your phone'), findsOneWidget);
    expect(find.text('Pay KES 2,500'), findsNothing);
    expect(server.to('jobs/j1/payments').where((r) => r.method == 'POST'), isEmpty);
  });

  testWidgets('only a confirmed failure offers "Try again", with a new key', (tester) async {
    final server = waitingForMoney()..payments = [payment('FAILED', reason: 'There was not enough money on M-Pesa.')];
    await open(tester, server);
    expect(find.text('You have not been charged'), findsOneWidget);
    expect(find.textContaining('not enough money'), findsOneWidget);
    await tester.tap(find.text('Try again'));
    await wait(tester);
    expect(find.text('Check your phone'), findsOneWidget);
    expect(server.to('jobs/j1/payments').where((r) => r.method == 'POST'), hasLength(1));
  });

  testWidgets('another number can be used after a failure', (tester) async {
    final server = waitingForMoney()..payments = [payment('FAILED', reason: 'The payment was cancelled on the phone.')];
    await open(tester, server);
    await tester.tap(find.text('Use another number'));
    await wait(tester);
    await tester.enterText(field('M-Pesa number'), '0722000005');
    await tester.tap(find.text('Pay KES 2,500'));
    await wait(tester);
    expect(server.to('jobs/j1/payments').where((r) => r.method == 'POST').single.data['phoneNumber'], '+254722000005');
  });

  testWidgets('after a lost answer the same key is sent again', (tester) async {
    final server = waitingForMoney()..losePaymentAnswers = true;
    await open(tester, server);
    await tester.tap(find.text('Pay KES 2,500'));
    await wait(tester);
    expect(find.text('Check your phone'), findsNothing);
    expect(find.textContaining('We do not know'), findsOneWidget);
    server.losePaymentAnswers = false;
    await tester.ensureVisible(find.text('Pay KES 2,500'));
    await tester.tap(find.text('Pay KES 2,500'));
    await wait(tester);
    final keys = server.to('jobs/j1/payments').where((r) => r.method == 'POST').map((r) => r.headers['Idempotency-Key']).toList();
    expect(keys, hasLength(2));
    expect(keys.toSet(), hasLength(1));
  });

  testWidgets('our team is checking', (tester) async {
    await open(tester, waitingForMoney()..payments = [payment('REVIEW')]);
    expect(find.text('Our team is checking'), findsOneWidget);
    expect(find.textContaining('Do not pay again'), findsOneWidget);
  });

  testWidgets('a failure for an earlier provider does not hide the new price', (tester) async {
    await open(tester, waitingForMoney()..payments = [payment('FAILED', charge: 'old')]);
    expect(find.text('Pay KES 2,500'), findsOneWidget);
  });

  testWidgets('money on its way back is shown on the job', (tester) async {
    final server = FakeServer()
      ..job = testJob
      ..refunds = [
        {'id': 'r1', 'state': 'SENT', 'amountKes': 2500, 'phoneNumber': '+254711000001', 'receipt': null},
        {'id': 'r2', 'state': 'DELAYED', 'amountKes': 800, 'phoneNumber': '+254711000001', 'receipt': null}
      ];
    await open(tester, server, '/jobs/j1');
    expect(find.textContaining('KES 2,500 is on its way back'), findsOneWidget);
    expect(find.textContaining('nothing to do'), findsOneWidget);
  });

  for (final (role, name) in [('CLIENT', 'Mary Wanjiku'), ('PROVIDER', 'Amina Yusuf')]) {
    testWidgets('after payment the $role can call', (tester) async {
      savedLogin(role: role);
      final server = FakeServer()
        ..role = role
        ..job = {...testJob, 'status': 'BOOKED', 'priceKes': 2500, 'provider': {'name': 'Mary Wanjiku'}, 'steps': ['CANCEL'],
          if (role == 'PROVIDER') ...{'client': null, 'estate': null, 'landmark': null, 'youGetKes': 2250}}
        ..contact = {'name': name, 'phoneNumber': '+254711000002', 'estate': 'Olekasasi', 'landmark': 'Blue gate', 'latitude': null, 'longitude': null};
      final app = await openApp(tester, server);
      app.read(routerProvider).push('/jobs/j1');
      await wait(tester);
      expect(find.text('Call ${name.split(' ').first}'), findsOneWidget);
      expect(find.text('0711 000 002'), findsOneWidget);
      expect(find.text('Blue gate'), findsOneWidget);
      expect(server.to('jobs/j1/contact'), hasLength(1), reason: 'each look is recorded, so it is not asked again and again');
    });
  }

  testWidgets('before payment nobody asks for the contact', (tester) async {
    final server = waitingForMoney();
    await open(tester, server, '/jobs/j1');
    expect(server.to('jobs/j1/contact'), isEmpty);
  });
}
