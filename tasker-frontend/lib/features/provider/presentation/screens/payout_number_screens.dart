import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/presentation/widgets/code_page.dart';
import '../../../earnings/earnings.dart';
import '../provider_data.dart' show ask;

void _leave(BuildContext context) => context.canPop() ? context.pop() : context.go('/');

/// Another M-Pesa number for the earnings: password, and a code to the old number (ACC-03).
class PayoutNumberScreen extends ConsumerStatefulWidget {
  const PayoutNumberScreen({super.key});

  @override
  ConsumerState<PayoutNumberScreen> createState() => _PayoutNumberScreenState();
}

class _PayoutNumberScreenState extends ConsumerState<PayoutNumberScreen> {
  final _form = GlobalKey<FormState>();
  final _phone = TextEditingController(), _password = TextEditingController();
  bool _busy = false;

  @override
  void dispose() {
    _phone.dispose();
    _password.dispose();
    super.dispose();
  }

  Future<void> _put([String? code]) => ask(() => ref
      .read(dioClientProvider)
      .put(ApiEndpoints.payoutNumber, data: {'phoneNumber': _phone.text.trim(), 'password': _password.text, if (code != null) 'code': code}));

  Future<void> _send(Earnings now) async {
    if (!formIsReady(_form)) return;
    setState(() => _busy = true);
    try {
      await _put();
      if (!mounted) return;
      final done = await askForCode(context,
          subtitle: 'We sent 6 numbers to ${now.payoutNumber}',
          why: 'This stops a thief from sending your money to another phone.',
          button: 'Use the new number',
          onCode: _put,
          onSendAgain: _put);
      if (!done || !mounted) return;
      ref.invalidate(earningsProvider);
      showMessage(context, 'Saved. Payments pause until ${kenyaSoon(DateTime.now().add(Duration(hours: now.newNumberHours)))}.');
      _leave(context);
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e.fields.values.firstOrNull ?? e);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(earningsProvider);
    final now = state.valueOrNull;
    if (now == null) return Scaffold(body: ZWaiting(title: 'M-Pesa number', back: 'Me', error: state.error, onRetry: () => ref.invalidate(earningsProvider)));
    return Scaffold(
      body: Form(
        key: _form,
        child: ZPage(title: 'New M-Pesa number', back: 'Me', bottom: [
          MainButton('Send code to ${now.payoutNumber}', busy: _busy, onPressed: () => _send(now)),
          SideButton('I lost that number', onPressed: _busy ? null : () => context.push('/payout-number/lost')),
        ], children: [
          if (now.numberIsChecked) const Panel('Payments wait until then.', title: 'We’re checking your new number.'),
          ZField('M-Pesa number', controller: _phone, hint: '0712 345 678', keyboard: TextInputType.phone, validator: Validators.validatePhone),
          ZField('Password', controller: _password, secret: true, autofill: const [AutofillHints.password], validator: (v) => v!.isEmpty ? 'Write your password.' : null),
          Panel('', title: 'Payments pause until ${kenyaSoon(DateTime.now().add(Duration(hours: now.newNumberHours)))}.'),
        ]),
      ),
    );
  }
}

/// Without the old number: an ID photo and a selfie, which an admin compares (A-33).
class LostNumberScreen extends ConsumerStatefulWidget {
  const LostNumberScreen({super.key});

  @override
  ConsumerState<LostNumberScreen> createState() => _LostNumberScreenState();
}

class _LostNumberScreenState extends ConsumerState<LostNumberScreen> {
  final _form = GlobalKey<FormState>();
  final _phone = TextEditingController(), _password = TextEditingController();
  Uint8List? _id, _face;
  bool _busy = false;

  @override
  void dispose() {
    _phone.dispose();
    _password.dispose();
    super.dispose();
  }

  Future<void> _post([String? code]) => ask(() => ref.read(dioClientProvider).post(ApiEndpoints.payoutNumberLost,
      data: FormData.fromMap({
        'phoneNumber': _phone.text.trim(),
        'password': _password.text,
        if (code != null) ...{
          'code': code,
          'idPhoto': MultipartFile.fromBytes(_id!, filename: 'id.jpg'),
          'selfie': MultipartFile.fromBytes(_face!, filename: 'face.jpg'),
        },
      }),
      options: Options(sendTimeout: const Duration(seconds: 90), receiveTimeout: const Duration(seconds: 60))));

  Future<void> _send() async {
    if (!formIsReady(_form)) return;
    setState(() => _busy = true);
    try {
      await _post();
      if (!mounted) return;
      final done = await askForCode(context,
          subtitle: 'We sent 6 numbers to ${localPhone(_phone.text)}',
          why: 'This shows that the new number is yours. We also tell your old number.',
          button: 'Send to our team',
          onCode: _post,
          onSendAgain: _post);
      if (!done || !mounted) return;
      ref.invalidate(earningsProvider);
      showMessage(context, 'Our team compares your photos. Payments wait until then.');
      context.go('/');
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e.fields.values.firstOrNull ?? e);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
        body: Form(
          key: _form,
          child: ZPage(title: 'Show us it’s you', back: 'New M-Pesa number', onBack: () => _leave(context), bottom: [
            MainButton('Send code to the new number', busy: _busy, onPressed: _id == null || _face == null ? null : _send),
          ], children: [
            ZField('New M-Pesa number', controller: _phone, hint: '0712 345 678', keyboard: TextInputType.phone, validator: Validators.validatePhone),
            ZField('Password', controller: _password, secret: true, autofill: const [AutofillHints.password], validator: (v) => v!.isEmpty ? 'Write your password.' : null),
            PhotoCard('Front of your ID', note: 'Clear and easy to read', photo: _id, onPhoto: _busy ? null : (photo) => setState(() => _id = photo)),
            PhotoCard('A photo of your face', note: 'No hat or sunglasses', photo: _face, onPhoto: _busy ? null : (photo) => setState(() => _face = photo)),
            const Small('Only our admins see the photos. We delete them 7 days after the decision.'),
          ]),
        ),
      );
}
