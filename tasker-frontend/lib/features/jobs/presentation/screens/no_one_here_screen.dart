import 'dart:async';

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

/// The provider calls and waits before reporting that nobody opens. It promises no money: only our team decides about that.
class NoOneHereScreen extends ConsumerStatefulWidget {
  const NoOneHereScreen({super.key, required this.jobId});
  final String jobId;

  @override
  ConsumerState<NoOneHereScreen> createState() => _NoOneHereScreenState();
}

class _NoOneHereScreenState extends ConsumerState<NoOneHereScreen> {
  bool _busy = false;
  late final Timer _clock;

  @override
  void initState() {
    super.initState();
    _clock = Timer.periodic(const Duration(seconds: 10), (_) => setState(() {}));
  }

  @override
  void dispose() {
    _clock.cancel();
    super.dispose();
  }

  /// The dialler opens also without a connection. Then the tap is not counted, and we say so.
  Future<void> _call(String phone) async {
    final counted = ref.read(jobRemoteDsProvider).callTapped(widget.jobId).then<ApiError?>((_) => null, onError: (Object e) => ApiError.from(e));
    await call(context, phone);
    final problem = await counted;
    if (!mounted) return;
    if (problem != null) showMessage(context, problem);
    refreshJobs(ref, widget.jobId);
  }

  Future<void> _report() async {
    setState(() => _busy = true);
    try {
      await ref.read(jobRemoteDsProvider).reportNobodyHere(widget.jobId);
      if (mounted) context.canPop() ? context.pop(true) : context.go('/jobs/${widget.jobId}');
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
    } finally {
      if (mounted) {
        setState(() => _busy = false);
        refreshJobs(ref, widget.jobId);
      }
    }
  }

  void _back() => context.canPop() ? context.pop() : context.go('/jobs/${widget.jobId}/arrive');

  @override
  Widget build(BuildContext context) {
    final job = ref.watch(jobProvider(widget.jobId));
    final contact = ref.watch(contactProvider(widget.jobId));
    final absence = job.valueOrNull?.visit?.absence;
    return Scaffold(
      body: absence != null && contact.hasValue && absence.submittedAt == null
          ? _page(absence, contact.value!)
          : job.isLoading || contact.isLoading
              ? ZPage(title: 'No one is here?', back: 'At the door', onBack: _back, children: const [Loading()])
              : ZPage(title: 'No one is here?', back: 'At the door', onBack: _back, children: [
                  if (job.hasError || contact.hasError)
                    TryAgain(
                        error: job.error ?? contact.error!,
                        onRetry: () {
                          ref.invalidate(jobProvider(widget.jobId));
                          ref.invalidate(contactProvider(widget.jobId));
                        })
                  else
                    const Panel('There is nothing to report here now. The page of the job shows what comes next.'),
                ]),
    );
  }

  Widget _page(Absence absence, Contact contact) {
    final name = contact.name.split(' ').first;
    final whole = absence.submitFrom.difference(absence.openedAt);
    var left = absence.submitFrom.difference(DateTime.now());
    if (left > whole) left = whole; // the clock of this phone is slow
    final minutes = left.isNegative ? 0 : (left.inSeconds / 60).ceil();
    final ready = minutes == 0 && absence.callTapped;
    return ZPage(
      title: 'No one is here?',
      subtitle: '$name, ${contact.estate}, ${contact.landmark}',
      back: 'At the door',
      onBack: _back,
      bottom: [
        if (ready) SideButton('Call $name', onPressed: () => _call(contact.phone)) else MainButton('Call $name', onPressed: () => _call(contact.phone)),
        MainButton('Report that no one is here', busy: _busy, onPressed: ready ? _report : null),
        const Small('In danger? Call 999 or 112', center: true),
      ],
      children: [
        BigNumber(
          name: ready ? 'You can report it' : minutes == 0 ? 'You can report it after' : 'You can report it in',
          value: ready ? 'now' : minutes == 0 ? 'one call' : minutes == 1 ? '1 minute' : '$minutes minutes',
          text: 'We sent $name an SMS at ${kenyaHour(absence.openedAt)}.',
        ),
        StepList([
          ('You said that no one is here', kenyaHour(absence.openedAt)),
          ('SMS sent to $name', kenyaHour(absence.openedAt)),
          (absence.callTapped ? 'You called $name' : 'Call $name', null),
          ('Wait until ${kenyaHour(absence.submitFrom)}', null),
        ], now: !absence.callTapped ? 2 : minutes > 0 ? 3 : 4),
        Panel('$name came after all? Go back and enter the start code. Then the work starts as normal.'),
      ],
    );
  }
}
