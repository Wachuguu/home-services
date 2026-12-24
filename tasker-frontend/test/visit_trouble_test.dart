import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/router.dart';

import 'support/fake_server.dart';

/// When a visit does not go as planned, and the shopping list (A-02, A-05, BOOK-05).
void main() {
  String ago(int minutes) => DateTime.now().toUtc().subtract(Duration(minutes: minutes)).toIso8601String();
  const start = '2027-01-06T07:00:00Z';
  Map<String, dynamic> absence({required int openedAgo, bool called = false, String? submitted, bool answered = false}) => {
        'openedAt': ago(openedAgo), 'callTapped': called, 'submitFrom': ago(openedAgo - 15), 'submittedAt': submitted,
        'answerBy': submitted == null ? null : '2027-01-07T07:18:00Z', 'answered': answered,
      };
  Map<String, dynamic> job({bool provider = false, String status = 'ON_THE_WAY', List<String> steps = const [], Map<String, dynamic>? absent}) => {
        ...testJob, 'status': status, 'priceKes': 2500, 'provider': {'name': 'Mary Wanjiku'}, 'steps': steps,
        'visit': {'setOffFrom': start, 'noShowFrom': start, 'setOffAt': start, 'arrivedAt': null, 'codeLocked': false, 'needsPhoto': false, 'absence': absent},
        if (provider) ...{'client': null, 'youGetKes': 2250},
      };
  const wanjiru = {'name': 'Wanjiru Kamau', 'phoneNumber': '+254711000001', 'estate': 'Olekasasi', 'landmark': 'Blue gate'};
  const mary = {'name': 'Mary Wanjiku', 'phoneNumber': '+254711000002', 'estate': 'Olekasasi', 'landmark': 'Blue gate'};
  const atDoor = ['ARRIVE', 'CLIENT_NOT_AVAILABLE', 'WITHDRAW'];

  Future<void> open(WidgetTester tester, FakeServer server, {String page = '/jobs/j1', Size size = const Size(540, 1200)}) async {
    savedLogin(role: server.role);
    final app = await openApp(tester, server, size: size);
    app.read(routerProvider).push(page);
    await wait(tester);
  }

  Future<void> tap(WidgetTester tester, String text) async {
    await tester.ensureVisible(find.text(text).last);
    await wait(tester, steps: 2);
    await tester.tap(find.text(text).last);
    await wait(tester);
  }

  bool canTap(WidgetTester tester, String text) =>
      tester.widget<ButtonStyleButton>(find.ancestor(of: find.text(text), matching: find.bySubtype<ButtonStyleButton>())).enabled;

  FakeServer provider(Map<String, dynamic> job) => FakeServer()
    ..role = 'PROVIDER'
    ..contact = wanjiru
    ..job = job;

  group('the provider finds nobody', () {
    testWidgets('before the booked time the door page does not offer it', (tester) async {
      await open(tester, provider(job(provider: true, steps: ['ARRIVE'])), page: '/jobs/j1/arrive');
      expect(find.text('No one is here'), findsNothing);
    });

    testWidgets('without a location it asks once more, then goes on', (tester) async {
      final server = provider(job(provider: true, steps: atDoor));
      await open(tester, server);
      await tap(tester, 'I’m at the door');
      await tap(tester, 'No one is here');
      expect(find.textContaining('We could not see where you are'), findsOneWidget);
      server.job = job(provider: true, steps: atDoor, absent: absence(openedAgo: 0));
      await tap(tester, 'Go on without location');
      expect(server.to('jobs/j1/client-not-available').map((r) => r.data['withoutLocation']), [false, true]);
      expect(server.to('jobs/j1/arrive'), isEmpty);
      expect(find.text('No one is here?'), findsOneWidget);
    });

    testWidgets('it waits for the call and for 15 minutes', (tester) async {
      final server = provider(job(provider: true, steps: atDoor, absent: absence(openedAgo: 5)));
      await open(tester, server, page: '/jobs/j1/no-one-here');
      expect(find.text('10 minutes'), findsOneWidget);
      expect(canTap(tester, 'Report that no one is here'), isFalse);
      server.job = job(provider: true, steps: atDoor, absent: absence(openedAgo: 5, called: true));
      await tap(tester, 'Call Wanjiru');
      expect(server.to('jobs/j1/client-not-available/call-tapped'), hasLength(1));
      expect(canTap(tester, 'Report that no one is here'), isFalse, reason: 'the wait is not over');
    });

    testWidgets('after 15 minutes the call is still needed', (tester) async {
      await open(tester, provider(job(provider: true, steps: atDoor, absent: absence(openedAgo: 20))), page: '/jobs/j1/no-one-here');
      expect(canTap(tester, 'Report that no one is here'), isFalse);
    });

    testWidgets('it sends the report and then says what happens, without promising money', (tester) async {
      final server = provider(job(provider: true, steps: atDoor, absent: absence(openedAgo: 20, called: true)));
      await open(tester, server);
      await tap(tester, 'I’m at the door');
      await tap(tester, 'No one is here');
      expect(server.to('jobs/j1/client-not-available'), isEmpty, reason: 'it was already started');
      server.reportRefusal = {'code': 'TOO_EARLY', 'message': 'Please wait 15 minutes in all before you report it.'};
      await tap(tester, 'Report that no one is here');
      expect(find.textContaining('Please wait 15 minutes'), findsOneWidget);
      server
        ..reportRefusal = null
        ..job = job(provider: true, steps: atDoor, absent: absence(openedAgo: 21, called: true, submitted: '2027-01-06T07:18:00Z'));
      await tap(tester, 'Report that no one is here');
      expect(find.text('We are looking at it'), findsOneWidget);
      expect(find.text('until Thu 7 Jan, 10:18'), findsOneWidget);
      expect(find.textContaining('you will be paid'), findsNothing);
      await tap(tester, 'I have the start code');
      expect(field('Start code'), findsOneWidget);
    });
  });

  group('the client', () {
    testWidgets('is told at once that the provider cannot find them', (tester) async {
      await open(tester, FakeServer()..contact = mary..job = job(absent: absence(openedAgo: 2)));
      expect(find.textContaining('cannot find you', findRichText: true), findsOneWidget);
      expect(find.text('Say what happened'), findsNothing);
    });

    testWidgets('answers the report', (tester) async {
      final server = FakeServer()
        ..contact = mary
        ..job = job(absent: absence(openedAgo: 20, called: true, submitted: '2027-01-06T07:18:00Z'));
      await open(tester, server);
      expect(find.text('Mary could not find you'), findsOneWidget);
      await tap(tester, 'Say what happened');
      await tap(tester, 'Send my answer');
      expect(server.to('jobs/j1/client-not-available/answer'), isEmpty, reason: 'nothing was written');
      await tester.enterText(field('What happened?'), 'I was at home. Nobody knocked.');
      server.job = job(absent: absence(openedAgo: 20, called: true, submitted: '2027-01-06T07:18:00Z', answered: true));
      await tap(tester, 'Send my answer');
      expect(server.to('jobs/j1/client-not-available/answer').single.data, {'text': 'I was at home. Nobody knocked.'});
      expect(find.textContaining('We have your answer', findRichText: true), findsOneWidget);
      expect(find.text('Say what happened'), findsNothing);
    });

    testWidgets('keeps the words when there is no signal', (tester) async {
      final server = FakeServer()..job = job(absent: absence(openedAgo: 20, submitted: '2027-01-06T07:18:00Z'));
      await open(tester, server, page: '/jobs/j1/answer');
      await tester.enterText(field('What happened?'), 'I was at home.');
      server.offline = true;
      await tap(tester, 'Send my answer');
      expect(find.text('I was at home.'), findsOneWidget);
    });

    testWidgets('reports a no-show only after being asked once more', (tester) async {
      final server = FakeServer()..contact = mary..job = job(steps: ['NO_SHOW', 'CANCEL']);
      await open(tester, server);
      await tap(tester, 'Mary did not come');
      expect(find.textContaining('KES 2,500'), findsWidgets);
      await tap(tester, 'Wait a little longer');
      expect(server.to('jobs/j1/no-show'), isEmpty);
      await tap(tester, 'Mary did not come');
      server
        ..job = job(status: 'REQUESTED', steps: ['CHOOSE_PROVIDER', 'CANCEL'])
        ..refunds = [{'state': 'SENT', 'amountKes': 2500, 'phoneNumber': '+254711000001', 'receipt': null}];
      await tap(tester, 'Mary did not come');
      expect(server.to('jobs/j1/no-show'), hasLength(1));
      expect(find.textContaining('You have not paid anything'), findsNothing);
      expect(find.textContaining('KES 2,500', findRichText: true), findsWidgets);
    });

    testWidgets('is not promised a refund for a no-show when the provider says nobody was there', (tester) async {
      await open(tester, FakeServer()..job = job(steps: ['NO_SHOW'], absent: absence(openedAgo: 20, submitted: '2027-01-06T07:18:00Z')));
      await tap(tester, 'Mary did not come');
      expect(find.textContaining('You get all'), findsNothing);
      expect(find.textContaining('Our team'), findsWidgets);
    });

    testWidgets('can say that the provider asked for the cancelling', (tester) async {
      final server = FakeServer()
        ..job = job(steps: ['CANCEL'])
        ..cancelCost = {'refundKes': 2200, 'feeKes': 300, 'adminDecides': false};
      await open(tester, server);
      await tap(tester, 'Cancel this job');
      await tap(tester, 'Mary asked me to cancel');
      expect(find.text('Cancel and pay KES 300'), findsNothing);
      await tap(tester, 'Cancel and let the team decide');
      expect(server.to('jobs/j1/cancel').single.data, {'shownRefund': 2200, 'providerAskedMe': true});
    });

    testWidgets('is not asked about it when cancelling is free', (tester) async {
      await open(tester, FakeServer()..job = job(status: 'BOOKED', steps: ['CANCEL'])..cancelCost = {'refundKes': 2500, 'feeKes': 0, 'adminDecides': false});
      await tap(tester, 'Cancel this job');
      expect(find.text('Mary asked me to cancel'), findsNothing);
    });
  });

  group('the shopping list', () {
    testWidgets('the provider writes it, and what is still in the fields goes along', (tester) async {
      final server = provider(job(provider: true, steps: ['WRITE_SHOPPING_LIST']));
      await open(tester, server);
      await tap(tester, 'Shopping list');
      expect(find.textContaining('Cash you give', findRichText: true), findsOneWidget);
      await tester.enterText(field('What'), 'Tap washer');
      await tap(tester, 'Add to the list');
      expect(find.text('Write how much.'), findsOneWidget);
      await tester.enterText(field('How much'), '2');
      await tap(tester, 'Add to the list');
      await tester.enterText(field('What'), 'Thread tape');
      await tester.enterText(field('How much'), '1 roll');
      await tap(tester, 'Send the list to Wanjiru');
      expect(server.to('jobs/j1/shopping-list').singleWhere((r) => r.method == 'PUT').data, {
        'items': [{'name': 'Tap washer', 'quantity': '2'}, {'name': 'Thread tape', 'quantity': '1 roll'}]
      });
      expect(find.text('You get'), findsOneWidget, reason: 'back on the job');
    });

    testWidgets('leaving with lines that were not sent asks first', (tester) async {
      final server = provider(job(provider: true, steps: ['WRITE_SHOPPING_LIST']))..shopping = [{'id': 's0', 'name': 'Tap washer', 'quantity': '2', 'bought': true}];
      await open(tester, server);
      await tap(tester, 'Shopping list');
      await tap(tester, 'Remove');
      await tap(tester, 'Your job');
      expect(find.text('Leave without sending?'), findsOneWidget);
      await tap(tester, 'Stay here');
      await tap(tester, 'Your job');
      await tap(tester, 'Leave');
      expect(find.text('You get'), findsOneWidget);
      expect(server.to('jobs/j1/shopping-list').where((r) => r.method == 'PUT'), isEmpty);
    });

    testWidgets('the client sees the warning and ticks what they have', (tester) async {
      final server = FakeServer()
        ..contact = mary
        ..job = job(steps: ['TICK_SHOPPING_LIST'])
        ..shopping = [{'id': 's0', 'name': 'Tap washer', 'quantity': '2', 'bought': false}, {'id': 's1', 'name': 'Thread tape', 'quantity': '1 roll', 'bought': true}];
      await open(tester, server);
      expect(find.text('You have 1 of 2'), findsOneWidget);
      await tap(tester, 'What to buy');
      expect(find.textContaining('Cash you give', findRichText: true), findsOneWidget);
      await tap(tester, 'Tap washer');
      expect(server.to('jobs/j1/shopping-list/s0').single.data, {'bought': true});
      server.offline = true;
      await tap(tester, 'Tap washer');
      expect(tester.widgetList<Checkbox>(find.byType(Checkbox)).map((box) => box.value), [true, true], reason: 'not saved, so not shown as saved');
    });

    testWidgets('without a list the client sees nothing about it', (tester) async {
      await open(tester, FakeServer()..job = job(steps: ['TICK_SHOPPING_LIST']));
      expect(find.text('What to buy'), findsNothing);
    });
  });

  for (final (role, page) in [('PROVIDER', 'no-one-here'), ('PROVIDER', 'shopping-list'), ('PROVIDER', 'arrive'), ('PROVIDER', ''), ('CLIENT', 'answer'), ('CLIENT', 'shopping-list'), ('CLIENT', '')]) {
    testWidgets('$role /$page fits a small phone with large letters', (tester) async {
      tester.platformDispatcher.textScaleFactorTestValue = 1.3;
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      final isProvider = role == 'PROVIDER';
      final server = FakeServer()
        ..role = role
        ..contact = isProvider ? wanjiru : mary
        ..code = '4827'
        ..shopping = [{'id': 's0', 'name': 'PVC pipe, half inch, white', 'quantity': '3 metres', 'bought': true}]
        ..job = job(provider: isProvider, steps: isProvider ? [...atDoor, 'WRITE_SHOPPING_LIST'] : ['NO_SHOW', 'CANCEL', 'TICK_SHOPPING_LIST'],
            absent: absence(openedAgo: 20, submitted: page == 'no-one-here' ? null : '2027-01-06T07:18:00Z'));
      await open(tester, server, page: page.isEmpty ? '/jobs/j1' : '/jobs/j1/$page', size: const Size(360, 640));
      expect(tester.takeException(), isNull);
    });
  }
}
