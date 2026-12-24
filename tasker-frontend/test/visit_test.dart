import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/router.dart';
import 'package:tasker_frontend/core/storage/secure_storage_service.dart';

import 'support/fake_server.dart';

/// The day of the visit: the code, setting off, the door, and cancelling with a known cost (VISIT-01, VISIT-02, BOOK-05, SYS-03).
void main() {
  Map<String, dynamic> visit({String? setOff, String? arrived, bool locked = false, bool photo = false}) => {
        'setOffFrom': '2027-01-06T05:30:00Z', 'noShowFrom': '2027-01-06T07:30:00Z', 'setOffAt': setOff, 'arrivedAt': arrived,
        'codeLocked': locked, 'needsPhoto': photo,
      };
  Map<String, dynamic> paid(String status, {bool provider = false, List<String> steps = const [], Map<String, dynamic>? v}) => {
        ...testJob, 'status': status, 'priceKes': 2500, 'provider': {'name': 'Mary Wanjiku'}, 'steps': steps, 'visit': v ?? visit(),
        if (provider) ...{'client': null, 'youGetKes': 2250},
      };

  Future<void> open(WidgetTester tester, FakeServer server, {String page = '/jobs/j1'}) async {
    savedLogin(role: server.role);
    final app = await openApp(tester, server);
    app.read(routerProvider).push(page);
    await wait(tester);

  }

  Future<void> tap(WidgetTester tester, String text) async {
    await tester.ensureVisible(find.text(text).last);
    await wait(tester, steps: 2);
    await tester.tap(find.text(text).last);
    await wait(tester);
  }

  testWidgets('the client sees the code after payment, and where the provider is', (tester) async {
    final server = FakeServer()
      ..job = paid('ON_THE_WAY', v: visit(setOff: '2027-01-06T06:20:00Z'))
      ..code = '4827';
    await open(tester, server);
    expect(find.text('Mary is on the way'), findsOneWidget);
    expect(find.text('4827'), findsOneWidget);
    expect(find.text('Give it only when Mary is at your door.'), findsOneWidget);
    expect(find.textContaining('09:20'), findsWidgets);
  });

  testWidgets('without signal the job, its time and the code still open, and nothing can be sent', (tester) async {
    final server = FakeServer()
      ..job = paid('BOOKED', steps: ['CANCEL'])
      ..code = '4827';
    savedLogin();
    await openApp(tester, server); // the home page is enough
    await tester.pumpWidget(const SizedBox()); // closed, and opened again at the door
    await wait(tester);
    server.offline = true;
    final again = await openApp(tester, server);
    again.read(routerProvider).push('/jobs/j1');
    await wait(tester);
    expect(find.text('4827'), findsOneWidget);
    expect(find.textContaining('Wed 6 Jan, 10:00'), findsWidgets);
    expect(find.textContaining('No connection'), findsWidgets);
    expect(find.text('Cancel this job'), findsNothing);
  });

  testWidgets('logging out forgets the code on this phone', (tester) async {
    final server = FakeServer()
      ..job = paid('BOOKED')
      ..code = '4827';
    savedLogin();
    final app = await openApp(tester, server);
    await app.read(secureStorageProvider).forgetLogin();
    expect(await app.read(secureStorageProvider).getJobs(), isNull);
    expect(await app.read(secureStorageProvider).getCode('j1'), isNull);
  });

  testWidgets('cancelling shows the exact cost first, and shows it again when it changed', (tester) async {
    final server = FakeServer()
      ..job = paid('BOOKED', steps: ['CANCEL'])
      ..cancelCost = {'refundKes': 2500, 'feeKes': 0, 'adminDecides': false};
    await open(tester, server);
    await tap(tester, 'Cancel this job');
    expect(find.textContaining('KES 2,500'), findsWidgets);
    server
      ..cancelCost = {'refundKes': 2200, 'feeKes': 300, 'adminDecides': false}
      ..cancelRefusal = {'code': 'REFUND_CHANGED', 'message': 'Mary has set off, so the refund changed.'};
    await tap(tester, 'Cancel this job');
    expect(find.text('Cancel and pay KES 300'), findsOneWidget);
    expect(find.textContaining('KES 2,200', findRichText: true), findsWidgets);
    server.cancelRefusal = null;
    await tap(tester, 'Cancel and pay KES 300');
    expect(server.to('jobs/j1/cancel').map((r) => r.data['shownRefund']), [2500, 2200]);
  });

  testWidgets('the provider sets off, once, with the location of that moment', (tester) async {
    final server = FakeServer()
      ..role = 'PROVIDER'
      ..job = paid('BOOKED', provider: true, steps: ['SET_OFF', 'ARRIVE', 'WITHDRAW']);
    await open(tester, server);
    await tap(tester, 'I’m on my way');
    expect(server.to('jobs/j1/set-off').single.data, {'location': null}, reason: 'the test phone has no location');
  });

  testWidgets('before the time to set off, the page says from when', (tester) async {
    final server = FakeServer()
      ..role = 'PROVIDER'
      ..job = paid('BOOKED', provider: true, steps: ['WITHDRAW']);
    await open(tester, server);
    expect(find.textContaining('Wed 6 Jan, 08:30', findRichText: true), findsOneWidget);
    expect(find.text('I’m on my way'), findsNothing);
  });

  testWidgets('at the door: a wrong code, then the right one', (tester) async {
    final server = FakeServer()
      ..role = 'PROVIDER'
      ..place = {'latitude': -1.3958, 'longitude': 36.762, 'accuracyM': 12.0}
      ..job = paid('ON_THE_WAY', provider: true, steps: ['ARRIVE'])
      ..contact = {'name': 'Wanjiru Kamau', 'phoneNumber': '+254711000001', 'estate': 'Olekasasi', 'landmark': 'Blue gate'}
      ..code = '4827';
    await open(tester, server);
    await tap(tester, 'I’m at the door');
    expect(find.text('Ask Wanjiru for the start code'), findsOneWidget);
    await tester.enterText(field('Start code'), '1111');
    await tap(tester, 'Start the job');
    expect(find.textContaining('You have 4 tries left'), findsOneWidget);
    await tester.enterText(field('Start code'), '4827');
    server.job = paid('IN_PROGRESS', provider: true, v: visit(arrived: '2027-01-06T07:04:00Z'));
    await tap(tester, 'Start the job');
    expect(server.to('jobs/j1/arrive').last.data, {'code': '4827', 'location': server.place, 'withoutLocation': false});
    expect(find.textContaining('10:04'), findsWidgets);
    expect(find.text('Start the job'), findsNothing);
  });

  testWidgets('without location the provider tries again or goes on, and then adds a photo', (tester) async {
    final server = FakeServer()
      ..role = 'PROVIDER'
      ..job = paid('ON_THE_WAY', provider: true, steps: ['ARRIVE'])
      ..code = '4827';
    await open(tester, server);
    await tap(tester, 'I’m at the door');
    await tester.enterText(field('Start code'), '4827');
    expect(find.text('Go on without location'), findsNothing);
    await tap(tester, 'Start the job');
    server.job = paid('IN_PROGRESS', provider: true, v: visit(arrived: '2027-01-06T07:04:00Z', photo: true));
    await tap(tester, 'Go on without location');
    expect(server.to('jobs/j1/arrive').last.data['withoutLocation'], true);
    await tap(tester, 'Add a photo of the work area');
    await tap(tester, 'Choose a photo');
    expect(server.to('jobs/j1/work-area-photos'), hasLength(1));
  });

  testWidgets('after too many wrong codes the page stops asking', (tester) async {
    final server = FakeServer()
      ..role = 'PROVIDER'
      ..job = paid('ON_THE_WAY', provider: true, steps: ['ARRIVE'], v: visit(locked: true));
    await open(tester, server, page: '/jobs/j1/arrive');
    expect(find.textContaining('Too many wrong codes'), findsOneWidget);
    expect(find.text('Start the job'), findsNothing);
  });

  testWidgets('a code is never sent later by itself', (tester) async {
    final server = FakeServer()
      ..role = 'PROVIDER'
      ..job = paid('ON_THE_WAY', provider: true, steps: ['ARRIVE'])
      ..code = '4827';
    await open(tester, server, page: '/jobs/j1/arrive');
    await tester.enterText(field('Start code'), '4827');
    server.offline = true;
    await tap(tester, 'Start the job');
    expect(find.textContaining('No connection'), findsOneWidget);
    server.offline = false;
    await wait(tester, steps: 300);
    expect(server.to('jobs/j1/arrive'), hasLength(1));
  });

  for (final (role, page, status) in [('CLIENT', '/jobs/j1', 'ON_THE_WAY'), ('PROVIDER', '/jobs/j1', 'BOOKED'), ('PROVIDER', '/jobs/j1/arrive', 'ON_THE_WAY')]) {
    testWidgets('$page of a $status job fits a small phone with large letters ($role)', (tester) async {
      savedLogin(role: role);
      tester.platformDispatcher.textScaleFactorTestValue = 1.3;
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      final server = FakeServer()
        ..role = role
        ..code = '4827'
        ..contact = {'name': 'Wanjiru Kamau', 'phoneNumber': '+254711000001', 'estate': 'Olekasasi', 'landmark': 'Blue gate'}
        ..job = paid(status, provider: role == 'PROVIDER', steps: role == 'PROVIDER' ? ['SET_OFF', 'ARRIVE', 'WITHDRAW'] : ['CANCEL']);
      final app = await openApp(tester, server, size: const Size(360, 640));
      app.read(routerProvider).go(page);
      await wait(tester);
      expect(tester.takeException(), isNull);
    });
  }
}
