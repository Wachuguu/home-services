import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/storage/secure_storage_service.dart';
import '../../../../core/utils/validators.dart';
import '../../data/datasources/auth_remote_ds.dart';
import '../widgets/auth_text_field.dart';
import '../widgets/gradient_button.dart';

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
    if (!_formKey.currentState!.validate()) return;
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
      appBar: AppBar(title: const Text('Reset password')),
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(24),
        child: Form(
          key: _formKey,
          child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
            AuthTextField(
              controller: _phone,
              label: 'Phone number',
              hint: '0712 345 678',
              prefixIcon: Icons.phone_outlined,
              keyboardType: TextInputType.phone,
              validator: Validators.validatePhone,
            ),
            if (_codeSent) ...[
              const SizedBox(height: 16),
              const Text('If this number has an account, we have sent a code to it.'),
              const SizedBox(height: 16),
              AuthTextField(
                controller: _code,
                label: 'Code',
                hint: '6 digits',
                prefixIcon: Icons.sms_outlined,
                keyboardType: TextInputType.number,
                autofillHints: const [AutofillHints.oneTimeCode],
                validator: (v) => Validators.validateRequired(v, 'Code'),
              ),
              const SizedBox(height: 16),
              AuthTextField(
                controller: _password,
                label: 'New password',
                hint: 'At least 10 characters',
                prefixIcon: Icons.lock_outline,
                obscureText: true,
                autofillHints: const [AutofillHints.newPassword],
                validator: Validators.validateNewPassword,
                errorText: fields['newPassword'],
              ),
            ],
            if (_error != null && fields.isEmpty) ...[
              const SizedBox(height: 16),
              Text(_error!.message, style: TextStyle(color: Theme.of(context).colorScheme.error)),
            ],
            const SizedBox(height: 24),
            GradientButton(text: _codeSent ? 'Change password' : 'Send code', isLoading: _busy, onPressed: _next),
          ]),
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
