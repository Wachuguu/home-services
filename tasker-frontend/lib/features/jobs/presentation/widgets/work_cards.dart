import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../domain/models/job.dart';
import 'answer_change.dart';

/// What stands at the top of the page of a job from the start code to the end. [other] is the first name of the other side.
List<Widget> workCards(BuildContext context, Job job, {required String other, required bool busy, required DoStep run}) {
  final work = job.work;
  if (work == null || job.savedAt != null) return const [];
  final isClient = job.clientName != null;
  final change = work.change;
  final back = work.returnVisit;
  final working = job.status == 'IN_PROGRESS';
  return [
    if (working && work.paidUntil != null) _Clock(job, isClient: isClient),
    if (change != null && change.sentByMe)
      if (change.kind == 'LABOUR') ..._priceSent(work, change, other) else _Waiting(job, change, other, busy: busy, run: run),
    if (change != null && !change.sentByMe && change.kind == 'HOURS') _MoreHours(job, change, other, busy: busy, run: run),
    if ((working || job.status == 'RETURN_DUE') && back?.proposedFor != null) _ReturnTime(job, back!, other, busy: busy, run: run),
    if (job.status == 'RETURN_DUE' && isClient)
      StepList([
        ('You paid ${kes(job.wholeKes!)}', null),
        ('You buy the parts', null),
        (job.isOnTheWay ? '$other is on the way' : '$other comes back', kenyaTime(job.startsAt)),
        ('Work done', null),
      ], now: job.isOnTheWay ? 2 : 1),
    if (!isClient && work.limits != null && change == null) ..._offers(context, job, work, other, busy: busy, run: run),
    if (job.status == 'AWAITING_CONFIRMATION') ..._ended(job, work, other, isClient: isClient),
  ];
}

class _Clock extends StatelessWidget {
  const _Clock(this.job, {required this.isClient});
  final Job job;
  final bool isClient;

  @override
  Widget build(BuildContext context) {
    final until = job.work!.paidUntil!;
    final left = (until.difference(DateTime.now()).inSeconds / 60).ceil();
    return BigNumber(
      name: 'Paid until ${kenyaHour(until)}',
      value: left > 0 ? '${howLong(left)} left' : 'Time is up',
      text: isClient ? 'Breaks count as normal time.' : '${job.hours} hours from ${kenyaHour(job.work!.startedAt)}',
    );
  }
}

List<Widget> _priceSent(Work work, Change change, String client) => [
      BigNumber(
          name: '$client ${change.approved ? 'pays' : 'answers'} before',
          value: kenyaHour(change.answerBy),
          text: 'You asked ${kes(change.labourKes!)}. You get ${kes(change.youGetAfterKes!)}.'),
      StepList([
        ('Start code entered', kenyaHour(work.startedAt)),
        ('Price sent', null),
        ('$client accepts and pays', null),
        ('Do the work', null),
      ], now: 2),
      const Panel('Please do not start yet. If the answer is no, or no answer comes, the visit ends and you can get the call-out fee.'),
    ];

/// The one who asked waits for the other side.
class _Waiting extends StatelessWidget {
  const _Waiting(this.job, this.change, this.other, {required this.busy, required this.run});
  final Job job;
  final Change change;
  final String other;
  final bool busy;
  final DoStep run;

  @override
  Widget build(BuildContext context) => ZCard(
        strong: true,
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 8, children: [
          Text('Waiting for $other', style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700)),
          Text('${change.what}: ${kes(change.dueKes.abs())} ${change.dueKes < 0 ? 'goes back' : 'more'}.'),
          Small(change.approved
              ? '$other agreed and is paying. Start with it when this page says that it is paid.'
              : 'No answer before ${kenyaHour(change.answerBy)}? Then nothing changes. Do only the work that is paid.'),
          if (!change.approved) SideButton('Take it back', onPressed: busy ? null : () => run((jobs) => jobs.takeBack(job.id, change.id))),
        ]),
      );
}

class _MoreHours extends StatelessWidget {
  const _MoreHours(this.job, this.change, this.other, {required this.busy, required this.run});
  final Job job;
  final Change change;
  final String other;
  final bool busy;
  final DoStep run;

  @override
  Widget build(BuildContext context) {
    final until = job.work!.paidUntil!;
    return ZCard(
      strong: true,
      child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 9, children: [
        Text('$other asks for ${change.what}', style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700)),
        Text('Until ${kenyaHour(until.add(Duration(hours: change.hours!)))}, for ${kes(change.dueKes)}.'),
        Small('No ${change.approved ? 'payment' : 'answer'} before ${kenyaHour(change.answerBy)}? Then $other stops at ${kenyaHour(until)}.'),
        MainButton(change.approved ? 'Pay ${kes(change.dueKes)}' : 'Agree and pay ${kes(change.dueKes)}', busy: busy, onPressed: () => agree(context, job, change, run)),
        SideButton('No, stop at ${kenyaHour(until)}', onPressed: busy ? null : () => run((jobs) => jobs.refuse(job.id, change.id))),
      ]),
    );
  }
}

/// A time for the return visit that one side suggested.
class _ReturnTime extends StatelessWidget {
  const _ReturnTime(this.job, this.back, this.other, {required this.busy, required this.run});
  final Job job;
  final ReturnVisit back;
  final String other;
  final bool busy;
  final DoStep run;

