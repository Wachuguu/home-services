import 'dart:async';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../app/theme/app_colors.dart';
import '../../core/network/api_error.dart';
import '../../core/network/dio_client.dart';
import '../../shared/widgets/look.dart';
import '../auth/presentation/controllers/auth_controller.dart';
import '../earnings/earnings.dart';
import '../jobs/presentation/controllers/job_controller.dart';

// Everything here is only for the demo (Demo.on).

typedef DemoSms = ({int id, String text});

/// Around every page: the small line, and the pretend SMS of this visitor.
class DemoFrame extends ConsumerStatefulWidget {
  const DemoFrame({super.key, required this.child});
  final Widget child;

  @override
  ConsumerState<DemoFrame> createState() => _DemoFrameState();
}

class _DemoFrameState extends ConsumerState<DemoFrame> {
  late final Timer _look;
  bool _asking = false;
  int _seen = 0;
  DemoSms? _sms;

  @override
  void initState() {
    super.initState();
    _look = Timer.periodic(const Duration(seconds: 3), (_) => _ask());
  }

  @override
  void dispose() {
    _look.cancel();
    super.dispose();
  }

  Future<void> _ask() async {
    final person = ref.read(userIdProvider);
    if (_asking || person == null || WidgetsBinding.instance.lifecycleState == AppLifecycleState.paused) return;
    _asking = true;
    try {
      final all = (await ref.read(dioClientProvider).get('demo/messages')).data as List;
      if (!mounted || all.isEmpty || person != ref.read(userIdProvider)) return;
      final DemoSms newest = (id: all.first['id'], text: all.first['text']);
      if (newest.id == _seen) return;
      setState(() {
        _seen = newest.id;
        _sms = newest;
      });
      // Something happened on the other side, so show it now.
      ref.invalidate(myJobsProvider);
      ref.invalidate(requestsProvider);
      ref.invalidate(jobProvider);
      ref.invalidate(earningsProvider);
    } catch (_) {
      // The next look comes soon.
    } finally {
      _asking = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    ref.listen(userIdProvider, (_, __) => setState(() => _sms = null));
    final page = MediaQuery.of(context);
    return Material(
      color: AppColors.teal,
      child: Column(children: [
        if (_sms case final sms?)
          SafeArea(
            bottom: false,
            child: Container(
              width: double.infinity,
              color: AppColors.soft,
              padding: const EdgeInsets.fromLTRB(16, 4, 4, 4),
              child: Row(children: [
                const Icon(Icons.sms_outlined, size: 20, color: AppColors.teal),
                const SizedBox(width: 10),
                Expanded(
                  child: Semantics(
                    liveRegion: true,
                    child: Text('Pretend SMS: ${sms.text}', maxLines: 4, overflow: TextOverflow.ellipsis, style: const TextStyle(fontSize: 15, color: AppColors.ink)),
                  ),
                ),
                IconButton(onPressed: () => setState(() => _sms = null), icon: const Icon(Icons.close, semanticLabel: 'Close the SMS')),
              ]),
            ),
          ),
        Expanded(child: MediaQuery(data: page.removePadding(removeBottom: true, removeTop: _sms != null), 
              // A box of its own. Otherwise the page hides the SMS above it from screen readers.
              child: Semantics(container: true, child: widget.child))),
        SafeArea(
          top: false,
          child: Padding(
            padding: const EdgeInsets.symmetric(vertical: 3),
            child: Text('Demo. No real money.', textAlign: TextAlign.center, style: const TextStyle(fontSize: 13, color: Colors.white)),
          ),
        ),
      ]),
    );
  }
}

/// "Try as a client" and "Try as a worker".
class DemoStart extends ConsumerStatefulWidget {
  const DemoStart({super.key});

  @override
  ConsumerState<DemoStart> createState() => _DemoStartState();
}

class _DemoStartState extends ConsumerState<DemoStart> {
  bool _busy = false, _slow = false;

  Future<void> _start(String as) async {
    setState(() => _busy = true);
    final slow = Timer(const Duration(seconds: 4), () => mounted ? setState(() => _slow = true) : null);
    try {
      await ref.read(authControllerProvider.notifier).startDemo(as);
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
    } finally {
      slow.cancel();
      if (mounted) setState(() => _busy = _slow = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final shape = RoundedRectangleBorder(borderRadius: BorderRadius.circular(8));
    const words = TextStyle(fontFamily: 'Plus Jakarta Sans', fontSize: 17, fontWeight: FontWeight.w700);
    return Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 10, children: [
      FilledButton(
        onPressed: _busy ? null : () => _start('CLIENT'),
        style: FilledButton.styleFrom(
            minimumSize: const Size.fromHeight(56), backgroundColor: Colors.white, foregroundColor: AppColors.teal, disabledBackgroundColor: AppColors.onTeal, shape: shape, textStyle: words),
        child: const Text('Try as a client'),
      ),
      OutlinedButton(
        onPressed: _busy ? null : () => _start('WORKER'),
        style: OutlinedButton.styleFrom(
            minimumSize: const Size.fromHeight(56), foregroundColor: Colors.white, disabledForegroundColor: AppColors.onTeal, side: const BorderSide(color: AppColors.onTeal), shape: shape, textStyle: words),
        child: const Text('Try as a worker'),
      ),
      Text(
          _slow
              ? 'The demo was asleep and is waking up. This can take a few minutes.'
              : _busy
                  ? 'One moment...'
                  : 'You get a made-up account. The other person is pretend and answers by itself.',
          textAlign: TextAlign.center,
          style: const TextStyle(fontSize: 15, color: AppColors.onTeal)),
    ]);
  }
}

/// A drawing in place of a photo, so nobody's own photos are used.
Future<Uint8List> demoPhoto() async {
  final drawing = ui.PictureRecorder();
  final canvas = Canvas(drawing);
  void box(Color color, double x, double y, double w, double h) => canvas.drawRect(Rect.fromLTWH(x, y, w, h), Paint()..color = color);
  box(AppColors.soft, 0, 0, 240, 180);
  box(AppColors.border, 0, 130, 240, 50);
  box(AppColors.card, 30, 25, 65, 60);
  box(AppColors.teal, 125, 85, 90, 45);
  final image = await drawing.endRecording().toImage(240, 180);
  return (await image.toByteData(format: ui.ImageByteFormat.png))!.buffer.asUint8List();
}
