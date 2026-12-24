import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/router.dart';
import 'package:tasker_frontend/core/utils/kenya_time.dart';

import 'support/fake_server.dart';

/// Booking from the client's side and answering from the provider's side, on a fake server.
void main() {
  test('times are shown and chosen in Kenyan time, whatever the phone is set to', () {
    expect(kenyaTime(DateTime.utc(2027, 1, 6, 7)), 'Wed 6 Jan, 10:00');
    expect(kenyaTime(DateTime.utc(2027, 1, 6, 22, 5)), 'Thu 7 Jan, 01:05');
    expect(fromKenya(DateTime(2027, 1, 6), const TimeOfDay(hour: 1, minute: 30)), DateTime.utc(2027, 1, 5, 22, 30));
  });

  testWidgets('a price that changed is shown before asking again', (tester) async {
    savedLogin();
    final server = FakeServer()
      ..job = {...testJob, 'steps': ['CHOOSE_PROVIDER', 'CANCEL']}
      ..choiceRefusal = {'code': 'PRICE_CHANGED', 'message': "Mary's price is now KES 2,700. Check it and choose again."};
    final app = await openApp(tester, server);
    app.read(routerProvider).push('/jobs/j1/providers');
    await wait(tester);
    expect(find.text('KES 2,500'), findsOneWidget);
    expect(find.textContaining('KES 2,500 in total', findRichText: true), findsOneWidget);
    await tester.tap(find.text('Ask Mary'));
    await wait(tester);
    expect(server.to('jobs/j1/invitations').single.data, {'providerId': 'p1', 'shownPrice': 2500});
    expect(find.textContaining('KES 2,700'), findsOneWidget);
    expect(server.to('jobs/j1/providers').length, 2, reason: 'the list is loaded again');
  });

  testWidgets('a retry after a lost answer sends the same key, and no place is invented', (tester) async {
    savedLogin();
    final server = FakeServer()..job = testJob;
    final app = await openApp(tester, server);
    app.read(routerProvider).push('/jobs/create/1');
    await wait(tester);
    server.loseJobAnswers = true;
    await fillBooking(tester);
    expect(find.textContaining('No connection'), findsOneWidget);
    server.loseJobAnswers = false;
    await tester.pump(const Duration(seconds: 5)); // the message at the bottom goes away
    await wait(tester);
    await tester.tap(find.text('See who can come'));
    await wait(tester);

    final sent = server.requests.where((r) => r.method == 'POST' && r.path == 'jobs').toList();
    expect(sent, hasLength(2));
    expect(sent[0].headers['Idempotency-Key'], hasLength(32));
    expect(sent[1].headers['Idempotency-Key'], sent[0].headers['Idempotency-Key']);
    expect(sent[1].data['areaId'], 1);
    expect(sent[1].data.containsKey('latitude'), isFalse);
    expect(find.text('Ask Mary'), findsOneWidget);
  });

  testWidgets('an empty list says so', (tester) async {
    savedLogin();
    final server = FakeServer()
      ..job = testJob
      ..providers = [];
    final app = await openApp(tester, server);
    app.read(routerProvider).push('/jobs/j1/providers');
    await wait(tester);
    expect(find.textContaining('Nobody is available'), findsOneWidget);
  });

  testWidgets('a refused payment is never shown as sent', (tester) async {
    savedLogin();
    final server = FakeServer()
      ..job = {...testJob, 'status': 'ACCEPTED', 'priceKes': 2500, 'steps': ['PAY', 'CANCEL']}
      ..paymentRefusal = {'code': 'PAYMENT_NOT_STARTED', 'message': 'M-Pesa did not take the request. You have not paid.'};
    final app = await openApp(tester, server);
    app.read(routerProvider).push('/payment/j1');
    await wait(tester);
    expect(find.widgetWithText(TextFormField, '0711 000 001'), findsOneWidget, reason: 'their own number');
    await tester.tap(find.text('Pay KES 2,500'));
    await wait(tester);
    expect(find.text('Check your phone'), findsNothing);
    expect(find.textContaining('You have not paid'), findsOneWidget);
    expect(server.to('jobs/j1/payments').singleWhere((r) => r.method == 'POST').data.keys, unorderedEquals(['chargeId', 'phoneNumber']), reason: 'the server knows the price');
  });

  testWidgets('a provider sees a request and accepts it', (tester) async {
    savedLogin(role: 'PROVIDER');
    final server = FakeServer()
      ..role = 'PROVIDER'
      ..job = {...testJob, 'client': null, 'estate': null, 'landmark': null, 'priceKes': 2500, 'youGetKes': 2250, 'distanceKm': 2,
        'invitation': {'providerId': 'u1', 'providerName': 'Amina', 'answerBy': '2027-01-04T07:00:00Z'},
        'steps': ['ACCEPT', 'DECLINE', 'ASK_QUESTION']};
    await openApp(tester, server);
    expect(find.text('24'), findsNothing, reason: 'no sample numbers');
    await tester.tap(find.text('See the request'));
    await wait(tester);
    expect(find.textContaining('Zeidi keeps KES 250'), findsOneWidget);
    await tester.tap(find.text('Accept for KES 2,250'));
    await wait(tester);
    expect(server.to('jobs/j1/accept'), hasLength(1));
  });

  testWidgets('switching off is saved on the server', (tester) async {
    savedLogin(role: 'PROVIDER');
    final server = FakeServer()..role = 'PROVIDER';
    await openApp(tester, server);
    await tester.tap(find.byType(Switch));
    await wait(tester);
    expect(server.to('me/availability').single.data, {'isAvailable': false});
    expect(tester.widget<Switch>(find.byType(Switch)).value, isFalse);
  });
}
