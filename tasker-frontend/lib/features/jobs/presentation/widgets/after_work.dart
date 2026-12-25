import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../earnings/earnings.dart';
import '../../../payment/data/datasources/payment_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';
import 'answer_change.dart';
import 'call.dart';
import 'old_news.dart';

/// The page of a job once the work has ended: one question or one fact, a main button and a second one (docs/DECISIONS.md, A-34).
/// Everything else is behind "See details".
class AfterWork extends ConsumerWidget {
  const AfterWork({super.key, required this.job, required this.busy, required this.run});
  final Job job;
  final bool busy;
  final DoStep run;

  String get _id => job.id;
  Problem? get _problem => job.problem;

  @override
  Widget build(BuildContext context, WidgetRef ref) => job.clientName != null ? _client(context, ref) : _provider(context, ref);

  Widget _page(BuildContext context, WidgetRef ref, String title, List<Widget> children, List<Widget> bottom, {bool details = true, String? subtitle}) => ZPage(
        title: title,
        subtitle: subtitle,
        back: 'Back',
        onRefresh: () async {
          ref.invalidate(earningsProvider);
          ref.invalidate(jobProvider(_id));
          await ref.read(jobProvider(_id).future);
        },
        bottom: bottom,
        children: [
          if (job.savedAt case final at?) OldNews(at),
          ...children,
          if (details) QuietButton('See details', onPressed: () => context.push('/jobs/$_id/details')),
        ],
      );

  Widget _ok(BuildContext context) => MainButton('OK', onPressed: () => context.canPop() ? context.pop() : context.go('/'));

  // ---- the client

  Widget _client(BuildContext context, WidgetRef ref) {
    final name = job.providerFirstName;
    final problem = _problem;
    if (problem != null && problem.isUnsafe && problem.decision == null) return UnsafePage(job: job, page: _page);
    if (job.status == 'DISPUTED' && problem != null) {
      return _page(context, ref, 'The payment is on hold', [
        Fact(kes(job.wholeKes ?? 0), [('Answer from ${Brand.name} by ', kenyaSoon(problem.decideBy!))]),
      ], [
        if (problem.canAdd) MainButton('Add words or photos', onPressed: () => context.push('/jobs/$_id/tell')),
        CallUs(main: !problem.canAdd),
      ]);
    }
    if (problem?.decision case final decision? when job.status != 'AWAITING_CONFIRMATION') return _decided(context, ref, decision);

    final work = job.work;
    final (payday, finish) = (work?.payday, work?.finish);
    final early = job.steps.contains('MORE_WORK') && finish?.moreWorkUntil != null;
    final pay = kes(job.wholeKes ?? 0);
    return _page(context, ref, work?.visitOnly == true ? 'The visit has ended' : '$name is finished', [
      if (early)
        Fact('${howLong(finish!.minutesLeft)} left', [('More to do? Ask $name by ', kenyaHour(finish.moreWorkUntil!)), ('Unused time is not paid back.', null)], question: true)
      else
        Fact(work?.visitOnly == true ? 'Did $name visit you?' : 'Is everything done?', [
          if (payday != null)
            payday.willBeChecked || payday.underReview
                ? ('Please answer by ', kenyaSoon(payday.decideBy ?? payday.confirmBy))
                : ('Pays automatically ', kenyaSoon(payday.confirmBy)),
        ], question: true),
    ], [
      if (job.steps.contains('CONFIRM')) MainButton(early ? 'All good, pay $pay' : 'Yes, pay $pay', busy: busy, onPressed: () => run((jobs) => jobs.act(_id, 'confirm'))),
      if (early) SideButton('Ask for more work', onPressed: busy ? null : () => run((jobs) => jobs.act(_id, 'more-work'))),
      if (job.steps.contains('REPORT_PROBLEM'))
        early
            ? QuietButton('There is a problem', danger: true, onPressed: busy ? null : () => _somethingWrong(context))
            : SideButton('There is a problem', onPressed: busy ? null : () => _somethingWrong(context)),
    ]);
  }

  void _somethingWrong(BuildContext context) => context.push('/jobs/$_id/problem');

  Widget _decided(BuildContext context, WidgetRef ref, ({int refundKes, String reason}) decision) {
    final refund = (ref.watch(refundsProvider(_id)).valueOrNull ?? const []).where((it) => it.amountKes == decision.refundKes).firstOrNull;
    final back = decision.refundKes > 0;
    return _page(context, ref, !back ? '${job.providerFirstName} is paid' : '${kes(decision.refundKes)} is ${refund?.state == 'DONE' ? 'back' : 'coming back'}', [
      Fact(!back ? 'No refund' : refund == null ? 'To M-Pesa' : 'To ${maskedPhone(refund.phone)}', [('“${decision.reason}”', null)], question: true),
    ], [
      _ok(context),
      const CallUs(text: 'Not right? Call ${Brand.name}'),
    ]);
  }

  // ---- the provider

