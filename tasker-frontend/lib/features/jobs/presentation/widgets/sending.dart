import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/network/api_error.dart';
import '../../../../shared/widgets/look.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';

/// A page on top of the page of a job that sends one thing and then goes back.
mixin Sending<T extends ConsumerStatefulWidget> on ConsumerState<T> {
  bool busy = false;

  Future<void> send(String jobId, Future<void> Function(JobRemoteDs jobs) step, {String? done}) async {
    if (busy) return;
    setState(() => busy = true);
    try {
      await step(ref.read(jobRemoteDsProvider));
      if (!mounted) return;
      if (done != null) showMessage(context, done);
      leave(jobId);
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e.fields.values.firstOrNull ?? e);
    } finally {
      if (mounted) {
        setState(() => busy = false);
        refreshJobs(ref, jobId);
      }
    }
  }

  void leave(String jobId) => context.canPop() ? context.pop() : context.go('/jobs/$jobId');

  /// The page once the job is there. When [step] is no longer possible, it says so instead.
  Widget whenPossible(String jobId, String title, String step, Widget Function(Job job, String other) page) {
    final job = ref.watch(jobProvider(jobId));
    final value = job.valueOrNull;
    if (value == null) {
      return Scaffold(body: ZWaiting(title: title, back: 'Your job', error: job.error, onRetry: () => ref.invalidate(jobProvider(jobId))));
    }
    if (!value.steps.contains(step)) {
      return Scaffold(
        body: ZPage(title: title, back: 'Your job', onBack: () => leave(jobId), children: const [
          Panel('This is not possible now. The page of the job shows what comes next.'),
        ]),
      );
    }
    final contact = ref.watch(contactProvider(jobId)).valueOrNull;
    return Scaffold(body: page(value, contact?.name.split(' ').first ?? 'the client'));
  }
}
