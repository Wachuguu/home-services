import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/money.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/data/datasources/auth_remote_ds.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../auth/presentation/widgets/code_page.dart';
import '../price_fields.dart';
import '../provider_data.dart';

/// A provider applies in four small pages (PROV-01). Photos and prices are saved on the way, so leaving loses little.
class ApplyScreen extends ConsumerStatefulWidget {
  const ApplyScreen({super.key});

  @override
  ConsumerState<ApplyScreen> createState() => _ApplyScreenState();
}

class _ApplyScreenState extends ConsumerState<ApplyScreen> {
  static const _photos = {
    'ID_FRONT': ('Front of your ID', 'Clear and easy to read'),
    'ID_BACK': ('Back of your ID', 'Lay it flat, in good light'),
    'SELFIE': ('A photo of your face', 'No hat or sunglasses'),
  };

  final _form = GlobalKey<FormState>();
  final _inputs = PriceInputs();
  final _names = [TextEditingController(), TextEditingController()];
  final _phones = [TextEditingController(), TextEditingController()];
  int _step = 1;
  bool _busy = false;

  /// After a refusal the reason comes first, and the form after a tap.
  bool _again = false;

  @override
  void dispose() {
    _inputs.dispose();
    for (final field in [..._names, ..._phones]) {
      field.dispose();
    }
    super.dispose();
  }

