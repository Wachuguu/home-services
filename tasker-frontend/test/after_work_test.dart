import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/router.dart';
import 'package:tasker_frontend/core/utils/kenya_time.dart';

import 'support/fake_server.dart';

/// Confirming, problems, the private safety report, payouts and earnings (DONE-01 to DONE-03, DISP-01, PROV-03, ACC-03).
void main() {
  final soon = DateTime.now().toUtc().add(const Duration(hours: 30));
  final at = soon.toIso8601String();
  final when = kenyaSoon(soon);
  const amina = {'name': 'Amina Yusuf', 'phoneNumber': '+254711000001', 'estate': 'Olekasasi', 'landmark': 'Blue gate'};
  const mary = {'name': 'Mary Wanjiku', 'phoneNumber': '+254711000002', 'estate': 'Olekasasi', 'landmark': 'Blue gate'};

  Map<String, dynamic> problem(String? kind, {String? reason, List mine = const [], List theirs = const [], Map? decision}) =>
      {'kind': kind, 'reason': reason, 'evidenceUntil': at, 'decideBy': at, 'mine': mine, 'theirs': theirs, 'decision': decision};
  Map<String, dynamic> job(String status, {bool provider = false, List<String> steps = const [], Map? payday, Map? problem}) => {
        ...testJob, 'status': status, 'priceKes': 2500, 'provider': {'name': 'Mary Wanjiku'}, 'steps': steps, 'canSayUnsafe': !provider, 'problem': problem,
        if (provider) ...{'client': null, 'youGetKes': 2250},
        'work': {
          'startedAt': '2027-01-06T07:04:00Z', 'visitOnly': false,
          'finish': {'finishedAt': '2027-01-06T10:02:00Z', 'minutesLeft': 0, 'early': false, 'photoId': null},
          'payday': status == 'AWAITING_CONFIRMATION' ? {'confirmBy': at, 'underReview': false, 'newProvider': false, 'willBeChecked': false, ...?payday} : null,
        },
      };
  Map<String, dynamic> earnings(String state, {int gets = 2250, int refund = 0, bool checked = false}) => {
        'sentThisMonthKes': 2250, 'sentThisMonthJobs': 1, 'payoutNumber': '0744 ••• 444', 'payoutsFrom': null, 'newNumberHours': 24, 'numberIsChecked': checked,
        'jobs': [
          {'jobId': 'j1', 'service': 'House cleaning', 'size': '1 bedroom', 'hours': null, 'startsAt': at, 'paidKes': 2500, 'refundKes': refund, 'commissionKes': 2500 - refund - gets,
            'youGetKes': gets, 'state': state, 'until': at, 'receipt': state == 'SENT' ? 'SAMPLE001' : null, 'newProvider': state == 'UNDER_REVIEW'}
        ],
      };
  const check = ['CONFIRM', 'REPORT_PROBLEM'];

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

  Finder line(String text) => find.textContaining(text, findRichText: true);
  FakeServer client(Map<String, dynamic> job) => FakeServer()..contact = mary..job = job;
  FakeServer provider(Map<String, dynamic> job, [Map<String, dynamic>? money]) =>
      FakeServer()..role = 'PROVIDER'..contact = amina..job = job..pages['me/earnings'] = money ?? earnings('WAITING_FOR_CLIENT');

  group('the client', () {
    testWidgets('checks the work and pays', (tester) async {
      final server = client(job('AWAITING_CONFIRMATION', steps: check));
      await open(tester, server);
      expect(find.text('Mary is finished'), findsOneWidget);
      expect(find.text('Is everything done?'), findsOneWidget);
      expect(line('Pays automatically $when'), findsOneWidget);
      await tap(tester, 'Yes, pay KES 2,500');
      expect(server.to('jobs/j1/confirm'), hasLength(1));
    });

    testWidgets('is not promised an automatic payment when we look first', (tester) async {
      await open(tester, client(job('AWAITING_CONFIRMATION', steps: check, payday: {'willBeChecked': true})));
      expect(line('automatically'), findsNothing);
      expect(line('Please answer by $when'), findsOneWidget);
    });

    testWidgets('sees everything else behind See details', (tester) async {
      await open(tester, client(job('AWAITING_CONFIRMATION', steps: check)));
      expect(find.text('Call Mary'), findsNothing);
      await tap(tester, 'See details');
      expect(find.text('10:04 to 13:02'), findsOneWidget);
      expect(find.text('Call Mary'), findsOneWidget);
      expect(find.text('Call Zeidi'), findsOneWidget);
    });

    testWidgets('reports a problem with words and photos, and knows who sees them', (tester) async {
      final server = client(job('AWAITING_CONFIRMATION', steps: check));
      await open(tester, server);
      await tap(tester, 'There is a problem');
      for (final choice in ['Not finished', 'Something is broken', 'Asked me for cash', 'I felt unsafe', 'Something else']) {
        expect(find.text(choice), findsOneWidget);
      }
      await tap(tester, 'Not finished');
      expect(line('Mary sees your words and photos.'), findsOneWidget);
      expect(line('on hold'), findsNothing, reason: 'only after sending');
      await tester.enterText(field('What is missing? (optional)'), 'The kitchen');
      await tap(tester, 'Add a photo');
      if (find.text('Choose a photo').evaluate().isNotEmpty) await tap(tester, 'Choose a photo');
      server.after['problem'] = job('DISPUTED', problem: problem('NOT_FINISHED', reason: 'The kitchen'));
      await tap(tester, 'Send');
      expect(server.to('jobs/j1/problem').single.data, {'kind': 'NOT_FINISHED', 'reason': 'The kitchen'});
      expect((server.to('jobs/j1/evidence').single.data as FormData).files, hasLength(1));
      expect(find.text('The payment is on hold'), findsOneWidget);
      expect(line('Answer from Zeidi by $when'), findsOneWidget);
    });

    testWidgets('needs words only for something else', (tester) async {
      final server = client(job('AWAITING_CONFIRMATION', steps: check));
      await open(tester, server, page: '/jobs/j1/tell?kind=OTHER');
      await tap(tester, 'Send');
      expect(server.to('jobs/j1/problem'), isEmpty);
    });

    testWidgets('a broken thing needs no words', (tester) async {
      final server = client(job('AWAITING_CONFIRMATION', steps: check));
      await open(tester, server, page: '/jobs/j1/tell?kind=BROKEN');
      await tap(tester, 'Send');
      expect(server.to('jobs/j1/problem').single.data, {'kind': 'BROKEN'});
    });

    testWidgets('felt unsafe: 999 and 112 first, no typing needed, and only our team knows', (tester) async {
      final server = client(job('AWAITING_CONFIRMATION', steps: check));
      await open(tester, server);
      await tap(tester, 'There is a problem');
      await tap(tester, 'I felt unsafe');
      expect(line('999'), findsOneWidget);
      expect(line('112'), findsOneWidget);
      expect(find.text('Only our team sees this.'), findsOneWidget);
      expect(line('Mary is never told.'), findsOneWidget);
      server.after['problem'] = job('AWAITING_CONFIRMATION', problem: problem('UNSAFE'));
      await tap(tester, 'Tell our team');
      expect(server.to('jobs/j1/problem').single.data, {'kind': 'UNSAFE'});
      expect(find.text('We’ll call you'), findsOneWidget);
      expect(find.text('KES 2,500 is on hold'), findsOneWidget);
      expect(find.text('Yes, pay KES 2,500'), findsNothing);
    });

    testWidgets('can still say it long after the job', (tester) async {
      await open(tester, client(job('COMPLETED')));
      await tap(tester, 'There is a problem');
      expect(find.text('I felt unsafe'), findsOneWidget);
      expect(find.text('Not finished'), findsNothing);
      expect(find.text('Something else? Call Zeidi'), findsOneWidget);
    });

    testWidgets('reads the decision and its reason', (tester) async {
      final server = client(job('COMPLETED', problem: problem('NOT_FINISHED', decision: {'refundKes': 1000, 'reason': 'One room was not done.'})))
        ..refunds = [{'state': 'SENT', 'amountKes': 1000, 'phoneNumber': '+254711000001', 'receipt': null}];
      await open(tester, server);
      expect(find.text('KES 1,000 is coming back'), findsOneWidget);
      expect(find.text('To 0711 ••• 001'), findsOneWidget);
      expect(line('“One room was not done.”'), findsOneWidget);
    });
  });

  group('the provider', () {
    testWidgets('sees the amount and the day', (tester) async {
      await open(tester, provider(job('AWAITING_CONFIRMATION', provider: true)));
      expect(find.text('Job done'), findsOneWidget);
      expect(find.text('KES 2,250'), findsOneWidget);
      expect(line('Paid by $when'), findsOneWidget);
      await tap(tester, 'See details');
      expect(find.text('Amina paid'), findsOneWidget);
      expect(find.text('KES 250'), findsOneWidget);
      expect(find.text('There is a problem'), findsOneWidget);
    });

    for (final (isNew, words) in [(true, 'We check your first 3 payments. After that, it’s faster.'), (false, 'We’re checking this job. We’ll call if we need anything.')]) {
      testWidgets('a payment check, ${isNew ? 'new' : 'any other reason'}: never the real reason', (tester) async {
        await open(tester, provider(job('AWAITING_CONFIRMATION', provider: true, payday: {'underReview': true, 'decideBy': at, 'newProvider': isNew})));
        expect(find.text('Payment check'), findsOneWidget);
        expect(line('Answer by $when'), findsOneWidget);
        await tap(tester, 'Why?');
        expect(find.text(words), findsOneWidget);
      });
    }

    testWidgets('sees what the client says, and replies only to our team', (tester) async {
      final server = provider(job('DISPUTED', provider: true, problem: problem('NOT_FINISHED', reason: 'The kitchen was not cleaned.', theirs: [{'text': null, 'photoId': 'e1'}])));
      await open(tester, server);
      expect(find.text('Amina says: not finished'), findsOneWidget);
      expect(find.text('“The kitchen was not cleaned.”'), findsOneWidget);
      expect(server.to('jobs/j1/photos/e1'), hasLength(1));
      expect(line('Reply by $when'), findsOneWidget);
      await tap(tester, 'Reply');
      expect(line('Only our team sees this.'), findsOneWidget);
      await tester.enterText(field('Your side'), 'There was no water');
      await wait(tester, steps: 2);
      await tap(tester, 'Send');
      expect(Map.fromEntries((server.to('jobs/j1/evidence').single.data as FormData).fields), {'text': 'There was no water'});
    });

    testWidgets('reads the decision', (tester) async {
      await open(tester, provider(job('COMPLETED', provider: true, problem: problem('NOT_FINISHED', decision: {'refundKes': 1000, 'reason': 'One room was not done.'})),
          earnings('ON_ITS_WAY', gets: 1350, refund: 1000)));
      expect(find.text('KES 1,350 is on its way'), findsOneWidget);
      expect(find.text('To 0744 ••• 444'), findsOneWidget);
      expect(find.text('Not right? Call Zeidi'), findsOneWidget);
    });

    testWidgets('sees every amount in the earnings', (tester) async {
      savedLogin(role: 'PROVIDER');
      await openApp(tester, provider(job('COMPLETED', provider: true), earnings('SENT')));
      await tap(tester, 'Earnings');
      expect(find.text('KES 2,250'), findsNWidgets(2));
      expect(find.text('Paid KES 2,500, Zeidi keeps KES 250'), findsOneWidget);
      expect(find.text('M-Pesa SAMPLE001'), findsOneWidget);
    });

    testWidgets('changes the payout number with a code to the old one', (tester) async {
      final server = provider(job('COMPLETED', provider: true));
      await open(tester, server, page: '/payout-number');
      await tester.enterText(field('M-Pesa number'), '0712345678');
      await tester.enterText(field('Password'), 'a long password');
      expect(line('Payments pause until'), findsOneWidget);
      await tap(tester, 'Send code to 0744 ••• 444');
      await tester.enterText(field('Code'), '123456');
      await tap(tester, 'Use the new number');
      expect(server.to('me/payout-number').last.data, {'phoneNumber': '0712345678', 'password': 'a long password', 'code': '123456'});
    });

    testWidgets('lost the old number: ID and face, and photos leave only with the code', (tester) async {
      final server = provider(job('COMPLETED', provider: true));
      await open(tester, server, page: '/payout-number/lost');
      await tester.enterText(field('New M-Pesa number'), '0712345678');
      await tester.enterText(field('Password'), 'a long password');
      for (final photo in ['Front of your ID', 'A photo of your face']) {
        await tap(tester, photo);
        if (find.text('Choose a photo').evaluate().isNotEmpty) await tap(tester, 'Choose a photo');
      }
      await tap(tester, 'Send code to the new number');
      expect((server.to('me/payout-number/lost').single.data as FormData).files, isEmpty);
      await tester.enterText(field('Code'), '123456');
      await tap(tester, 'Send to our team');
      expect((server.to('me/payout-number/lost').last.data as FormData).files, hasLength(2));
    });
  });

  for (final (name, role, page, data) in [
    ('check', 'CLIENT', '/jobs/j1', job('AWAITING_CONFIRMATION', steps: check)),
    ('unsafe', 'CLIENT', '/jobs/j1/tell?kind=UNSAFE', job('AWAITING_CONFIRMATION', steps: check)),
    ('what', 'CLIENT', '/jobs/j1/problem', job('AWAITING_CONFIRMATION', steps: check)),
    ('unsafe sent', 'CLIENT', '/jobs/j1', job('AWAITING_CONFIRMATION', problem: problem('UNSAFE'))),
    ('answer', 'PROVIDER', '/jobs/j1', job('DISPUTED', provider: true, problem: problem('BROKEN', reason: 'The mirror'))),
    ('details', 'PROVIDER', '/jobs/j1/details', job('AWAITING_CONFIRMATION', provider: true)),
  ]) {
    testWidgets('$name fits a small phone with large letters', (tester) async {
      tester.platformDispatcher.textScaleFactorTestValue = 1.6;
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      final server = role == 'CLIENT' ? client(data) : provider(data);
      await open(tester, server, page: page, size: const Size(320, 640));
      expect(tester.takeException(), isNull);
      expect(find.byType(FilledButton).evaluate().isNotEmpty || name == 'what', isTrue);
    });
  }
}