  Widget _provider(BuildContext context, WidgetRef ref) {
    final all = ref.watch(earningsProvider).valueOrNull;
    final line = all?.of(_id);
    final gets = line?.youGetKes ?? job.youGetKes ?? 0;
    final problem = _problem;
    if (problem != null && problem.decision == null) return _answer(context, ref, problem, gets);
    if (job.status == 'COMPLETED' || job.status == 'CANCELLED') return _paid(context, ref, all, line, gets);

    final payday = job.work?.payday;
    if (payday != null && payday.underReview) return _check(context, ref, gets, payday.decideBy, payday.newProvider);
    return _page(context, ref, job.work?.visitOnly == true ? 'Visit done' : 'Job done', details: false, [
      Fact(kes(gets), [if (payday != null) ('Paid by ', kenyaSoon(payday.confirmBy))]),
    ], [
      MainButton('See details', onPressed: () => context.push('/jobs/$_id/details')),
    ]);
  }

  /// The same page for every reason. The real one is never shown.
  Widget _check(BuildContext context, WidgetRef ref, int gets, DateTime? by, bool newProvider) => _page(context, ref, 'Payment check', details: false, [
        Fact(kes(gets), [if (by != null) ('Answer by ', kenyaSoon(by))]),
      ], [
        MainButton('Why?',
            onPressed: () => askBelow<void>(context, title: newProvider ? 'New on ${Brand.name}?' : 'Payment check', build: (context, _) => [
                  Text(newProvider ? 'We check your first 3 payments. After that, it’s faster.' : 'We’re checking this job. We’ll call if we need anything.',
                      style: const TextStyle(fontSize: 18)),
                  MainButton('OK', onPressed: () => Navigator.pop(context)),
                ])),
      ]);

  Widget _answer(BuildContext context, WidgetRef ref, Problem problem, int gets) {
    final client = ref.watch(contactProvider(_id)).valueOrNull?.name.split(' ').first ?? 'The client';
    final said = [if (problem.reason != null) problem.reason!, for (final it in problem.theirs) if (it.text != null) it.text!];
    final photos = [for (final it in problem.theirs) if (it.photoId != null) it.photoId!];
    final answered = problem.mine.isNotEmpty;
    return _page(context, ref, switch (problem.kind) {
      'NOT_FINISHED' => '$client says: not finished',
      'BROKEN' => '$client says: something is broken',
      'CASH' => '$client says: asked for cash',
      null => 'Payment check',
      _ => '$client says: there is a problem',
    }, details: false, [
      for (final words in said) Text('“$words”', style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w600)),
      if (photos.isNotEmpty)
        Wrap(spacing: 10, runSpacing: 10, children: [
          for (final (i, photo) in photos.indexed) PrivatePhoto('${ApiEndpoints.photos(_id)}/$photo', size: 72, label: 'Photo ${i + 1} from $client'),
        ]),
      Fact('${kes(gets)} is on hold', [
        if (problem.canAdd && !answered) ('Reply by ', kenyaSoon(problem.evidenceUntil!))
        else if (problem.decideBy != null) ('Answer from ${Brand.name} by ', kenyaSoon(problem.decideBy!)),
      ], question: true),
    ], [
      if (problem.canAdd) MainButton(answered ? 'Add words or photos' : 'Reply', onPressed: () => context.push('/jobs/$_id/tell')),
      CallUs(main: !problem.canAdd),
    ]);
  }

  Widget _paid(BuildContext context, WidgetRef ref, Earnings? all, Earning? line, int gets) {
    if (line?.state == 'UNDER_REVIEW') return _check(context, ref, gets, line!.until, line.newProvider);
    final decision = _problem?.decision;
    final nothing = job.status == 'CANCELLED' || gets == 0;
    final amount = kes(gets);
    final to = all == null ? 'To M-Pesa' : 'To ${all.payoutNumber}';
    final (title, fact, more) = nothing
        ? ('This job is closed', 'No payment', null)
        : switch (line?.state) {
            'SENT' => ('$amount is on M-Pesa', to, null),
            'DELAYED' => ('$amount is late', 'We’re on it', null),
            'NEW_NUMBER' when all!.numberIsChecked => ('$amount is safe', 'We’re checking your new number', null),
            'NEW_NUMBER' => ('$amount is safe', to, ('Paid after ', kenyaSoon(line!.until!))),
            _ => ('$amount is on its way', to, null),
          };
    return _page(context, ref, title, [
      Fact(fact, [if (more != null) more, if (decision != null) ('“${decision.reason}”', null)], question: true),
    ], [
      _ok(context),
      if (decision != null || nothing) const CallUs(text: 'Not right? Call ${Brand.name}'),
    ]);
  }
}

typedef BuildPage = Widget Function(BuildContext context, WidgetRef ref, String title, List<Widget> children, List<Widget> bottom, {bool details, String? subtitle});

/// After "I felt unsafe". Only the client ever sees it.
class UnsafePage extends ConsumerWidget {
  const UnsafePage({super.key, required this.job, required this.page});
  final Job job;
  final BuildPage page;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final problem = job.problem!;
    final waits = job.status != 'COMPLETED' && job.status != 'CANCELLED';
    return page(context, ref, 'We’ll call you', [
      const Emergency(),
      Fact(waits ? '${kes(job.wholeKes ?? 0)} is on hold' : 'Only our team knows', [
        if (waits) ('Only our team knows why.', null),
        if (problem.decideBy != null) ('Answer by ', kenyaSoon(problem.decideBy!)),
      ], question: true),
    ], [
      const CallUs(main: true),
      if (problem.canAdd) SideButton('Add words or photos', onPressed: () => context.push('/jobs/${job.id}/tell')),
    ]);
  }
}