  Future<void> _run(Future<void> Function() step) async {
    setState(() => _busy = true);
    try {
      await step();
    } catch (e) {
      final error = ApiError.from(e);
      if (mounted) showMessage(context, error.fields.values.firstOrNull ?? error.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _addPhoto(String kind) async {
    final photo = await askForPhoto(context, ref);
    if (photo == null) return;
    await _run(() async {
      await sendPhoto(ref.read(dioClientProvider), ApiEndpoints.applicationFiles, photo, query: {'kind': kind});
      ref.invalidate(applicationProvider);
    });
  }

  Future<void> _savePrices() => _run(() async {
        await ref.read(dioClientProvider).put(ApiEndpoints.myPrices, data: {'prices': _inputs.body});
        if (mounted) setState(() => _step = 3);
      });

  Future<void> _send() => _run(() async {
        final user = ref.read(authControllerProvider).valueOrNull;
        if (user != null && !user.phoneVerified) {
          final server = ref.read(authRemoteDsProvider);
          await server.sendPhoneCode();
          if (!mounted) return;
          final verified = await askForCode(context,
              subtitle: 'We sent 6 numbers to ${localPhone(user.phoneNumber)}',
              why: 'This stops fake accounts, and people who were removed from coming back. You do it only once.',
              button: 'Send my application',
              onCode: server.verifyPhone,
              onSendAgain: server.sendPhoneCode);
          if (!verified) return;
        }
        await ref.read(dioClientProvider).post(ApiEndpoints.application, data: {
          'services': _inputs.body,
          'referees': [
            for (var i = 0; i < 2; i++) {'name': _names[i].text.trim(), 'phoneNumber': _phones[i].text.trim()}
          ],
        });
        _again = false;
        ref.invalidate(applicationProvider);
        await ref.read(authControllerProvider.notifier).updateProfile();
      });

  void _leave() => context.canPop() ? context.pop() : context.go('/');

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(applicationProvider);
    final mine = state.valueOrNull;
    if (mine == null) {
      return Scaffold(
          body: ZWaiting(title: 'My application', back: 'Back', error: state.error, onRetry: () => ref.invalidate(applicationProvider)));
    }
    return Scaffold(
      body: switch (mine.status) {
        'PENDING' => ZPage(
              title: 'We are checking',
              subtitle: 'Your application has arrived',
              back: 'Back',
              onRefresh: () => ref.refresh(applicationProvider.future),
              children: const [
                Panel('We compare your ID with your photo and call both people. You find the answer on this page.', title: 'What happens now?'),
                Small('You can still change your prices.'),
              ]),
        'APPROVED' => ZPage(title: 'You are approved', subtitle: 'Clients can find and ask you', back: 'Back', children: [
              LinkCard('My prices', 'You are listed for everything with a price', onTap: () => context.push('/prices')),
            ]),
        'REJECTED' when !_again => ZPage(title: 'Not approved yet', back: 'Back', bottom: [
              MainButton('Correct it and send again', onPressed: () => setState(() => _again = true)),
            ], children: [
              Panel(mine.reason ?? 'Please check your photos and details.', title: 'Why?'),
            ]),
        _ => _stepPage(mine.photos),
      },
    );
  }

  Widget _stepPage(Set<String> photos) {
    final prices = ref.watch(pricesProvider);
    Widget page(String title, {required List<Widget> bottom, required List<Widget> children}) => ZPage(
          key: ValueKey(_step), // each step starts at the top
          title: title,
          subtitle: 'Step $_step of 4',
          back: _step == 1 ? 'Save and leave' : 'Back',
          onBack: _step == 1 ? _leave : () => setState(() => _step--),
          bottom: bottom,
          children: [
            LinearProgressIndicator(
                value: _step / 4, minHeight: 8, borderRadius: BorderRadius.circular(4), color: AppColors.green, backgroundColor: AppColors.border),
            ...children,
          ],
        );

    switch (_step) {
      case 1:
        final missing = _photos.length - photos.length;
        return page('Show us who you are', bottom: [
          MainButton('Next: services and prices', busy: _busy, onPressed: missing > 0 ? null : () => setState(() => _step = 2)),
          if (missing > 0) Small('Add the $missing missing ${missing == 1 ? 'photo' : 'photos'} to go on.', center: true),
        ], children: [
          for (final MapEntry(key: kind, value: (title, text)) in _photos.entries)
            ZCard(
              selected: false,
              onTap: _busy ? null : () => _addPhoto(kind),
              child: Row(spacing: 12, children: [
                Icon(photos.contains(kind) ? Icons.check : Icons.photo_camera_outlined,
                    size: 28, color: photos.contains(kind) ? AppColors.success : AppColors.teal),
                Expanded(
                  child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                    Text(title, style: const TextStyle(fontWeight: FontWeight.w700)),
                    Small(photos.contains(kind) ? 'Saved' : text),
                  ]),
                ),
                Text(photos.contains(kind) ? 'Change' : 'Add', style: const TextStyle(fontWeight: FontWeight.w700, color: AppColors.teal)),
              ]),
            ),
          const Panel('Only our admins can open these photos, and each time is recorded. '
              'We delete them 7 days after our decision. Clients never see them.'),
        ]);
      case 2:
        return page('What do you offer?', bottom: [
          MainButton('Next: two people we can call', busy: _busy, onPressed: _inputs.valid && _inputs.body.isNotEmpty ? _savePrices : null),
        ], children: [
          const Text('Write a price for the work you want. Leave the rest empty.'),
          ...prices.when(
            skipLoadingOnRefresh: true,
            loading: () => const [Loading()],
            error: (e, _) => [TryAgain(error: e, onRetry: () => ref.invalidate(pricesProvider))],
            data: (lines) => [PriceFields(lines: lines, inputs: _inputs, onChanged: () => setState(() {}))],
          ),
        ]);
      case 3:
        return Form(
          key: _form,
          child: page('Who knows your work?', bottom: [
            MainButton('Next: check and send', onPressed: () {
              if (formIsReady(_form)) setState(() => _step = 4);
            }),
          ], children: [
            const Text('Two people we can call, for example someone you cleaned for. Tell them first.'),
            for (var i = 0; i < 2; i++) ...[
              ZField('Name of person ${i + 1}',
                  controller: _names[i], maxLength: 100, validator: (v) => v!.trim().isEmpty ? 'Write a name.' : null),
              ZField('Phone number of person ${i + 1}',
                  controller: _phones[i], hint: '0712 345 678', keyboard: TextInputType.phone, validator: _checkReferee),
            ],
          ]),
        );
      default:
        return page('Check and send', bottom: [
          MainButton('Send my application', busy: _busy, onPressed: _send),
        ], children: [
          const Text('You cannot change your photos while we check them.'),
          InfoCard([
            ('Photos', '3 of 3'),
            for (final MapEntry(key: line, value: field) in _inputs.fields.entries)
              if (PriceInputs.read(field.text) case final price?) ('${line.service}, ${line.name}', kes(price)),
            for (var i = 0; i < 2; i++) (_names[i].text.trim(), localPhone(_phones[i].text)),
          ]),
        ]);
    }
  }

  String? _checkReferee(String? phone) {
    final problem = Validators.validatePhone(phone);
    if (problem != null) return problem;
    if (Validators.kenyanPhone(phone) == ref.read(authControllerProvider).valueOrNull?.phoneNumber) return 'This is your own number.';
    return Validators.kenyanPhone(_phones[0].text) == Validators.kenyanPhone(_phones[1].text) ? 'Give two different people.' : null;
  }
}
