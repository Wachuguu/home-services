import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/photos/photos.dart';
import '../../../../shared/widgets/look.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';
import '../widgets/booking_parts.dart';
import '../widgets/call.dart';

const _kinds = {
  'NOT_FINISHED': ('Not finished', 'What is missing?'),
  'BROKEN': ('Something is broken', 'What is broken?'),
  'CASH': ('Asked me for cash', 'What happened?'),
  'UNSAFE': ('I felt unsafe', 'What happened?'),
  'OTHER': ('Something else', 'What happened?'),
};

/// "What went wrong?" One tap opens the next page.
class ProblemScreen extends ConsumerWidget {
  const ProblemScreen({super.key, required this.jobId});
  final String jobId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(jobProvider(jobId));
    final job = state.valueOrNull;
    if (job == null) {
      return Scaffold(body: ZWaiting(title: 'What went wrong?', back: 'Your job', error: state.error, onRetry: () => ref.invalidate(jobProvider(jobId))));
    }
    void leave() => context.canPop() ? context.pop() : context.go('/jobs/$jobId');
    final all = job.steps.contains('REPORT_PROBLEM');
    return Scaffold(
      body: ZPage(
        title: 'What went wrong?',
        back: 'Your job',
        onBack: leave,
        bottom: [if (!all) const CallUs(text: 'Something else? Call ${Brand.name}')],
        children: [
          for (final MapEntry(key: kind, value: (name, _)) in _kinds.entries)
            if (all || kind == 'UNSAFE' && job.canSayUnsafe)
              Pick(name, chosen: false, onTap: () async {
                final sent = await context.push<bool>('/jobs/$jobId/tell?kind=$kind');
                if (sent == true && context.mounted) leave();
              }),
        ],
      ),
    );
  }
}

/// Words and photos about a problem: a new report with [kind], or more about one that is open. Photos are always optional.
class TellScreen extends ConsumerStatefulWidget {
  const TellScreen({super.key, required this.jobId, this.kind});
  final String jobId;
  final String? kind;

  @override
  ConsumerState<TellScreen> createState() => _TellScreenState();
}

class _TellScreenState extends ConsumerState<TellScreen> {
  final _words = TextEditingController();
  final List<Uint8List> _photos = [];
  bool _busy = false;

  /// The words have arrived, so after a lost connection only the photos are sent again.
  bool _told = false;

  @override
  void dispose() {
    _words.dispose();
    super.dispose();
  }

  void _leave([bool sent = false]) => context.canPop() ? context.pop(sent) : context.go('/jobs/${widget.jobId}');

  Future<void> _send() async {
    setState(() => _busy = true);
    final jobs = ref.read(jobRemoteDsProvider);
    final words = _words.text.trim();
    try {
      if (!_told) {
        if (widget.kind != null) {
          await jobs.reportProblem(widget.jobId, widget.kind!, words);
        } else if (words.isNotEmpty) {
          await jobs.tell(widget.jobId, words: words);
        }
        _told = true;
      }
      while (_photos.isNotEmpty) {
        await jobs.tell(widget.jobId, photo: _photos.first);
        if (!mounted) return;
        setState(() => _photos.removeAt(0));
      }
      if (mounted) _leave(true);
    } on ApiError catch (e) {
      if (mounted) showMessage(context, _told ? 'We have your report, but not every photo. ${e.message}' : e.fields.values.firstOrNull ?? e);
    } finally {
      if (mounted) {
        setState(() => _busy = false);
        refreshJobs(ref, widget.jobId);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(jobProvider(widget.jobId));
    final job = state.valueOrNull;
    if (job == null) {
      return Scaffold(body: ZWaiting(title: 'What happened?', back: 'Back', error: state.error, onRetry: () => ref.invalidate(jobProvider(widget.jobId))));
    }
    final kind = widget.kind;
    // An old link, or somebody decided in the meantime.
    final possible = _told || (kind == null ? job.problem?.canAdd ?? false : kind == 'UNSAFE' ? job.canSayUnsafe : _kinds.containsKey(kind) && job.steps.contains('REPORT_PROBLEM'));
    if (!possible) {
      return Scaffold(body: ZPage(title: 'What happened?', back: 'Back', onBack: _leave, bottom: const [CallUs(main: true)], children: const [Text('You cannot add anything here now.')]));
    }
    return Scaffold(body: kind == 'UNSAFE' ? _unsafe(job) : _page(job, kind));
  }

  Widget _page(Job job, String? kind) {
    final name = job.providerFirstName;
    final isClient = job.clientName != null;
    final private = !isClient || job.problem?.isUnsafe == true;
    final (title, question) = _kinds[kind] ?? ('What happened?', isClient ? 'What happened?' : 'Your side');
    final needed = kind == 'OTHER';
    final ready = _told || (kind == null ? _words.text.trim().isNotEmpty || _photos.isNotEmpty : !needed || _words.text.trim().isNotEmpty);
    return ZPage(
      title: title,
      back: kind == null ? 'Your job' : 'What went wrong?',
      onBack: _leave,
      bottom: [
        MainButton(_told ? 'Send the photos again' : 'Send', busy: _busy, onPressed: ready ? _send : null),
        SideButton('Go back', onPressed: _busy ? null : _leave),
      ],
      children: [
        Panel('', title: private ? 'Only our team sees this.' : '$name sees your words and photos.'),
        if (!_told) ZField(needed || kind == null ? question : '$question (optional)', controller: _words, lines: 4, maxLength: 500, onChanged: (_) => setState(() {})),
        const Text('Photos (optional)', style: TextStyle(fontSize: 15, fontWeight: FontWeight.w700)),
        PhotoRow(
          photos: [for (final photo in _photos) Image.memory(photo, width: 96, height: 96, fit: BoxFit.cover, semanticLabel: 'Your photo')],
          onAdd: _busy || _photos.length >= 5 - (job.problem?.mine.where((it) => it.photoId != null).length ?? 0) ? null : _add,
          onRemove: _busy ? null : (i) => setState(() => _photos.removeAt(i)),
        ),
      ],
    );
  }

  Future<void> _add() async {
    final photo = await askForPhoto(context, ref);
    if (photo != null && mounted) setState(() => _photos.add(photo));
  }

  Widget _unsafe(Job job) => ZPage(
        title: 'Are you safe?',
        back: 'What went wrong?',
        onBack: _leave,
        bottom: [MainButton('Tell our team', busy: _busy, onPressed: _send), const CallUs()],
        children: [
          const Emergency(),
          Fact('Only our team sees this.', [('${job.providerFirstName} is never told.', null)], question: true),
          ZField('What happened? (optional)', controller: _words, lines: 3, maxLength: 500),
        ],
      );
}
