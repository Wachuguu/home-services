import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:tasker_frontend/app/router.dart';
import 'package:tasker_frontend/core/utils/kenya_time.dart';

import 'support/fake_server.dart';

/// From the start code to "Finished": prices, changes, the return visit and finishing (FIXED-01, HOUR-01, HOUR-02, QUOTE-01 to QUOTE-04).
void main() {
  String at(int minutes) => DateTime.now().toUtc().add(Duration(minutes: minutes)).toIso8601String();
  const wanjiru = {'name': 'Wanjiru Kamau', 'phoneNumber': '+254711000001', 'estate': 'Olekasasi', 'landmark': 'Blue gate'};
  const mary = {'name': 'Mary Wanjiku', 'phoneNumber': '+254711000002', 'estate': 'Olekasasi', 'landmark': 'Blue gate'};
  const start = '2027-01-06T07:04:00Z';

  Map<String, dynamic> change(String kind, int due, {bool mine = false, String status = 'OPEN', int after = 4000, String? size, int? hours, int? labour, String? reason}) => {
        'id': 'x1', 'kind': kind, 'sentByMe': mine, 'size': size, 'hours': hours, 'labourKes': labour, 'dueKes': due, 'priceAfterKes': after,
        'youGetAfterKes': mine ? after * 9 ~/ 10 : null, 'reason': reason, 'photoId': kind == 'SIZE' ? 'p1' : null, 'status': status,
        'answerBy': '2027-01-06T08:20:00Z', 'revised': false,
      };
  Map<String, dynamic> job(String type, String status, {bool provider = false, List<String> steps = const [], int price = 2500, Map<String, dynamic>? change,
          Map<String, dynamic> work = const {}, String? setOff = start}) =>
      {
        ...testJob, 'pricingType': type, 'status': status, 'priceKes': price, 'provider': {'name': 'Mary Wanjiku'}, 'steps': steps,
        if (type != 'FIXED') 'size': null,
        if (type == 'HOURLY') 'hours': 4,
        'visit': {'setOffFrom': start, 'noShowFrom': start, 'setOffAt': setOff, 'arrivedAt': status == 'RETURN_DUE' ? null : start, 'codeLocked': false, 'needsPhoto': false, 'absence': null},
        'work': {
          'startedAt': start, 'visitOnly': false, 'change': change,
          if (provider)
            'limits': {'commissionPercent': 10, 'sizeUntil': type == 'FIXED' ? at(10) : null, 'mostLabourKes': status == 'INSPECTING' ? 20000 : 1500, 'mostHours': 4,
              'returnUntil': at(3 * 24 * 60), 'answerMinutes': status == 'INSPECTING' ? 60 : 30},
          ...work,
        },
        if (provider) ...{'client': null, 'youGetKes': type == 'QUOTE' ? null : price * 9 ~/ 10},
      };

  Future<void> open(WidgetTester tester, FakeServer server, {String page = '/jobs/j1', Size size = const Size(540, 1400)}) async {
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

  FakeServer provider(Map<String, dynamic> job) => FakeServer()..role = 'PROVIDER'..contact = wanjiru..job = job;
  FakeServer client(Map<String, dynamic> job) => FakeServer()..contact = mary..job = job;
  Map<String, String> form(FakeServer server, String step) => Map.fromEntries((server.to('jobs/j1/$step').last.data as FormData).fields);
  int files(FakeServer server, String step) => (server.to('jobs/j1/$step').last.data as FormData).files.length;

  group('the price after looking', () {
    const steps = ['SEND_QUOTE', 'LEAVE_WITHOUT_QUOTE'];

    testWidgets('the provider sees what the client pays and what they get', (tester) async {
      final server = provider(job('QUOTE', 'INSPECTING', provider: true, price: 500, steps: steps));
      server.after['quote'] = job('QUOTE', 'INSPECTING', provider: true, price: 500, steps: steps, change: change('LABOUR', 2500, mine: true, after: 3000, labour: 3000));
      await open(tester, server);
      await tap(tester, 'Write the price');
      await tester.enterText(field('Your price for the labour'), '400');
      await wait(tester, steps: 2);
      expect(find.text('KES 2,700'), findsNothing);
      await tester.enterText(field('Your price for the labour'), '3,000');
      await tester.enterText(field('What will you do?'), 'New valve');
      await wait(tester, steps: 2);
      expect(find.text('KES 2,500'), findsOneWidget);
      expect(find.text('KES 2,700'), findsOneWidget);
      await tap(tester, 'Send KES 3,000 to Wanjiru');
      expect(server.to('jobs/j1/quote').single.data, {'labour': 3000, 'note': 'New valve'});
      expect(find.text('Price sent'), findsNWidgets(2), reason: 'the title and the step');
      expect(find.textContaining('Please do not start yet'), findsOneWidget);
      expect(find.text('Change my price (once)'), findsOneWidget);
    });

    testWidgets('a price outside the limits is not sent', (tester) async {
      final server = provider(job('QUOTE', 'INSPECTING', provider: true, price: 500, steps: steps));
      await open(tester, server, page: '/jobs/j1/price');
      await tester.enterText(field('Your price for the labour'), '20001');
      await wait(tester, steps: 2);
      await tap(tester, 'Send the price to Wanjiru');
      expect(server.to('jobs/j1/quote'), isEmpty);
      expect(find.text('Write a price from KES 500 to KES 20,000.'), findsOneWidget);
    });

    testWidgets('leaving without a price needs a reason', (tester) async {
      final server = provider(job('QUOTE', 'INSPECTING', provider: true, price: 500, steps: steps));
      await open(tester, server, page: '/jobs/j1/price');
      await tap(tester, 'I cannot give a price');
      await tester.enterText(field('Why not?'), 'The room is locked');
      await wait(tester, steps: 2);
      await tap(tester, 'Leave without a price');
      expect(server.to('jobs/j1/leave-without-quote').single.data, {'text': 'The room is locked'});
    });

    testWidgets('the client accepts, and then pays only the rest', (tester) async {
      final server = client(job('QUOTE', 'INSPECTING', price: 500, steps: ['DECLINE_QUOTE'], change: change('LABOUR', 2500, after: 3000, labour: 3000, reason: 'New valve')));
      server.after['changes/x1/approve'] =
          job('QUOTE', 'INSPECTING', price: 500, steps: ['PAY', 'DECLINE_QUOTE'], change: change('LABOUR', 2500, after: 3000, labour: 3000, status: 'APPROVED'));
      await open(tester, server);
      expect(find.text('Mary’s price'), findsOneWidget);
      expect(find.text('− KES 500'), findsOneWidget);
      await tap(tester, 'Accept and pay KES 2,500');
      expect(server.to('jobs/j1/changes/x1/approve'), hasLength(1));
      expect(field('M-Pesa number'), findsOneWidget);
      expect(find.text('Mary said yes'), findsNothing);
      expect(find.text('Pay KES 2,500'), findsOneWidget);
    });

    testWidgets('saying no needs a reason, and nothing is ticked for the client', (tester) async {
      final server = client(job('QUOTE', 'INSPECTING', price: 500, steps: ['DECLINE_QUOTE'], change: change('LABOUR', 2500, after: 3000, labour: 3000)));
      await open(tester, server);
      await tap(tester, 'Say no');
      expect(find.textContaining('Mary keeps the KES 500 call-out fee'), findsOneWidget);
      expect(canTap(tester, 'Say no and end the visit'), isFalse);
      await tap(tester, 'Too expensive');
      await tap(tester, 'Say no and end the visit');
      expect(server.to('jobs/j1/changes/x1/decline').single.data, {'reason': 'TOO_EXPENSIVE', 'visitConfirmed': false});
    });
  });

  group('size is different', () {
    final prices = [
      for (final (id, name, kes) in [(6, 'Bedsitter', 1500), (7, '1 bedroom', 2500), (8, '2 bedrooms', 4000), (9, '3 bedrooms', null)])
        {'serviceId': 1, 'service': 'House cleaning', 'pricingType': 'FIXED', 'sizeId': id, 'size': name, 'minKes': 1000, 'maxKes': 9000, 'priceKes': kes},
      {'serviceId': 2, 'service': 'Laundry', 'pricingType': 'FIXED', 'sizeId': 20, 'size': 'One basket', 'minKes': 100, 'maxKes': 900, 'priceKes': 700},
    ];

    testWidgets('a bigger one needs a photo', (tester) async {
      final server = provider(job('FIXED', 'IN_PROGRESS', provider: true, steps: ['SEND_CHANGE', 'FINISH']))..prices = prices;
      await open(tester, server);
      await tap(tester, 'Size is different');
      expect(find.text('3 bedrooms'), findsNothing, reason: 'no price for it');
      expect(find.text('One basket'), findsNothing);
      await tap(tester, '2 bedrooms');
      expect(find.text('Wanjiru pays KES 1,500 more'), findsOneWidget);
      expect(find.text('KES 3,600'), findsOneWidget);
      expect(canTap(tester, 'Ask Wanjiru'), isFalse);
      await tap(tester, 'Photo that shows the size');
      if (find.text('Choose a photo').evaluate().isNotEmpty) await tap(tester, 'Choose a photo');
      await tap(tester, 'Ask Wanjiru');
      expect(form(server, 'changes'), {'type': 'SIZE', 'sizeId': '8'});
      expect(files(server, 'changes'), 1);
    });

    testWidgets('a smaller one needs none', (tester) async {
      final server = provider(job('FIXED', 'IN_PROGRESS', provider: true, steps: ['SEND_CHANGE', 'FINISH']))..prices = prices;
      await open(tester, server, page: '/jobs/j1/size');
      await tap(tester, 'Bedsitter');
      await tap(tester, 'Ask Wanjiru');
      expect(form(server, 'changes'), {'type': 'SIZE', 'sizeId': '6'});
      expect(files(server, 'changes'), 0);
    });

    testWidgets('the client has three choices, each with its amount', (tester) async {
      final server = client(job('FIXED', 'IN_PROGRESS', steps: ['ANSWER_CHANGE', 'CANCEL'], change: change('SIZE', 1500, size: '2 bedrooms')))
        ..cancelCost = {'refundKes': 2200, 'feeKes': 300, 'adminDecides': false};
      await open(tester, server);
      expect(find.text('Is it 2 bedrooms?'), findsOneWidget);
      expect(find.text('Agree and pay KES 1,500'), findsOneWidget);
      expect(find.text('Cancel, KES 2,200 back'), findsOneWidget);
      server.after['changes/x1/decline'] = job('FIXED', 'IN_PROGRESS');
      await tap(tester, 'Keep 1 bedroom');
      expect(server.to('jobs/j1/changes/x1/decline'), hasLength(1));
      expect(find.text('Mary is working'), findsOneWidget);
    });

    testWidgets('a refund is said before agreeing', (tester) async {
      final server = client(job('FIXED', 'IN_PROGRESS', steps: ['ANSWER_CHANGE'], change: change('SIZE', -1000, size: 'Bedsitter', after: 1500)));
      server.after['changes/x1/approve'] = job('FIXED', 'IN_PROGRESS', price: 1500);
      await open(tester, server);
      await tap(tester, 'Agree, KES 1,000 back');
      expect(server.to('jobs/j1/changes/x1/approve'), hasLength(1));
      expect(field('M-Pesa number'), findsNothing);
      expect(find.text('Mary is working'), findsOneWidget);
    });
  });

  group('hourly work', () {
    testWidgets('the provider asks for time, and sees until when', (tester) async {
      final server = provider(job('HOURLY', 'IN_PROGRESS', provider: true, price: 1600, steps: ['SEND_CHANGE', 'FINISH'], work: {'paidUntil': at(45)}));
      await open(tester, server);
      expect(find.text('45 minutes left'), findsOneWidget);
      await tap(tester, 'Ask for more time');
      expect(find.text('KES 400'), findsOneWidget);
      expect(find.text('KES 360 more'), findsOneWidget);
      await tap(tester, '2 hours');
      expect(find.text('KES 800'), findsOneWidget);
      server.after['changes'] =
          job('HOURLY', 'IN_PROGRESS', provider: true, price: 1600, steps: ['FINISH'], work: {'paidUntil': at(45)}, change: change('HOURS', 800, mine: true, hours: 2));
      await tap(tester, 'Ask for 2 hours');
      expect(form(server, 'changes'), {'type': 'HOURS', 'hours': '2'});
      expect(find.text('Waiting for Wanjiru'), findsOneWidget);
      await tap(tester, 'Take it back');
      expect(server.to('jobs/j1/changes/x1/withdraw'), hasLength(1));
    });

    testWidgets('the client sees the same clock and can say no', (tester) async {
      final server = client(job('HOURLY', 'IN_PROGRESS', price: 1600, steps: ['ANSWER_CHANGE'], work: {'paidUntil': at(45)}, change: change('HOURS', 400, hours: 1)));
      await open(tester, server);
      expect(find.text('45 minutes left'), findsOneWidget);
      expect(find.text('Mary asks for 1 more hour'), findsOneWidget);
      expect(find.text('Agree and pay KES 400'), findsOneWidget);
      await tap(tester, 'No, stop at ${kenyaHour(DateTime.parse(at(45)))}');
      expect(server.to('jobs/j1/changes/x1/decline'), hasLength(1));
    });

    testWidgets('finished early: more work, or leave it', (tester) async {
      final finish = {'finishedAt': at(0), 'minutesLeft': 60, 'early': true, 'moreWorkUntil': at(10), 'photoId': 'p1'};
      final server = client(job('HOURLY', 'AWAITING_CONFIRMATION', price: 1600, steps: ['MORE_WORK', 'CONFIRM', 'REPORT_PROBLEM'], work: {'paidUntil': at(60), 'finish': finish}));
      await open(tester, server);
      expect(find.text('Mary is finished'), findsOneWidget);
      expect(find.text('1 hour left'), findsOneWidget);
      expect(find.textContaining('Unused time is not paid back'), findsOneWidget);
      expect(find.text('All good, pay KES 1,600'), findsOneWidget);
      expect(find.text('There is a problem'), findsOneWidget);
      await tap(tester, 'Ask for more work');
      expect(server.to('jobs/j1/more-work'), hasLength(1));
    });

    testWidgets('an odd request can be reported', (tester) async {
      final server = provider(job('HOURLY', 'IN_PROGRESS', provider: true, price: 1600, steps: ['SEND_CHANGE', 'FINISH', 'REPORT_REQUEST'], work: {'paidUntil': at(45)}));
      await open(tester, server);
      expect(find.text('Wanjiru has more work'), findsOneWidget);
      await tap(tester, 'Report this request');
      await tester.enterText(field('What did Wanjiru ask for?'), 'Wash the car');
      await wait(tester, steps: 2);
      await tap(tester, 'Send to our team');
      expect(server.to('jobs/j1/report-request').single.data, {'text': 'Wash the car'});
    });
  });

  testWidgets('finishing works without a photo', (tester) async {
    final server = provider(job('FIXED', 'IN_PROGRESS', provider: true, steps: ['FINISH']));
    await open(tester, server);
    await tap(tester, 'I’m finished');
    expect(server.to('jobs/j1/finish').single.data, isNull);
  });

  testWidgets('a photo can go along with finishing', (tester) async {
    final server = provider(job('FIXED', 'IN_PROGRESS', provider: true, steps: ['FINISH']));
    await open(tester, server);
    await tap(tester, 'Photo of the work (optional)');
    if (find.text('Choose a photo').evaluate().isNotEmpty) await tap(tester, 'Choose a photo');
    server.after['finish'] = job('FIXED', 'AWAITING_CONFIRMATION', provider: true);
    await tap(tester, 'I’m finished');
    expect(files(server, 'finish'), 1);
    expect(find.text('Job done'), findsOneWidget);
  });

  testWidgets('extra labour needs an amount, a reason and a photo', (tester) async {
    final server = provider(job('QUOTE', 'IN_PROGRESS', provider: true, price: 500, steps: ['SEND_CHANGE', 'FINISH'], work: {'labourKes': 3000}));
    await open(tester, server);
    await tap(tester, 'More work than expected');
    await tester.enterText(field('Extra labour'), '1000');
    await tester.enterText(field('Why?'), 'The pipe behind the wall leaks too');
    await wait(tester, steps: 2);
    expect(find.text('KES 3,600'), findsOneWidget);
    expect(canTap(tester, 'Ask for KES 1,000'), isFalse);
    await tap(tester, 'Photo that shows why');
    if (find.text('Choose a photo').evaluate().isNotEmpty) await tap(tester, 'Choose a photo');
    await tap(tester, 'Ask for KES 1,000');
    expect(form(server, 'changes'), {'type': 'EXTRA_LABOUR', 'labour': '1000', 'reason': 'The pipe behind the wall leaks too'});
  });

  group('the return visit', () {
    Map<String, dynamic> back({String? proposed, bool mine = false, bool agreed = false}) =>
        {'labourKes': 3000, 'returnVisit': {'latest': at(3 * 24 * 60), 'agreed': agreed, 'moved': false, 'proposedFor': proposed, 'proposedByMe': mine}};

    testWidgets('the provider can only choose a time that is allowed', (tester) async {
      final server = provider(job('QUOTE', 'IN_PROGRESS', provider: true, price: 500, steps: ['PROPOSE_RETURN', 'FINISH'], work: {'labourKes': 3000}));
      await open(tester, server);
      await tap(tester, 'Come back later');
      await tap(tester, kenyaTime(DateTime.now().add(const Duration(days: 1))).split(',').first);
      await tap(tester, '10:00');
      await tap(tester, find.textContaining('Ask Wanjiru for').evaluate().map((e) => (e.widget as Text).data!).single);
      final sent = DateTime.parse(server.to('jobs/j1/return-visit').single.data['time']);
      expect(kenyaHour(sent), '10:00');
      expect(sent.isAfter(DateTime.now()), isTrue);
    });

    testWidgets('the client agrees to exactly the time on the screen', (tester) async {
      final server = client(job('QUOTE', 'IN_PROGRESS', price: 500, steps: ['AGREE_RETURN'], work: back(proposed: '2027-01-07T07:00:00Z')));
      server
        ..code = '6153'
        ..after['return-visit/accept'] = job('QUOTE', 'RETURN_DUE', price: 500, steps: ['PROPOSE_RETURN', 'NO_PARTS', 'CANCEL'], work: back(agreed: true), setOff: null);
      await open(tester, server);
      expect(find.textContaining('Thu 7 Jan, 10:00'), findsWidgets);
      await tap(tester, 'Yes, that is good');
      expect(DateTime.parse(server.to('jobs/j1/return-visit/accept').single.data['time']), DateTime.parse('2027-01-07T07:00:00Z'));
      expect(find.text('Mary comes back'), findsNWidgets(2), reason: 'the title and the step');
      expect(find.text('Your new start code'), findsOneWidget);
      expect(find.text('6153'), findsOneWidget);
    });

    testWidgets('no parts: both amounts first', (tester) async {
      final server = client(job('QUOTE', 'RETURN_DUE', price: 500, steps: ['PROPOSE_RETURN', 'NO_PARTS', 'CANCEL'], work: back(agreed: true), setOff: null))
        ..cancelCost = {'refundKes': 2500, 'feeKes': 500, 'adminDecides': false};
      await open(tester, server);
      expect(find.text('Cancel this job'), findsNothing, reason: 'it would do the same');
      await tap(tester, 'I can’t get the parts');
      expect(find.textContaining('KES 2,500 for the labour'), findsOneWidget);
      expect(server.to('jobs/j1/no-parts'), isEmpty);
      await tap(tester, 'End the job');
      expect(server.to('jobs/j1/no-parts'), hasLength(1));
    });

    testWidgets('on the day it works like the first visit', (tester) async {
      final server = provider(job('QUOTE', 'RETURN_DUE', provider: true, price: 500, steps: ['SET_OFF', 'ARRIVE'], work: back(agreed: true), setOff: null));
      server.after['set-off'] = server.job!;
      await open(tester, server);
      expect(find.text('I’m on my way'), findsOneWidget);
      server.job = job('QUOTE', 'RETURN_DUE', provider: true, price: 500, steps: ['ARRIVE'], work: back(agreed: true));
      await tap(tester, 'I’m on my way');
      expect(find.text('I’m at the door'), findsOneWidget);
    });
  });

  testWidgets('a visit without work says what happens to the fee', (tester) async {
    await open(tester, client(job('QUOTE', 'AWAITING_CONFIRMATION', price: 500, work: {'visitOnly': true})));
    expect(find.text('The visit has ended'), findsOneWidget);
    expect(find.text('Did Mary visit you?'), findsOneWidget);
    await tap(tester, 'See details');
    expect(find.textContaining('You pay nothing more'), findsOneWidget);
  });

  testWidgets('a job that ended without parts no longer lists the labour as paid', (tester) async {
    await open(tester, client(job('QUOTE', 'COMPLETED', price: 500, work: {'visitOnly': true, 'labourKes': 3000})));
    expect(find.text('The visit has ended'), findsOneWidget);
    expect(find.text('Labour, paid'), findsNothing);
    expect(find.text('KES 500'), findsOneWidget);
  });

  testWidgets('a refused step shows the words of the server', (tester) async {
    final server = provider(job('HOURLY', 'IN_PROGRESS', provider: true, price: 1600, steps: ['SEND_CHANGE', 'FINISH'], work: {'paidUntil': at(45)}))
      ..stepRefusal = {'code': 'CHANGE_OPEN', 'message': 'One change at a time.'};
    await open(tester, server);
    await tap(tester, 'Ask for more time');
    await tap(tester, 'Ask for 1 hour');
    expect(find.text('One change at a time.'), findsOneWidget);
  });

  testWidgets('everything fits on a small phone with large letters', (tester) async {
    tester.platformDispatcher.textScaleFactorTestValue = 1.6;
    addTearDown(tester.platformDispatcher.clearAllTestValues);
    final server = client(job('QUOTE', 'INSPECTING', price: 500, steps: ['DECLINE_QUOTE'], change: change('LABOUR', 2500, after: 3000, labour: 3000)));
    await open(tester, server, size: const Size(360, 740));
    server.job = job('HOURLY', 'AWAITING_CONFIRMATION', price: 1600, steps: ['MORE_WORK'],
        work: {'paidUntil': at(60), 'finish': {'finishedAt': at(0), 'minutesLeft': 60, 'early': true, 'moreWorkUntil': at(10), 'photoId': 'p1'}});
    await tester.pump(const Duration(seconds: 21));
    await wait(tester);
    expect(find.text('Mary is finished'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
