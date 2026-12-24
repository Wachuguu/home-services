import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../controllers/auth_controller.dart';
import '../widgets/code_page.dart';
import 'reset_password_screen.dart';

/// Phone number and password. A code comes after it only for admins and for logins that look suspicious.
class LoginScreen extends ConsumerStatefulWidget {
  /// [again]: the login ended while someone was busy. Their screen waits underneath.
  const LoginScreen({super.key, this.again = false});

  final bool again;

  @override
  ConsumerState<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends ConsumerState<LoginScreen> {
  final _form = GlobalKey<FormState>();
  final _phone = TextEditingController();
  final _password = TextEditingController();
  bool _busy = false;
  String? _error;

  @override
  void dispose() {
    _phone.dispose();
    _password.dispose();
    super.dispose();
  }

  Future<void> _login() async {
    if (_busy || !formIsReady(_form)) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    final auth = ref.read(authControllerProvider.notifier);
    try {
      final step = await auth.login(Validators.kenyanPhone(_phone.text)!, _password.text);
      TextInput.finishAutofillContext();
      if (step != null && mounted) await _askForCode(auth, step);
    } on ApiError catch (e) {
      if (mounted) setState(() => _error = e.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _askForCode(AuthController auth, CodeStep step) {
    Future<void> check(String code) => auth.loginWithCode(step.challengeId, code);
    if (step.kind == 'SMS_CODE') {
      return askForCode(context,
          subtitle: 'We sent 6 numbers to your phone',
          why: 'This login looks unusual. The code stops someone who only knows your password.',
          button: 'Log in',
          onCode: check);
    }
    return askForCode(context,
        title: 'One more step',
        subtitle: step.setupKey == null ? 'Open your authenticator app' : 'Connect an authenticator app',
        label: '6 numbers from the app',
        setupKey: step.setupKey,
        why: 'Admins can reach every account and all payments, so a password alone is never enough. '
            'You are logged out after 15 minutes without activity.',
        button: 'Log in',
        onCode: check);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: Form(
        key: _form,
        child: AutofillGroup(
          child: ZPage(
            title: widget.again ? 'Please log in again' : 'Welcome back',
            subtitle: widget.again ? 'Nothing you typed is lost.' : null,
            back: widget.again ? null : 'Back',
            bottom: [
              MainButton('Log in', busy: _busy, onPressed: _login),
              if (widget.again)
                QuietButton('Use another account', onPressed: () => ref.read(authControllerProvider.notifier).logout())
              else ...[
                QuietButton('Make an account', onPressed: () => context.push('/register')),
                QuietButton('See services without an account', onPressed: () => context.go('/client-home')),
              ],
            ],
            children: [
              ZField('Phone number',
                  controller: _phone,
                  hint: '0712 345 678',
                  keyboard: TextInputType.phone,
                  autofill: const [AutofillHints.username, AutofillHints.telephoneNumber],
                  validator: Validators.validatePhone),
              ZField('Password',
                  controller: _password,
                  secret: true,
                  autofill: const [AutofillHints.password],
                  error: _error,
                  validator: (v) => Validators.validateRequired(v, 'Password')),
              Align(
                alignment: Alignment.centerLeft,
                child: QuietButton('Forgot your password?',
                    onPressed: () => Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => const ResetPasswordScreen()))),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