  @override
  Widget build(BuildContext context) {
    final time = back.proposedFor!;
    final moving = job.status == 'RETURN_DUE';
    return ZCard(
      strong: true,
      child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 9, children: [
        Text(back.proposedByMe ? 'Waiting for $other' : moving ? '$other asks for another time' : '$other wants to come back',
            style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700)),
        Text(back.proposedByMe ? 'You suggested ${kenyaTime(time)}.' : '${kenyaTime(time)}: is that good?'),
        if (moving) Small('Until you both agree, it stays ${kenyaTime(job.startsAt)}.')
        else if (!back.proposedByMe) const Small('We keep your money safe until the work is done.'),
        if (back.proposedByMe)
          SideButton('Take it back', onPressed: busy ? null : () => run((jobs) => jobs.act(job.id, 'return-visit/decline')))
        else ...[
          MainButton('Yes, that is good', busy: busy, onPressed: () => run((jobs) => jobs.agreeToReturn(job.id, time))),
          SideButton('No', onPressed: busy ? null : () => run((jobs) => jobs.act(job.id, 'return-visit/decline'))),
        ],
      ]),
    );
  }
}

/// What the provider can ask for while working.
List<Widget> _offers(BuildContext context, Job job, Work work, String client, {required bool busy, required DoStep run}) {
  final limits = work.limits!;
  final may = job.steps.contains('SEND_CHANGE');
  final sizeUntil = limits.sizeUntil;
  final early = sizeUntil != null && !DateTime.now().isAfter(sizeUntil);
  return [
    if (may && sizeUntil != null) ...[
      if (early)
        Panel('Tell us before ${kenyaHour(sizeUntil)}, with a photo. The client then pays the difference or decides what to do.', title: 'Bigger than ${job.size}?'),
      SideButton(early ? 'Size is different' : 'It is smaller than booked', onPressed: busy ? null : () => context.push('/jobs/${job.id}/size')),
    ],
    if (may && (limits.mostHours ?? 0) > 0) SideButton('Ask for more time', onPressed: busy ? null : () => _askForHours(context, job, client, run)),
    if (job.steps.contains('REPORT_REQUEST'))
      const Panel('Only the same kind of work, inside the paid time. Is it something else? Tell us, and you do not have to do it.'),
    if (may && job.pricingType == 'QUOTE' && (limits.mostLabourKes ?? 0) > 0)
      SideButton('More work than expected', onPressed: busy ? null : () => context.push('/jobs/${job.id}/extra-labour')),
    if (job.steps.contains('PROPOSE_RETURN') && work.returnVisit?.proposedFor == null)
      SideButton('Come back later', onPressed: busy ? null : () => context.push('/jobs/${job.id}/return')),
  ];
}

Future<void> _askForHours(BuildContext context, Job job, String client, DoStep run) async {
  final (until, limits) = (job.work!.paidUntil!, job.work!.limits!);
  final perHour = job.priceKes! ~/ job.hours!;
  String name(int hours) => hours == 1 ? '1 hour' : '$hours hours';
  var hours = 1;
  final sure = await askBelow<bool>(context, title: 'Ask for more time', build: (context, setSheet) => [
    Text('$client pays first. Without that, stop at ${kenyaHour(until)}.', style: const TextStyle(fontSize: 17)),
    Choices<int>(all: {for (var h = 1; h <= limits.mostHours!; h++) h: name(h)}, chosen: hours, onChoose: (h) => setSheet(() => hours = h)),
    InfoCard([
      ('You work until', kenyaHour(until.add(Duration(hours: hours)))),
      ('$client pays', kes(perHour * hours)),
      ('You get', '${kes(limits.youGet(job.priceKes! + perHour * hours) - limits.youGet(job.priceKes!))} more'),
    ]),
    MainButton('Ask for ${name(hours)}', onPressed: () => Navigator.pop(context, true)),
    SideButton('Not now', onPressed: () => Navigator.pop(context, false)),
  ]);
  if (sure == true) await run((jobs) => jobs.sendChange(job.id, 'HOURS', hours: hours));
}

List<Widget> _ended(Job job, Work work, String other, {required bool isClient}) {
  final finish = work.finish;
  if (work.visitOnly) {
    final fee = kes(job.priceKes!);
    return [
      Panel(isClient
          ? 'You pay nothing more. $other can get the call-out fee of $fee for the visit. If you paid for labour, that money goes back to you.'
          : 'The work was not done, so this job is only about the call-out fee of $fee. We tell you by SMS when it is decided.'),
    ];
  }
  return [
    if (finish != null && finish.minutesLeft > 0)
      BigNumber(
          name: '${isClient ? 'You paid for' : 'Booked'} ${job.hours} hours',
          value: '${howLong(finish.minutesLeft)} left',
          text: 'From ${kenyaHour(work.startedAt)} to ${kenyaHour(finish.finishedAt)}'),
    if (finish?.photoId case final photo?) PhotoSeen('${ApiEndpoints.photos(job.id)}/$photo', title: 'Photo of the work', text: 'Added at ${kenyaHour(finish!.finishedAt)}'),
    if (job.steps.contains('MORE_WORK'))
      Panel('Ask before ${kenyaHour(finish!.moreWorkUntil!)}, and $other works until ${kenyaHour(work.paidUntil!)} at no extra cost. Unused time is not paid back.',
          title: 'Is there more of the same work?'),
    Panel(isClient ? 'We are still holding your money.' : 'We told $other. Your money is safe with us until the job is confirmed.'),
  ];
}
