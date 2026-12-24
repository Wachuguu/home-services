import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../provider/presentation/provider_data.dart' show PriceInputs, ask;

typedef Setting = ({String key, String name, int value, int start, int lowest, int highest});

final _settingsProvider = FutureProvider.autoDispose<List<Setting>>((ref) async {
  ref.watch(userIdProvider);
  final answer = await ask(() => ref.read(dioClientProvider).get(ApiEndpoints.adminSettings));
  return [
    for (final s in answer.data)
      (key: s['key'], name: s['description'], value: s['value'], start: s['startingValue'], lowest: s['lowest'], highest: s['highest'])
  ];
});

/// Every number an admin can change without new code (ADM-03).
class NumbersScreen extends ConsumerWidget {
  const NumbersScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) => ZPage(
        title: 'Numbers',
        subtitle: 'Each change is recorded with your name',
        onRefresh: () => ref.refresh(_settingsProvider.future),
        children: ref.watch(_settingsProvider).when(
              skipLoadingOnRefresh: true,
              loading: () => const [Loading()],
              error: (e, _) => [TryAgain(error: e, onRetry: () => ref.invalidate(_settingsProvider))],
              data: (all) => [
                for (final setting in all)
                  LinkCard(setting.name, 'Now ${setting.value}',
                      onTap: () => Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => _ChangeNumber(setting)))),
              ],
            ),
      );
}

class _ChangeNumber extends ConsumerStatefulWidget {
  const _ChangeNumber(this.setting);
  final Setting setting;

  @override
  ConsumerState<_ChangeNumber> createState() => _ChangeNumberState();
}

class _ChangeNumberState extends ConsumerState<_ChangeNumber> {
  final _form = GlobalKey<FormState>();
  late final _value = TextEditingController(text: '${widget.setting.value}');
  final _reason = TextEditingController();
  bool _busy = false;

  @override
  void dispose() {
    _value.dispose();
    _reason.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (!formIsReady(_form)) return;
    setState(() => _busy = true);
    try {
      await ask(() => ref.read(dioClientProvider).patch(ApiEndpoints.adminSettings,
          data: {'key': widget.setting.key, 'value': PriceInputs.read(_value.text), 'reason': _reason.text.trim()}));
      ref.invalidate(_settingsProvider);
      if (!mounted) return;
      showMessage(context, 'Changed.');
      Navigator.of(context).pop();
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e.fields.values.firstOrNull ?? e.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final s = widget.setting;
    final value = PriceInputs.read(_value.text);
    final changed = value != null && value != s.value;
    return Scaffold(
      body: Form(
        key: _form,
        child: ZPage(
          title: s.name,
          back: 'Numbers',
          onBack: () => Navigator.of(context).pop(),
          bottom: [
            MainButton(changed ? 'Change it to $value' : 'Change it', busy: _busy, onPressed: changed ? _save : null),
            QuietButton('Keep ${s.value}', onPressed: () => Navigator.of(context).pop()),
          ],
          children: [
            BigNumber(name: 'Now', value: '${s.value}', text: 'It started at ${s.start}'),
            ZField('New number',
                controller: _value,
                keyboard: TextInputType.number,
                helper: 'Between ${s.lowest} and ${s.highest}',
                onChanged: (_) => setState(() {}),
                validator: (v) {
                  final n = PriceInputs.read(v!);
                  return n == null || n < s.lowest || n > s.highest ? 'Choose from ${s.lowest} to ${s.highest}.' : null;
                }),
            ZField('Why?', controller: _reason, maxLength: 500, validator: (v) => v!.trim().isEmpty ? 'Write the reason.' : null),
            const Panel('Prices, commission and fees on jobs already agreed stay as they were.', title: 'Good to know.'),
          ],
        ),
      ),
    );
  }
}
