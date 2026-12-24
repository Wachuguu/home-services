import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/location/location.dart';
import '../../../../core/network/api_error.dart';
import '../../../../shared/widgets/look.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';
import '../widgets/call.dart';

/// The provider types the client's start code. It is checked now or not at all: a code is never sent later by itself.
class AtTheDoorScreen extends ConsumerStatefulWidget {
  const AtTheDoorScreen({super.key, required this.jobId});
  final String jobId;

  @override
  ConsumerState<AtTheDoorScreen> createState() => _AtTheDoorScreenState();
}

class _AtTheDoorScreenState extends ConsumerState<AtTheDoorScreen> {
  final _code = TextEditingController();
  bool _busy = false, _noLocation = false, _locked = false;

  /// The question about the location came after "No one is here", not after a code.
  bool _nobody = false;
  String? _problem;

  @override
  void dispose() {
    _code.dispose();
    super.dispose();
  }

  Future<void> _start({bool withoutLocation = false}) async {
    if (_busy) return;
    if (_code.text.length != 4) return setState(() => _problem = 'Enter the 4 digits.');
    setState(() {
      _busy = true;
      _nobody = false;
      _problem = null;
    });
    try {
      final place = await ref.read(placeFinderProvider)();
      await ref.read(jobRemoteDsProvider).arrive(widget.jobId, _code.text, place, withoutLocation: withoutLocation);
      if (mounted) context.canPop() ? context.pop() : context.go('/jobs/${widget.jobId}');
    } on ApiError catch (e) {
      if (!mounted) return;
      setState(() {
        _problem = e.message;
        _noLocation = e.code == 'LOCATION_MISSING';
        _locked = e.code == 'CODE_LOCKED';
      });
    } finally {
      if (mounted) {
        setState(() => _busy = false);
        refreshJobs(ref, widget.jobId);
      }
    }
  }

  Future<void> _nobodyHere(Job job, {bool withoutLocation = false}) async {
    if (_busy) return;
    if (job.visit?.absence == null) {
      setState(() {
        _busy = _nobody = true;
        _problem = null;
      });
      try {
        final place = await ref.read(placeFinderProvider)();
        await ref.read(jobRemoteDsProvider).nobodyHere(job.id, place, withoutLocation: withoutLocation);
        if (mounted) setState(() => _nobody = _noLocation = false);
      } on ApiError catch (e) {
        if (mounted) {
          setState(() {
            _problem = e.message;
            _noLocation = e.code == 'LOCATION_MISSING';
          });
        }
        return;
      } finally {
        if (mounted) {
          setState(() => _busy = false);
          refreshJobs(ref, job.id);
        }
      }
    }
    if (!mounted) return;
    final reported = await context.push<bool>('/jobs/${job.id}/no-one-here') ?? false;
    if (reported && mounted) context.canPop() ? context.pop() : context.go('/jobs/${job.id}');
  }

  @override
  Widget build(BuildContext context) {
    final job = ref.watch(jobProvider(widget.jobId));
    return Scaffold(
      body: job.hasValue
          ? _page(job.value!)
          : ZWaiting(title: 'At the door', back: 'Your job', error: job.error, onRetry: () => ref.invalidate(jobProvider(widget.jobId))),
    );
  }

  Widget _page(Job job) {
    final contact = ref.watch(contactProvider(job.id)).valueOrNull;
    final name = contact?.name.split(' ').first ?? 'the client';
    final locked = _locked || (job.visit?.codeLocked ?? false);
    return ZPage(
      title: 'You are at the job',
      subtitle: contact == null ? job.area : '$name, ${contact.estate}, ${contact.landmark}',
      back: 'Your job',
      bottom: [
        if (_noLocation && (_nobody || !locked)) ...[
          MainButton('Try again', busy: _busy, onPressed: () => _nobody ? _nobodyHere(job) : _start()),
          SideButton('Go on without location',
              onPressed: _busy ? null : () => _nobody ? _nobodyHere(job, withoutLocation: true) : _start(withoutLocation: true)),
        ] else if (!locked)
          MainButton('Start the job', busy: _busy, onPressed: _start),
        if (contact != null) SideButton('Call $name', onPressed: () => call(context, contact.phone)),
        if (job.steps.contains('CLIENT_NOT_AVAILABLE') && !_noLocation && job.visit?.absence?.submittedAt == null)
          QuietButton('No one is here', onPressed: _busy ? null : () => _nobodyHere(job)),
        const Small('In danger? Call 999 or 112', center: true),
      ],
      children: [
        if (locked)
          const Panel('Our team must make a new code for the client. Then enter that one here.', title: 'Too many wrong codes.')
        else ...[
          Section('Ask $name for the start code'),
          _CodeBoxes(controller: _code, bad: _problem != null && !_noLocation && !_nobody, onChanged: () => setState(() => _problem = null)),
          if (_problem != null) Semantics(liveRegion: true, child: Text(_problem!, style: const TextStyle(color: AppColors.problem))),
          const Panel('The code proves that you came, so that you get paid. We check your location now, not all the time.'),
        ],
      ],
    );
  }
}

/// Four boxes to look at, and one real text field on top of them, so that pasting and screen readers work.
class _CodeBoxes extends StatelessWidget {
  const _CodeBoxes({required this.controller, required this.bad, required this.onChanged});
  final TextEditingController controller;
  final bool bad;
  final VoidCallback onChanged;

  @override
  Widget build(BuildContext context) => Stack(alignment: Alignment.center, children: [
        ExcludeSemantics(
          child: Row(spacing: 12, children: [
            for (var i = 0; i < 4; i++)
              Expanded(
                child: Container(
                  height: 76,
                  alignment: Alignment.center,
                  decoration: BoxDecoration(
                    color: AppColors.card,
                    borderRadius: BorderRadius.circular(8),
                    border: Border.all(width: 2, color: bad ? AppColors.problem : i == controller.text.length ? AppColors.teal : AppColors.fieldBorder),
                  ),
                  child: Text(i < controller.text.length ? controller.text[i] : '',
                      textScaler: TextScaler.noScaling, style: const TextStyle(fontSize: 34, fontWeight: FontWeight.w800)),
                ),
              ),
          ]),
        ),
        Positioned.fill(
          child: Opacity(
            opacity: 0,
            alwaysIncludeSemantics: true,
            child: Semantics(
              label: 'Start code, 4 digits',
              child: TextField(
                key: const ValueKey('Start code'),
                controller: controller,
                autofocus: true,
                keyboardType: TextInputType.number,
                inputFormatters: [FilteringTextInputFormatter.digitsOnly, LengthLimitingTextInputFormatter(4)],
                onChanged: (_) => onChanged(),
              ),
            ),
          ),
        ),
      ]);
}
