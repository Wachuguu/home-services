import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/router.dart';

import 'support/fake_server.dart';

/// The admin's list and decisions (ADM-01, ADM-05, DONE-03, DISP-01).
void main() {
  String at(int hours) => DateTime.now().toUtc().add(Duration(hours: hours)).toIso8601String();
  Map<String, dynamic> detail(String kind, {Map<String, dynamic> more = const {}}) => {
        'id': 'k1', 'jobId': 'j1', 'kind': kind, 'status': 'OPEN', 'service': 'House cleaning', 'size': '1 bedroom', 'client': 'Amina Yusuf', 'provider': 'Mary Wanjiku',
        'amountKes': null, 'awardKes': null, 'reasons': null, 'problem': null, 'note': null, 'openedAt': at(-2), 'readyAt': at(-1), 'decideBy': at(5), 'askedBoth': false,
        'contactAttempts': 0, 'neededAttempts': 2, 'heldKes': 2500, 'commissionPercent': 10, 'feeWithout': 0, 'frozen': false, 'evidence': [], 'contacts': [], 'clientsAnswer': null,
        'callTappedAt': null, 'arrivedAt': null, 'leftAt': null, 'waitedMinutes': null, 'locationChecks': [], ...more,
      };
  const contact = {'name': 'Amina Yusuf', 'phoneNumber': '+254711000001', 'estate': 'x', 'landmark': 'y', 'provider': {'name': 'Mary Wanjiku', 'phoneNumber': '+254711000002'}};

  Future<FakeServer> open(WidgetTester tester, String page, Map<String, Object> pages) async {
    savedLogin(role: 'ADMIN');
    final server = FakeServer()..role = 'ADMIN'..contact = contact..pages = pages;
    final app = await openApp(tester, server, size: const Size(540, 1500));
    if (page != '/admin') app.read(routerProvider).push(page);
    await wait(tester);
    return server;
  }

  Future<void> tap(WidgetTester tester, String text) async {
    await tester.ensureVisible(find.text(text).last);
    await wait(tester, steps: 2);
    await tester.tap(find.text(text).last);
    await wait(tester);
  }

  bool canTap(WidgetTester tester, String text) =>
      tester.widget<ButtonStyleButton>(find.ancestor(of: find.text(text), matching: find.bySubtype<ButtonStyleButton>())).enabled;

  testWidgets('the list has groups and leads to each case', (tester) async {
    await open(tester, '/admin', {
      'admin/queue': [
        {'kind': 'SAFETY', 'group': 'PEOPLE', 'id': 'k1', 'jobId': 'j1', 'service': 'House cleaning', 'name': 'Mary Wanjiku', 'dueAt': at(1)},
        {'kind': 'PAYOUT', 'group': 'MONEY', 'id': 'o1', 'jobId': 'j1', 'service': 'House cleaning', 'name': 'Mary Wanjiku', 'amountKes': 2250, 'reasons': 'FAILED', 'dueAt': at(-1)},
      ],
      'admin/cases/k1': detail('SAFETY'),
    });
    expect(find.text('All 2'), findsOneWidget);
    expect(find.text('Payout failed, KES 2,250'), findsOneWidget);
    expect(find.text('Late'), findsOneWidget);
    await tap(tester, 'People 1');
    expect(find.text('Payout failed, KES 2,250'), findsNothing);
    await tap(tester, 'Safety report');
    expect(find.textContaining('Mary must not know', findRichText: true), findsOneWidget);
  });

  testWidgets('a held payout opens after two tries', (tester) async {
    final server = await open(tester, '/admin/cases/k1', {'admin/cases/k1': detail('HELD_PAYOUT', more: {'reasons': 'NEW_PROVIDER,LOCATION'})});
    expect(canTap(tester, 'Pay Mary KES 2,250'), isFalse);
    server.pages['admin/cases/k1'] = detail('HELD_PAYOUT', more: {'contacts': [{'reached': false, 'note': 'x', 'at': at(-1)}, {'reached': false, 'note': 'x', 'at': at(-1)}]});
    await tap(tester, 'No answer');
    expect(server.to('admin/cases/k1/contact-attempts').single.data['reached'], false);
    await tap(tester, 'Pay Mary KES 2,250');
    expect(server.to('admin/cases/k1/decide').single.data['refundKes'], 0);
  });

  testWidgets('client not there: waiting time shown, nothing chosen', (tester) async {
    final server = await open(tester, '/admin/cases/k1', {
      'admin/cases/k1': detail('CLIENT_ABSENT', more: {'awardKes': 300, 'arrivedAt': '2027-01-06T07:02:00Z', 'leftAt': '2027-01-06T07:19:00Z', 'waitedMinutes': 17, 'clientsAnswer': 'I was at the shop.'}),
    });
    expect(find.text('17 min'), findsOneWidget);
    expect(canTap(tester, 'Choose first'), isFalse);
    await tap(tester, 'Pay the trip');
    expect(find.text('Mary KES 300, Amina KES 2,200'), findsOneWidget);
    expect(canTap(tester, 'Decide'), isFalse, reason: 'a reason is needed');
    await tester.enterText(field('Reason, sent to both sides'), 'Mary waited');
    await wait(tester, steps: 2);
    await tap(tester, 'Decide');
    expect(server.to('admin/cases/k1/decide').single.data, {'outcome': 'AWARD', 'reason': 'Mary waited'});
  });

  testWidgets('a problem: the parts are shown while typing', (tester) async {
    final server = await open(tester, '/admin/cases/k1', {'admin/cases/k1': detail('DISPUTE', more: {'problem': 'NOT_FINISHED', 'askedBoth': true})});
    expect(find.text('Work not finished'), findsOneWidget);
    await tester.enterText(field('Refund to the client, KES'), '2,501');
    await wait(tester, steps: 2);
    await tester.enterText(field('Reason, sent to both sides'), 'One room');
    await wait(tester, steps: 2);
    expect(canTap(tester, 'Write the refund first'), isFalse);
    await tester.enterText(field('Refund to the client, KES'), '1,000');
    await wait(tester, steps: 2);
    await tap(tester, 'Refund KES 1,000, pay KES 1,350');
    expect(server.to('admin/cases/k1/decide').single.data, {'outcome': 'SETTLE', 'refundKes': 1000, 'reason': 'One room'});
  });

  testWidgets('before the time to answer is over nobody can decide', (tester) async {
    await open(tester, '/admin/cases/k1', {'admin/cases/k1': detail('DISPUTE', more: {'readyAt': at(3)})});
    await tester.enterText(field('Refund to the client, KES'), '0');
    await wait(tester, steps: 2);
    await tester.enterText(field('Reason, sent to both sides'), 'x');
    await wait(tester, steps: 2);
    expect(canTap(tester, 'Refund KES 0, pay KES 2,250'), isFalse);
  });

  Map<String, dynamic> payout(Map<String, dynamic> advice) => {
        'id': 'o1', 'jobId': 'j1', 'provider': 'Mary Atieno', 'phoneNumber': '+254744444444', 'amountKes': 2250, 'status': 'FAILED', 'createdAt': at(-3), 'advice': advice,
      };

  testWidgets('M-Pesa refused our password: Send again only after it is repaired', (tester) async {
    final server = await open(tester, '/admin/money/payouts/o1', {
      'admin/payouts': [payout({'meaning': 'M-Pesa refused our password', 'whatToDo': 'Correct it.', 'again': 'AFTER_FIX', 'canSendNow': false})]
    });
    expect(canTap(tester, 'Send again'), isFalse);
    await tap(tester, 'It is repaired');
    await tap(tester, 'Send again');
    expect(server.to('admin/payouts/o1/retry').single.data['fixed'], true);
  });

  testWidgets('no Send again when it cannot work', (tester) async {
    await open(tester, '/admin/money/payouts/o1', {'admin/payouts': [payout({'meaning': 'Wrong number', 'whatToDo': 'Another number first.', 'again': 'NEW_NUMBER', 'canSendNow': false})]});
    expect(find.text('Send again'), findsNothing);
  });

  for (final (by, mine) in [('u2', false), ('u1', true)]) {
    testWidgets(mine ? 'the admin who asked cannot agree' : 'a second admin sees who asked', (tester) async {
      final server = await open(tester, '/admin/approvals/a1', {
        'admin/approvals': [
          {'id': 'a1', 'jobId': 'j1', 'caseId': 'k1', 'outcome': 'SETTLE', 'refundKes': 3400, 'largestKes': 3400, 'reason': 'Two rooms', 'askedBy': by, 'askedByName': 'Grace Njeri', 'askedAt': at(-1), 'runsAt': null}
        ],
        'admin/jobs/j1': {'job': {'client': {'name': 'Amina Yusuf'}, 'provider': {'name': 'Mary Wanjiku'}}},
      });
      expect(find.text('Grace Njeri'), findsOneWidget);
      expect(find.textContaining('back to Amina', findRichText: true), findsOneWidget);
      if (mine) {
        expect(find.text('Agree'), findsNothing);
        expect(find.text('Take it back'), findsOneWidget);
      } else {
        await tap(tester, 'Agree');
        expect(server.to('admin/approvals/a1/approve'), hasLength(1));
      }
    });
  }

  testWidgets('a lost number: the photos must be opened first', (tester) async {
    final server = await open(tester, '/admin/payout-numbers/n1', {
      'admin/payout-numbers/n1': {'id': 'n1', 'provider': 'Mary Atieno', 'accountPhone': '+254711000005', 'oldNumber': '+254711000005', 'newNumber': '+254712345678', 'status': 'PENDING', 'askedAt': at(-1)}
    });
    await tap(tester, 'ID, face and name match');
    expect(canTap(tester, 'Use the new number'), isFalse);
    await tap(tester, 'Open the ID and the face photo');
    await tap(tester, 'ID, face and name match');
    await tap(tester, 'Use the new number');
    expect(server.to('admin/payout-numbers/n1/approve').single.data['idChecked'], true);
  });
}
