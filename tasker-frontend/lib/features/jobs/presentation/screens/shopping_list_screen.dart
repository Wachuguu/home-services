import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../shared/widgets/look.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';
import '../widgets/call.dart';

/// What the client buys before the visit. The provider writes it, the client ticks it. No prices anywhere.
class ShoppingListScreen extends ConsumerWidget {
  const ShoppingListScreen({super.key, required this.jobId});
  final String jobId;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final job = ref.watch(jobProvider(jobId));
    final list = ref.watch(shoppingListProvider(jobId));
    if (!job.hasValue || !list.hasValue) {
      return Scaffold(
        body: ZWaiting(
            title: 'Shopping list',
            back: 'Your job',
            error: job.error ?? list.error,
            onRetry: () {
              ref.invalidate(jobProvider(jobId));
              ref.invalidate(shoppingListProvider(jobId));
            }),
      );
    }
    return Scaffold(body: job.value!.clientName == null ? _Write(job: job.value!, list: list.value!) : _Buy(job: job.value!, list: list.value!));
  }
}

/// The warning of the server, with its first sentence in bold.
class _Warning extends StatelessWidget {
  const _Warning(this.text);
  final String text;

  @override
  Widget build(BuildContext context) {
    final end = text.indexOf('. ') + 1;
    return end == 0 ? Panel(text) : Panel(text.substring(end + 1), title: text.substring(0, end));
  }
}

class _Write extends ConsumerStatefulWidget {
  const _Write({required this.job, required this.list});
  final Job job;
  final ShoppingList list;

  @override
  ConsumerState<_Write> createState() => _WriteState();
}

class _WriteState extends ConsumerState<_Write> {
  final _what = TextEditingController(), _howMuch = TextEditingController();
  late List<ShoppingLine> _lines = [...widget.list.lines];
  bool _busy = false, _changed = false;
  String? _whatProblem, _howMuchProblem;

  @override
  void dispose() {
    _what.dispose();
    _howMuch.dispose();
    super.dispose();
  }

  bool get _typing => _what.text.trim().isNotEmpty || _howMuch.text.trim().isNotEmpty;

  /// False when something is still missing.
  bool _add() {
    final (what, howMuch) = (_what.text.trim(), _howMuch.text.trim());
    setState(() {
      _whatProblem = what.isEmpty ? 'Write what to buy.' : null;
      _howMuchProblem = howMuch.isEmpty ? 'Write how much.' : null;
      if (what.isEmpty || howMuch.isEmpty) return;
      _lines = [..._lines, (id: '', name: what, quantity: howMuch, bought: false)];
      _changed = true;
      _what.clear();
      _howMuch.clear();
    });
    return _whatProblem == null && _howMuchProblem == null;
  }

  Future<void> _send() async {
    if (_typing && !_add()) return; // a line that was typed but not added goes along
    setState(() => _busy = true);
    try {
      await ref.read(jobRemoteDsProvider).writeShoppingList(widget.job.id, _lines);
      if (!mounted) return;
      ref.invalidate(shoppingListProvider(widget.job.id));
      _leave();
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _leave() => context.canPop() ? context.pop() : context.go('/jobs/${widget.job.id}');

  Future<void> _back() async {
    if ((_changed || _typing) &&
        !await areYouSure(context, title: 'Leave without sending?', text: 'What you changed on this list is lost.', yes: 'Leave', no: 'Stay here')) {
      return;
    }
    if (mounted) _leave();
  }

  @override
  Widget build(BuildContext context) {
    final contact = ref.watch(contactProvider(widget.job.id)).valueOrNull;
    final name = contact?.name.split(' ').first ?? 'the client';
    final mayWrite = widget.job.steps.contains('WRITE_SHOPPING_LIST');
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (popped, _) => popped ? null : _back(),
      child: ZPage(
        title: 'What must $name buy?',
        subtitle: '${widget.job.title}, ${kenyaTime(widget.job.startsAt)}',
        back: 'Your job',
        onBack: _back,
        bottom: [
          if (mayWrite) MainButton('Send the list to $name', busy: _busy, onPressed: _changed || _typing ? _send : null),
        ],
        children: [
          if (_lines.isNotEmpty)
            ZCard(
              child: Column(children: [
                for (final (i, line) in _lines.indexed) ...[
                  if (i > 0) const Divider(height: 1, color: AppColors.border),
                  Row(children: [
                    Expanded(
                      child: Padding(
                        padding: const EdgeInsets.symmetric(vertical: 6),
                        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                          Text(line.name, style: const TextStyle(fontWeight: FontWeight.w700)),
                          Small(line.bought ? '${line.quantity}, bought' : line.quantity),
                        ]),
                      ),
                    ),
                    if (mayWrite)
                      TextButton(
                        onPressed: _busy
                            ? null
                            : () => setState(() {
                                  _lines = [..._lines]..removeAt(i);
                                  _changed = true;
                                }),
                        child: Text('Remove', semanticsLabel: 'Remove ${line.name}'),
                      ),
                  ]),
                ],
              ]),
            ),
          if (mayWrite) ...[
            Row(crossAxisAlignment: CrossAxisAlignment.start, spacing: 10, children: [
              Expanded(flex: 3, child: ZField('What', controller: _what, maxLength: 100, error: _whatProblem, onChanged: (_) => setState(() => _whatProblem = null))),
              Expanded(flex: 2, child: ZField('How much', controller: _howMuch, maxLength: 40, error: _howMuchProblem, onChanged: (_) => setState(() => _howMuchProblem = null))),
            ]),
            SideButton('Add to the list', onPressed: _busy ? null : _add),
          ],
          _Warning(widget.list.warning),
        ],
      ),
    );
  }
}

