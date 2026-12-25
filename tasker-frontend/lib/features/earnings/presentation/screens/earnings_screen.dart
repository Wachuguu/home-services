import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../earnings.dart';

/// "My earnings": what was sent this month, and each job with the price, what we keep and what the provider gets (PROV-03).
class EarningsScreen extends ConsumerWidget {
  const EarningsScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) => ZPage(
        title: 'My earnings',
        subtitle: kenyaMonth(DateTime.now()),
        onRefresh: () => ref.refresh(earningsProvider.future),
        children: ref.watch(earningsProvider).when(
              skipLoadingOnRefresh: true,
              loading: () => const [Loading()],
              error: (e, _) => [TryAgain(error: e, onRetry: () => ref.invalidate(earningsProvider))],
              data: (all) => [
                BigNumber(
                    name: 'Sent to your M-Pesa',
                    value: kes(all.sentKes),
                    text: '${all.sentJobs == 1 ? '1 job' : '${all.sentJobs} jobs'}. Payout number ${all.payoutNumber}'),
                if (all.numberIsChecked)
                  const Panel('Payments wait until then.', title: 'We’re checking your new number.')
                else if (all.payoutsFrom != null)
                  Panel('Payments pause until ${kenyaSoon(all.payoutsFrom!)}.', title: 'New number.'),
                if (all.jobs.isEmpty) const ZCard(child: Text('Nothing earned yet.')) else const Section('Jobs'),
                for (final job in all.jobs) _Line(job),
              ],
            ),
      );
}

class _Line extends StatelessWidget {
  const _Line(this.job);
  final Earning job;

  @override
  Widget build(BuildContext context) {
    final until = job.until == null ? null : kenyaSoon(job.until!);
    final (words, mood, note) = switch (job.state) {
      'SENT' => ('Sent', Mood.good, job.receipt == null ? null : 'M-Pesa ${job.receipt}'),
      'UNDER_REVIEW' => ('Payment check', Mood.wait, until == null ? null : 'Answer by $until'),
      'WAITING_FOR_CLIENT' => ('Waiting for the client', Mood.plain, until == null ? null : 'Paid by $until'),
      'NEW_NUMBER' => ('New number', Mood.wait, until == null ? null : 'Paid after $until'),
      'DELAYED' => ('Delayed', Mood.wait, 'We’re on it'),
      _ => ('On its way', Mood.good, null),
    };
    return ZCard(
      onTap: () => context.push('/jobs/${job.jobId}'),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, spacing: 6, children: [
        Row(crossAxisAlignment: CrossAxisAlignment.start, spacing: 12, children: [
          Expanded(child: Text(job.title, style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w700))),
          Text(kes(job.youGetKes), style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w800)),
        ]),
        Small([
          'Paid ${kes(job.paidKes)}',
          if (job.commissionKes > 0) '${Brand.name} keeps ${kes(job.commissionKes)}',
          if (job.refundKes > 0) '${kes(job.refundKes)} went back',
        ].join(', ')),
        Wrap(spacing: 12, runSpacing: 6, crossAxisAlignment: WrapCrossAlignment.center, children: [Tag(words, mood: mood), if (note != null) Small(note)]),
        if (job.newProvider) const Small('We check your first 3 payments.'),
      ]),
    );
  }
}
