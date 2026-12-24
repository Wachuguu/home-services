import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../controllers/auth_controller.dart';

/// Sign-up. No SMS code here: clients confirm their phone once, at the first booking.
class RegisterScreen extends ConsumerStatefulWidget {
  const RegisterScreen({super.key, this.asProvider = false});
  final bool asProvider;

  @override
  ConsumerState<RegisterScreen> createState() => _RegisterScreenState();
}

class _RegisterScreenState extends ConsumerState<RegisterScreen> {
  final _form = GlobalKey<FormState>();
  final _name = TextEditingController();
  final _phone = TextEditingController();
  final _password = TextEditingController();
  late String _role = widget.asProvider ? 'PROVIDER' : 'CLIENT';
  bool _busy = false;
  ApiError? _error;

  @override
  void dispose() {
    _name.dispose();
    _phone.dispose();
    _password.dispose();
    super.dispose();
  }

  Future<void> _register() async {
    if (_busy || !formIsReady(_form)) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(authControllerProvider.notifier).register(
          fullName: _name.text.trim(), phone: Validators.kenyanPhone(_phone.text)!, password: _password.text, role: _role);
      TextInput.finishAutofillContext();
    } on ApiError catch (e) {
      if (mounted) setState(() => _error = e);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Widget _choice(String role, String title, String text) => Expanded(
        child: Semantics(
          selected: _role == role,
          button: true,
          child: ZCard(
            selected: _role == role,
            onTap: () => setState(() => _role = role),
            child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
              Text(title, style: const TextStyle(fontWeight: FontWeight.w700)),
              Small(text),
            ]),
          ),
        ),
      );

  @override
  Widget build(BuildContext context) {
    final fields = _error?.fields ?? const {};
    return Scaffold(
      body: Form(
        key: _form,
        child: AutofillGroup(
          child: ZPage(
            title: Brand.slogan,
            subtitle: 'Make your ${Brand.name} account',
            back: 'Back',
            bottom: [
              if (_error != null && fields.isEmpty) Small(_error!.message, bad: true),
              MainButton('Make my account', busy: _busy, onPressed: _register),
              QuietButton('I already have an account', onPressed: () => context.push('/login')),
            ],
            children: [
              IntrinsicHeight(
                child: Row(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 10, children: [
                  _choice('CLIENT', 'I need help', 'Book a service'),
                  _choice('PROVIDER', 'I want work', 'More work. More money.'),
                ]),
              ),
              ZField('Your name',
                  controller: _name,
                  autofill: const [AutofillHints.name],
                  maxLength: 100,
                  error: fields['fullName'],
                  validator: (v) => v!.trim().isEmpty ? 'Write your name.' : null),
              ZField('Phone number',
                  controller: _phone,
                  hint: '0712 345 678',
                  keyboard: TextInputType.phone,
                  autofill: const [AutofillHints.telephoneNumber],
                  error: fields['phoneNumber'],
                  validator: Validators.validatePhone),
              ZField('Password',
                  controller: _password,
                  secret: true,
                  helper: 'At least 10 characters. You can paste it.',
                  autofill: const [AutofillHints.newPassword],
                  error: fields['password'],
                  validator: Validators.validateNewPassword),
            ],
          ),
        ),
      ),
    );
  }
}
