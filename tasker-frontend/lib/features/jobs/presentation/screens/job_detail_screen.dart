import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/app_scaffold.dart';
import '../../../../shared/widgets/gradient_app_bar.dart';
import '../../../../shared/widgets/try_again.dart';
import '../../../auth/presentation/widgets/gradient_button.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';
import '../widgets/job_status_badge.dart';

/// One job, for the client and for the provider. The buttons follow [Job.steps] from the server.
class JobDetailScreen extends ConsumerStatefulWidget {
  final String jobId;
  const JobDetailScreen({super.key, required this.jobId});

  @override
  ConsumerState<JobDetailScreen> createState() => _JobDetailScreenState();
}

class _JobDetailScreenState extends ConsumerState<JobDetailScreen> {
  bool _busy = false;
  late final Timer _refresh;

  @override
  void initState() {
    super.initState();
    // While someone is waiting for the other side, look every 20 seconds.
    _refresh = Timer.periodic(const Duration(seconds: 20), (_) {
      final status = ref.read(jobProvider(widget.jobId)).value?.status;
      if (status == 'REQUESTED' || status == 'ACCEPTED') ref.invalidate(jobProvider(widget.jobId));
    });
  }

  @override
  void dispose() {
    _refresh.cancel();
    super.dispose();
  }

