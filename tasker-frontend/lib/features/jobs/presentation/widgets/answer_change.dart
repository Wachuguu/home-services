import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';
import 'call.dart';

/// Returns false when it did not work.
typedef DoStep = Future<bool> Function(Future<void> Function(JobRemoteDs jobs) step);

/// Agrees, and goes on to M-Pesa when there is something to pay.
Future<void> agree(BuildContext context, Job job, Change change, DoStep run) async {
  final done = change.approved || await run((jobs) => jobs.approve(job.id, change.id));
  if (done && change.dueKes > 0 && context.mounted) await context.push('/payment/${job.id}');
}

/// The labour price, another size or extra labour, with every amount and an easy no. More hours are answered on the page of the job.
class AnswerChange extends ConsumerWidget {
  const AnswerChange({super.key, required this.job, required this.change, required this.busy, required this.run, required this.onCancel});
  final Job job;
  final Change change;
  final bool busy;
  final DoStep run;
  final VoidCallback onCancel;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final isClient = job.clientName != null;
    final contact = ref.watch(contactProvider(job.id)).valueOrNull;
    final name = isClient ? job.providerFirstName : contact?.name.split(' ').first ?? 'The client';
    final due = change.dueKes;
    final before = '${change.approved ? 'Pay' : 'Answer'} before ${kenyaHour(change.answerBy)}';
    final mayCancel = job.steps.contains('CANCEL');
    final cost = mayCancel ? ref.watch(cancelCostProvider(job.id)).valueOrNull : null;
    final (title, subtitle) = switch (change.kind) {
      'LABOUR' => ('$name’s price', '${job.title}. $before'),
      'SIZE' => ('Is it ${change.size}?', '$name says it is ${due > 0 ? 'bigger' : 'smaller'} than booked'),
      _ => ('More work found', '$name asks for extra labour. $before'),
    };
    return ZPage(
      title: title,
      subtitle: subtitle,
      back: 'Back',
      onRefresh: () => ref.refresh(jobProvider(job.id).future),
      bottom: [
        MainButton(
            change.approved
                ? 'Pay ${kes(due)}'
                : due > 0
                    ? '${change.kind == 'LABOUR' ? 'Accept' : 'Agree'} and pay ${kes(due)}'
                    : due < 0
                        ? 'Agree, ${kes(-due)} back'
                        : 'Accept the price',
            busy: busy,
            onPressed: () => agree(context, job, change, run)),
        SideButton(
            switch (change.kind) {
              'LABOUR' => 'Say no',
              'SIZE' => 'Keep ${job.size}',
              _ => 'No, only the agreed work',
            },
            onPressed: busy ? null : () => change.kind == 'LABOUR' ? _refusePrice(context, name) : run((jobs) => jobs.refuse(job.id, change.id))),
        if (mayCancel) ...[
          QuietButton(cost == null ? 'Cancel this job' : 'Cancel, ${kes(cost.refundKes)} back', danger: true, onPressed: busy ? null : onCancel),
          if (cost != null && cost.feeKes > 0) Small('$name gets ${kes(cost.feeKes)} for the trip if you cancel.', center: true),
        ],
        if (contact != null && !mayCancel) QuietButton('Call $name', onPressed: () => call(context, contact.phone)),
      ],
      children: [
        if (change.photoId != null) PhotoSeen('${ApiEndpoints.photos(job.id)}/${change.photoId}', title: '$name’s photo', text: 'Tap it to see it large'),
        if (change.kind != 'SIZE') BigNumber(name: change.what, value: kes(change.labourKes!), text: change.reason == null ? 'Without parts' : '“${change.reason}”'),
        InfoCard([
          (change.kind == 'SIZE' ? change.size! : change.kind == 'LABOUR' ? 'Labour' : 'Labour in all', kes(change.priceAfterKes)),
          ('Already paid', '− ${kes(change.priceAfterKes - due)}'),
          if (due < 0) ('Goes back${isClient ? ' to you' : ''}', kes(-due)) else ('You pay now', kes(due)),
        ]),
        Panel(switch (change.kind) {
          'LABOUR' => 'Parts are not included. You buy them yourself. If you pay $name in cash, we cannot protect your money.',
          _ => 'No ${change.approved ? 'payment' : 'answer'} before ${kenyaHour(change.answerBy)}? Then nothing changes, and only what was booked and paid is done.',
        }),
      ],
    );
  }

  static const _reasons = {
    'TOO_EXPENSIVE': 'Too expensive',
    'NOT_NOW': 'Not now',
    'NOT_CLEAR': 'The price is not clear',
    'ASKED_FOR_CASH': 'asked for cash', // with the name in front
    'OTHER': 'Something else',
  };

  Future<void> _refusePrice(BuildContext context, String name) async {
    String? reason;
    var came = false;
    final sure = await askBelow<bool>(context, title: 'Say no to ${kes(change.labourKes!)}?', build: (context, setSheet) => [
      Text('You pay nothing more. $name keeps the ${kes(job.priceKes!)} call-out fee for the visit.', style: const TextStyle(fontSize: 17)),
      const Text('Why?', style: TextStyle(fontWeight: FontWeight.w700)),
      for (final MapEntry(:key, :value) in _reasons.entries)
        Pick(key == 'ASKED_FOR_CASH' ? '$name $value' : value, chosen: reason == key, onTap: () => setSheet(() => reason = key)),
      Material(type: MaterialType.transparency, child: Tick('$name came and looked at the job', value: came, onChanged: (on) => setSheet(() => came = on))),
      MainButton('Go back', onPressed: () => Navigator.pop(context, false)),
      SideButton('Say no and end the visit', danger: true, onPressed: reason == null ? null : () => Navigator.pop(context, true)),
    ]);
    if (sure == true) await run((jobs) => jobs.refuse(job.id, change.id, reason: reason, visitConfirmed: came));
  }
}