class _Buy extends ConsumerStatefulWidget {
  const _Buy({required this.job, required this.list});
  final Job job;
  final ShoppingList list;

  @override
  ConsumerState<_Buy> createState() => _BuyState();
}

class _BuyState extends ConsumerState<_Buy> {
  /// Ticks on their way to the server. Only what the server has is shown afterwards.
  final Map<String, bool> _sending = {};

  Future<void> _tick(ShoppingLine line, bool bought) async {
    final id = widget.job.id;
    setState(() => _sending[line.id] = bought);
    try {
      await ref.read(jobRemoteDsProvider).tick(id, line.id, bought);
      ref.invalidate(shoppingListProvider(id));
      await ref.read(shoppingListProvider(id).future);
    } on ApiError catch (e) {
      if (!mounted) return;
      showMessage(context, e);
      ref.invalidate(shoppingListProvider(id)); // the provider may have changed the list
    } finally {
      if (mounted) setState(() => _sending.remove(line.id));
    }
  }

  @override
  Widget build(BuildContext context) {
    final job = widget.job;
    final contact = job.mayHaveContact ? ref.watch(contactProvider(job.id)).valueOrNull : null;
    final mayTick = job.steps.contains('TICK_SHOPPING_LIST');
    return ZPage(
      title: 'What to buy',
      subtitle: '${job.providerFirstName} wrote this for: ${job.title}',
      back: 'Your job',
      onBack: () => context.canPop() ? context.pop() : context.go('/jobs/${job.id}'),
      onRefresh: () => ref.refresh(shoppingListProvider(job.id).future),
      bottom: [
        if (contact != null) SideButton('Call ${job.providerFirstName}', onPressed: () => call(context, contact.phone)),
      ],
      children: [
        _Warning(widget.list.warning),
        if (widget.list.lines.isEmpty)
          const Text('There is nothing on the list.')
        else
          ZCard(
            child: Column(children: [
              for (final (i, line) in widget.list.lines.indexed) ...[
                if (i > 0) const Divider(height: 1, color: AppColors.border),
                _line(line, _sending[line.id] ?? line.bought, mayTick && !_sending.containsKey(line.id)),
              ],
            ]),
          ),
        if (mayTick && widget.list.lines.isNotEmpty) Small('Tap what you have. ${job.providerFirstName} sees it too.'),
      ],
    );
  }

  Widget _line(ShoppingLine line, bool bought, bool enabled) => CheckboxListTile(
        value: bought,
        onChanged: enabled ? (on) => _tick(line, on ?? false) : null,
        title: Text(line.name,
            style: bought
                ? const TextStyle(decoration: TextDecoration.lineThrough, color: AppColors.inkSoft)
                : const TextStyle(fontWeight: FontWeight.w700, color: AppColors.ink)),
        subtitle: Small(line.quantity),
        controlAffinity: ListTileControlAffinity.leading,
        contentPadding: EdgeInsets.zero,
      );
}
