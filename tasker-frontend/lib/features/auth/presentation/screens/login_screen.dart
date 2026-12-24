import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../../../../core/config/brand.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/utils/validators.dart';
import '../controllers/auth_controller.dart';
import '../../../../core/network/api_error.dart';
import '../widgets/auth_text_field.dart';
import '../widgets/code_dialog.dart';
import 'reset_password_screen.dart';

class LoginScreen extends ConsumerStatefulWidget {
  /// [again]: the login ended while someone was busy. Their screen waits underneath.
  const LoginScreen({super.key, this.again = false});

  final bool again;

  @override
  ConsumerState<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends ConsumerState<LoginScreen> {
  final _formKey = GlobalKey<FormState>();
  final _phoneController = TextEditingController();
  final _passwordController = TextEditingController();
  bool _busy = false;
  String? _error;

  Future<void> _login() async {
    if (_busy || !_formKey.currentState!.validate()) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    final auth = ref.read(authControllerProvider.notifier);
    try {
      final challenge = await auth.login(Validators.kenyanPhone(_phoneController.text)!, _passwordController.text);
      TextInput.finishAutofillContext();
      if (challenge != null && mounted) {
        await askForCode(context,
            why: 'This login looks unusual, so we sent a code to your phone. It stops someone who only knows your password.',
            onCode: (code) => auth.loginWithCode(challenge, code));
      }
    } on ApiError catch (e) {
      if (mounted) setState(() => _error = e.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.white,
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(24.0),
          child: AutofillGroup(child: Form(
            key: _formKey,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const SizedBox(height: 40),
                const Text(
                  Brand.name,
                  style: TextStyle(
                    fontSize: 32,
                    fontWeight: FontWeight.bold,
                    color: AppColors.primaryBlue,
                  ),
                ),
                const SizedBox(height: 8),
                const Text(
                  Brand.slogan,
                  style: TextStyle(color: Colors.grey, fontSize: 16),
                ),
                const SizedBox(height: 48),
                if (widget.again) ...[
                  const Text('Please log in again to continue. Nothing you typed is lost.', style: TextStyle(color: Colors.black87)),
                  const SizedBox(height: 24),
                ],
                AuthTextField(
                  controller: _phoneController,
                  label: 'Phone number',
                  hint: '0712 345 678',
                  prefixIcon: Icons.phone_outlined,
                  keyboardType: TextInputType.phone,
                  autofillHints: const [AutofillHints.username, AutofillHints.telephoneNumber],
                  validator: Validators.validatePhone,
                ),
                const SizedBox(height: 16),
                AuthTextField(
                  controller: _passwordController,
                  label: 'Password',
                  hint: 'Enter your password',
                  prefixIcon: Icons.lock_outline,
                  obscureText: true,
                  autofillHints: const [AutofillHints.password],
                  validator: (v) => Validators.validateRequired(v, 'Password'),
                ),
                if (_error != null) ...[
                  const SizedBox(height: 16),
                  Text(_error!, style: const TextStyle(color: AppColors.error)),
                ],
                const SizedBox(height: 32),
                ElevatedButton(
                  onPressed: _busy ? null : _login,
                  style: ElevatedButton.styleFrom(
                    backgroundColor: AppColors.primaryBlue,
                    foregroundColor: Colors.white,
                    padding: const EdgeInsets.symmetric(vertical: 16),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(8),
                    ),
                  ),
                  child: _busy
                      ? const SizedBox(
                          height: 24,
                          width: 24,
                          child: CircularProgressIndicator(color: Colors.white, strokeWidth: 2),
                        )
                      : const Text(
                          'Log In',
                          style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
                        ),
                ),
                const SizedBox(height: 24),
                TextButton(
                  onPressed: () => Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => const ResetPasswordScreen())),
                  child: const Text('Forgot your password?', style: TextStyle(color: AppColors.primaryBlue)),
                ),
                if (widget.again)
                  TextButton(
                    onPressed: () => ref.read(authControllerProvider.notifier).logout(),
                    child: const Text('Use another account', style: TextStyle(color: AppColors.primaryBlue)),
                  )
                else ...[
                  TextButton(
                    onPressed: () => context.push('/register'),
                    child: const Text("Don't have an account? Register", style: TextStyle(color: AppColors.primaryBlue)),
                  ),
                  TextButton(
                    onPressed: () => context.go('/client-home'),
                    child: const Text('See services without an account', style: TextStyle(color: AppColors.primaryBlue)),
                  ),
                ],
              ],
            ),
          )),
        ),
      ),
    );
  }

  @override
  void dispose() {
    _phoneController.dispose();
    _passwordController.dispose();
    super.dispose();
  }
}
