import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../shared/widgets/look.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';
import '../widgets/call.dart';

/// The client's side after the provider reported that nobody opened. Only our team reads it.
class AnswerReportScreen extends ConsumerStatefulWidget {
  const AnswerReportScreen({super.key, required this.jobId});
  final String jobId;

  @override
  ConsumerState<AnswerReportScreen> createState() => _AnswerReportScreenState();
}

class _AnswerReportScreenState extends ConsumerState<AnswerReportScreen> {
  final _text = TextEditingController();
  bool _busy = false;
  String? _problem;

  @override
  void dispose() {
    _text.dispose();
    super.dispose();
  }

  void _back() => context.canPop() ? context.pop() : context.go('/jobs/${widget.jobId}');

  Future<void> _send() async {
    if (_text.text.trim().isEmpty) return setState(() => _problem = 'Write what happened.');
    setState(() => _busy = true);
    try {
      await ref.read(jobRemoteDsProvider).answerReport(widget.jobId, _text.text.trim());
      if (mounted) _back();
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
    } finally {
      if (mounted) {
        setState(() => _busy = false);
        refreshJobs(ref, widget.jobId);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final job = ref.watch(jobProvider(widget.jobId));
    // Also when the job cannot be loaded again: the words that someone wrote stay.
    final absence = job.valueOrNull?.visit?.absence;
    if (!job.hasValue) {
      return Scaffold(body: ZWaiting(title: 'What happened?', back: 'Your job', error: job.error, onRetry: () => ref.invalidate(jobProvider(widget.jobId))));
    }
    if (absence?.submittedAt == null) {
      return Scaffold(
          body: ZPage(title: 'Nothing to answer', back: 'Your job', onBack: _back, children: const [Panel('The page of the job shows what comes next.')]));
    }
    return Scaffold(body: _page(job.value!, absence!));
  }

  Widget _page(Job job, Absence absence) {
    final name = job.providerFirstName;
    final contact = job.savedAt == null && job.mayHaveContact ? ref.watch(contactProvider(job.id)).valueOrNull : null;
    return ZPage(
      title: '$name could not find you',
      subtitle: 'Reported ${kenyaTime(absence.submittedAt!)}',
      back: 'Your job',
      onBack: _back,
      bottom: [
        MainButton('Send my answer', busy: _busy, onPressed: _send),
        if (contact != null) SideButton('Call $name', onPressed: () => call(context, contact.phone)),
      ],
      children: [
        Text('$name told us at ${kenyaHour(absence.openedAt)} that nobody opened. Your money is safe: nothing happens before you answer, '
            'or before ${kenyaTime(absence.answerBy!)} if you do not.'),
        ZField('What happened?',
            controller: _text,
            lines: 5,
            maxLength: 500,
            error: _problem,
            helper: 'If you want a new time, write which day suits you.',
            onChanged: (_) => _problem == null ? null : setState(() => _problem = null)),
        Small('Only our team reads this. We decide by ${kenyaTime(absence.decidedBy!)}.'),
      ],
    );
  }
}