  /// [leave] is for steps after which the job is no longer this person's business.
  Future<void> _do(Future<void> Function(JobRemoteDs jobs) step, {bool leave = false}) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await step(ref.read(jobRemoteDsProvider));
      if (mounted && leave) context.canPop() ? context.pop() : context.go('/');
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
    } finally {
      if (mounted) setState(() => _busy = false);
      if (mounted) refreshJobs(ref, widget.jobId);
    }
  }

  @override
  Widget build(BuildContext context) {
    final job = ref.watch(jobProvider(widget.jobId));
    return AppScaffold(
      appBar: const GradientAppBar(title: 'Your job'),
      body: job.when(
        skipLoadingOnRefresh: true,
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (e, _) => TryAgain(error: e, onRetry: () => ref.invalidate(jobProvider(widget.jobId))),
        data: (job) => RefreshIndicator(
          onRefresh: () => ref.refresh(jobProvider(widget.jobId).future),
          child: ListView(padding: const EdgeInsets.all(20), children: _content(job)),
        ),
      ),
    );
  }

  List<Widget> _content(Job job) {
    final id = job.id;
    return [
      Text(job.title, style: const TextStyle(fontSize: 22, fontWeight: FontWeight.bold)),
      const SizedBox(height: 12),
      Align(alignment: Alignment.centerLeft, child: JobStatusBadge(status: job.status)),
      const SizedBox(height: 12),
      if (_explanation(job) case final text?) Text(text, style: const TextStyle(fontSize: 16)),
      const Divider(height: 32),
      _line('When', kenyaTime(job.startsAt)),
      _line('Where', [if (job.estate != null) job.estate!, job.area].join(', ')),
      if (job.landmark != null) _line('Landmark', job.landmark!),
      if (job.distanceKm != null) _line('Distance', 'About ${job.distanceKm} km'),
      if (job.providerName != null) _line('Provider', job.providerName!),
      if (job.priceKes != null) _line(job.pricingType == 'QUOTE' ? 'Call-out fee' : 'Price', kes(job.priceKes!)),
      if (job.youGetKes != null) Text('You get ${kes(job.youGetKes!)} after our commission.', style: const TextStyle(fontSize: 16)),
      if (job.description.isNotEmpty) _line('Details', job.description),
      for (final answer in job.answers) _line(answer.question, answer.answer),
      for (final question in job.questions)
        if (question.answer != null) _line(question.text, question.answer!),
      const SizedBox(height: 16),
      if (job.steps.contains('ANSWER_QUESTION'))
        for (final question in job.questions.where((q) => q.answer == null))
          _AnswerCard(question: question, onAnswer: (text) => _do((jobs) => jobs.answer(id, question.id, text))),
      if (job.steps.contains('CHOOSE_PROVIDER'))
        _button('Choose a provider', () => context.push('/jobs/$id/providers')),
      if (job.steps.contains('PAY')) _button('Pay ${kes(job.priceKes ?? 0)}', () => context.push('/payment/$id')),
      if (job.steps.contains('ACCEPT')) _button('Accept', () => _do((jobs) => jobs.act(id, 'accept'))),
      if (job.steps.contains('ASK_QUESTION') && job.canAsk.isNotEmpty && job.questions.every((q) => q.answer != null))
        _button('Ask a question', () => _askQuestion(job), quiet: true),
      if (job.steps.contains('DECLINE'))
        _button('Decline', () => _do((jobs) => jobs.act(id, 'decline'), leave: true), quiet: true),
      if (job.steps.contains('WITHDRAW_REQUEST'))
        _button('Ask someone else', () => _do((jobs) => jobs.takeRequestBack(id)), quiet: true),
      // Leaving a paid job comes with refunds, which are not built yet.
      if (job.steps.contains('WITHDRAW') && job.status == 'ACCEPTED')
        _button('I can no longer come', () => _sure('Tell the client you cannot come?', 'Yes, I cannot come',
            () => _do((jobs) => jobs.act(id, 'withdraw'), leave: true)), quiet: true),
      if (job.steps.contains('CANCEL') && (job.status == 'REQUESTED' || job.status == 'ACCEPTED'))
        _button('Cancel this job', () => _sure('Cancel this job? You have not paid, so it costs nothing.', 'Yes, cancel',
            () => _do((jobs) => jobs.act(id, 'cancel'))), quiet: true),
    ];
  }

  /// What is happening now and what comes next.
  static String? _explanation(Job job) => switch (job.status) {
        'REQUESTED' when job.steps.contains('ACCEPT') => 'Please answer before ${kenyaTime(job.answerBy!)}. The client pays after you accept.',
        'REQUESTED' when job.askedName != null =>
          'Waiting for ${job.askedName}, until ${kenyaTime(job.answerBy!)}. You have not paid anything.',
        'REQUESTED' => 'Choose who should come. You have not paid anything.',
        'ACCEPTED' when job.steps.contains('PAY') => '${job.providerName} said yes. Pay before ${kenyaTime(job.payBy!)} to book.',
        'ACCEPTED' => 'You accepted. We tell you as soon as the client has paid. Please do not go before that.',
        _ => null,
      };

  Future<void> _askQuestion(Job job) async {
    final question = await showModalBottomSheet<JobQuestion>(
      context: context,
      builder: (context) => SafeArea(
        child: ListView(shrinkWrap: true, children: [
          for (final question in job.canAsk) ListTile(title: Text(question.text), onTap: () => Navigator.pop(context, question)),
        ]),
      ),
    );
    if (question != null) await _do((jobs) => jobs.ask(job.id, question.id));
  }

  Future<void> _sure(String question, String yes, VoidCallback then) async {
    final sure = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(content: Text(question), actions: [
        TextButton(onPressed: () => Navigator.pop(context), child: const Text('Go back')),
        TextButton(onPressed: () => Navigator.pop(context, true), child: Text(yes)),
      ]),
    );
    if (sure == true) then();
  }

  static Widget _line(String label, String value) => Padding(
        padding: const EdgeInsets.only(bottom: 12),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(label, style: const TextStyle(color: AppColors.textSecondary, fontSize: 14)),
          Text(value, style: const TextStyle(fontSize: 16)),
        ]),
      );

  Widget _button(String label, VoidCallback onPressed, {bool quiet = false}) => Padding(
        padding: const EdgeInsets.only(top: 12),
        child: SizedBox(
          height: 52,
          child: quiet
              ? OutlinedButton(onPressed: _busy ? null : onPressed, child: Text(label))
              : GradientButton(text: label, isLoading: _busy, onPressed: onPressed),
        ),
      );
}

/// The client answers a ready-made question by tapping a choice, or in a few words.
class _AnswerCard extends StatefulWidget {
  final JobQuestion question;
  final void Function(String answer) onAnswer;
  const _AnswerCard({required this.question, required this.onAnswer});

  @override
  State<_AnswerCard> createState() => _AnswerCardState();
}

class _AnswerCardState extends State<_AnswerCard> {
  final _text = TextEditingController();

  @override
  void dispose() {
    _text.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
          Text('The provider asks: ${widget.question.text}', style: const TextStyle(fontSize: 16)),
          const SizedBox(height: 12),
          if (widget.question.choices.isNotEmpty)
            Wrap(spacing: 8, children: [
              for (final choice in widget.question.choices)
                ActionChip(label: Text(choice), onPressed: () => widget.onAnswer(choice)),
            ])
          else ...[
            TextField(controller: _text, maxLength: 300, decoration: const InputDecoration(labelText: 'Your answer')),
            ElevatedButton(onPressed: () => widget.onAnswer(_text.text), child: const Text('Send answer')),
          ],
        ]),
      ),
    );
  }
}
