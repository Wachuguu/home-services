import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../provider/presentation/provider_data.dart' show ask;
import 'admin_home_screen.dart';

final _detailsProvider = FutureProvider.autoDispose.family<Map<String, dynamic>, String>((ref, id) async {
  ref.watch(userIdProvider);
  return (await ask(() => ref.read(dioClientProvider).get('${ApiEndpoints.adminProviders}/$id'))).data;
});

/// An admin compares the ID with the face, calls the referees and decides (ADM-02). The server checks the same again.
class CheckProviderScreen extends ConsumerStatefulWidget {
  const CheckProviderScreen({super.key, required this.providerId});
  final String providerId;

  @override
  ConsumerState<CheckProviderScreen> createState() => _CheckProviderScreenState();
}

class _CheckProviderScreenState extends ConsumerState<CheckProviderScreen> {
  static const _photos = {'ID_FRONT': 'ID front', 'ID_BACK': 'ID back', 'SELFIE': 'Face'};

  final _reason = TextEditingController();

  /// A photo is loaded only after a tap, because every opening is recorded.
  final Set<String> _opened = {};
  bool _compared = false, _called = false, _busy = false;
  String? _reasonError;

  @override
  void dispose() {
    _reason.dispose();
    super.dispose();
  }

  Future<void> _decide(String decision, Map<String, dynamic> body, String done) async {
    if (_reason.text.trim().isEmpty) return setState(() => _reasonError = 'Write the reason.');
    setState(() {
      _busy = true;
      _reasonError = null;
    });
    try {
      await ask(() => ref
          .read(dioClientProvider)
          .post('${ApiEndpoints.adminProviders}/${widget.providerId}/$decision', data: {...body, 'reason': _reason.text.trim()}));
      ref.invalidate(waitingProvidersProvider);
      if (!mounted) return;
      showMessage(context, done);
      context.canPop() ? context.pop() : context.go('/admin');
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e.fields.values.firstOrNull ?? e.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(_detailsProvider(widget.providerId));
    final details = state.valueOrNull;
    if (details == null) {
      return Scaffold(
          body: ZWaiting(
              title: 'Provider', back: 'To do', error: state.error, onRetry: () => ref.invalidate(_detailsProvider(widget.providerId))));
    }
    final person = details['provider'] as Map<String, dynamic>;
    final name = (person['fullName'] as String).split(' ').first;
    final verified = details['phoneVerified'] == true;
    return Scaffold(
      body: ZPage(
        title: person['fullName'],
        subtitle: 'Applied ${kenyaTime(DateTime.parse(person['submittedAt']))}',
        back: 'To do',
        bottom: person['status'] != 'PENDING'
            ? const []
            : [
                MainButton('Approve $name',
                    busy: _busy,
                    onPressed: _compared && _called && verified
                        ? () => _decide('approve', {'idChecked': true, 'refereesCalled': true}, '$name is approved.')
                        : null),
                SideButton('Reject, and show $name the reason', danger: true, onPressed: _busy ? null : () => _decide('reject', {}, '$name is not approved.')),
              ],
        children: [
          Row(spacing: 10, children: [
            for (final MapEntry(key: kind, value: label) in _photos.entries) Expanded(child: _photo(details, kind, label)),
          ]),
          const Small('Each time you open a photo is recorded.'),
          InfoCard([
            ('Phone', '${localPhone(person['phoneNumber'])}\n${verified ? 'Confirmed by SMS' : 'Not confirmed yet'}'),
            for (final service in details['services']) (service['name'], kes(service['priceKes'])),
          ]),
          const Section('Two people to call'),
          for (final referee in details['referees'])
            ZCard(
              child: Row(children: [
                Expanded(child: Text('${referee['name']}\n${localPhone(referee['phoneNumber'])}')),
                QuietButton('Copy number', onPressed: () async {
                  await Clipboard.setData(ClipboardData(text: referee['phoneNumber']));
                  if (context.mounted) showMessage(context, 'Copied.');
                }),
              ]),
            ),
          Tick('I compared the ID with the face photo', value: _compared, onChanged: (on) => setState(() => _compared = on)),
          Tick('I called both people', value: _called, onChanged: (on) => setState(() => _called = on)),
          ZField('Why?', controller: _reason, maxLength: 500, helper: '$name sees this if you reject. Only admins see it if you approve.', error: _reasonError),
        ],
      ),
    );
  }

  Widget _photo(Map<String, dynamic> details, String kind, String label) {
    final there = (details['photos'] as List).contains(kind);
    if (_opened.contains(kind)) {
      return Center(child: PrivatePhoto('${ApiEndpoints.adminProviders}/${widget.providerId}/files/$kind', label: label));
    }
    return Container(
      constraints: const BoxConstraints(minHeight: 96),
      decoration: BoxDecoration(color: AppColors.border, borderRadius: BorderRadius.circular(10)),
      child: Column(mainAxisAlignment: MainAxisAlignment.center, children: [
        Text(label, style: const TextStyle(fontSize: 15)),
        there ? QuietButton('Open', onPressed: () => setState(() => _opened.add(kind))) : const Small('Deleted'),
      ]),
    );
  }
}
