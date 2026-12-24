import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/storage/secure_storage_service.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../data/datasources/auth_remote_ds.dart';

/// A plain screen until the real one is designed.
class ResetPasswordScreen extends ConsumerStatefulWidget {
  const ResetPasswordScreen({super.key});

  @override
  ConsumerState<ResetPasswordScreen> createState() => _ResetPasswordScreenState();
}

class _ResetPasswordScreenState extends ConsumerState<ResetPasswordScreen> {
  final _formKey = GlobalKey<FormState>();
  final _phone = TextEditingController();
  final _code = TextEditingController();
  final _password = TextEditingController();
  bool _codeSent = false;
  bool _busy = false;
  ApiError? _error;

  Future<void> _next() async {
    if (!formIsReady(_formKey)) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    final server = ref.read(authRemoteDsProvider);
    final phone = Validators.kenyanPhone(_phone.text)!;
    try {
      if (!_codeSent) {
        await server.askForReset(phone);
        if (mounted) setState(() => _codeSent = true);
      } else {
        await server.reset(phone, _code.text.trim(), _password.text, await ref.read(secureStorageProvider).deviceId());
        if (!mounted) return;
        ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('Password changed. Log in with the new one.')));
        Navigator.of(context).pop();
      }
    } catch (e) {
      if (mounted) setState(() => _error = ApiError.from(e));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final fields = _error?.fields ?? const {};
    return Scaffold(
      body: Form(
        key: _formKey,
        child: ZPage(
          title: 'New password',
          subtitle: _codeSent ? 'If this number has an account, we have sent a code to it' : 'We send a code to your phone',
          back: 'Log in',
          onBack: () => Navigator.of(context).pop(),
          bottom: [
            if (_error != null && fields.isEmpty) Small(_error!.message, bad: true),
            MainButton(_codeSent ? 'Change my password' : 'Send me a code', busy: _busy, onPressed: _next),
          ],
          children: [
            ZField('Phone number',
                controller: _phone, hint: '0712 345 678', keyboard: TextInputType.phone, validator: Validators.validatePhone),
            if (_codeSent) ...[
              ZField('Code',
                  controller: _code,
                  keyboard: TextInputType.number,
                  autofill: const [AutofillHints.oneTimeCode],
                  validator: (v) => Validators.validateRequired(v, 'Code')),
              ZField('New password',
                  controller: _password,
                  secret: true,
                  helper: 'At least 10 characters. You can paste it.',
                  autofill: const [AutofillHints.newPassword],
                  error: fields['newPassword'],
                  validator: Validators.validateNewPassword),
            ],
          ],
        ),
      ),
    );
  }

  @override
  void dispose() {
    _phone.dispose();
    _code.dispose();
    _password.dispose();
    super.dispose();
  }
}
