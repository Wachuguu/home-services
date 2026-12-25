import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../../earnings/earnings.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';
import '../widgets/call.dart';

/// "See details" of a finished job: what was done, the money, the photo, and what was said about a problem.
class DetailsScreen extends ConsumerWidget {
  const DetailsScreen({super.key, required this.jobId});
  final String jobId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(jobProvider(jobId));
    final job = state.valueOrNull;
    if (job == null) return Scaffold(body: ZWaiting(title: 'Details', back: 'Your job', error: state.error, onRetry: () => ref.invalidate(jobProvider(jobId))));
    final isClient = job.clientName != null;
    final contact = job.savedAt == null ? ref.watch(contactProvider(jobId)).valueOrNull : null;
    final other = contact?.name.split(' ').first ?? (isClient ? job.providerFirstName : 'the client');
    final earning = isClient ? null : ref.watch(earningsProvider).valueOrNull?.of(jobId);
    final work = job.work;
    final finish = work?.finish;
    final refund = job.problem?.decision?.refundKes ?? 0;
    final helper = isClient && job.canSayUnsafe && !job.steps.contains('REPORT_PROBLEM');
    return Scaffold(
      body: ZPage(
        title: 'Details',
        back: 'Your job',
        onBack: () => context.canPop() ? context.pop() : context.go('/jobs/$jobId'),
        bottom: [
          if (contact != null) MainButton('Call $other', onPressed: () => call(context, contact.phone)),
          if (isClient) CallUs(main: contact == null) else SideButton('There is a problem', onPressed: () => _help(context)),
          if (helper) QuietButton('There is a problem', danger: true, onPressed: () => context.push('/jobs/$jobId/problem')),
        ],
        children: [
          InfoCard([
            (job.service, job.size ?? (job.hours == null ? '' : '${job.hours} hours')),
            if (work != null) (kenyaTime(work.startedAt).split(', ').first, finish == null ? kenyaHour(work.startedAt) : '${kenyaHour(work.startedAt)} to ${kenyaHour(finish.finishedAt)}'),
            if (isClient) ...[
              if (job.wholeKes != null) (work?.visitOnly == true ? 'Call-out fee' : 'Price', kes(job.wholeKes!)),
              if (refund > 0) ('Back to you', kes(refund)),
            ] else if (earning != null) ...[
              ('${contact == null ? 'Client' : other} paid', kes(earning.paidKes)),
              if (earning.refundKes > 0) ('Went back', kes(earning.refundKes)),
              ('${Brand.name} keeps', kes(earning.commissionKes)),
              ('Payout', kes(earning.youGetKes)),
              if (earning.receipt != null) ('M-Pesa', earning.receipt!),
            ],
          ]),
          if (isClient && work?.visitOnly == true) const Panel('You pay nothing more. If you paid for labour, that money goes back to you.'),
          if (finish?.photoId case final photo?) PhotoSeen('${ApiEndpoints.photos(jobId)}/$photo', title: isClient ? 'Photo from $other' : 'Your photo', text: kenyaHour(finish!.finishedAt)),
          if (job.problem case final problem?) ..._said(job, problem),
        ],
      ),
    );
  }

  List<Widget> _said(Job job, Problem problem) => [
        if (problem.mine.isNotEmpty) const Section('What you told us'),
        for (final it in problem.mine) if (it.text != null) ZCard(child: Text(it.text!)),
        if (problem.mine.any((it) => it.photoId != null))
          Wrap(spacing: 10, runSpacing: 10, children: [
            for (final it in problem.mine) if (it.photoId != null) PrivatePhoto('${ApiEndpoints.photos(jobId)}/${it.photoId}', size: 72, label: 'Your photo'),
          ]),
      ];

  static Future<void> _help(BuildContext context) => askBelow<void>(context, title: 'What is wrong?', build: (context, _) => [
        const Text('Call us. We look at it with you.', style: TextStyle(fontSize: 18)),
        const CallUs(main: true),
        const Small('In danger? Call 999 or 112.', center: true),
      ]);
}
