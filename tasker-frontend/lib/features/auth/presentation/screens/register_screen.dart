import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/utils/validators.dart';
import '../controllers/auth_controller.dart';
import '../../../../core/network/api_error.dart';
import '../widgets/auth_text_field.dart';
import '../widgets/gradient_button.dart';

/// Sign-up. No SMS code here: clients confirm their phone once, at the first booking.
class RegisterScreen extends ConsumerStatefulWidget {
  const RegisterScreen({super.key});

  @override
  ConsumerState<RegisterScreen> createState() => _RegisterScreenState();
}

class _RegisterScreenState extends ConsumerState<RegisterScreen> {
  final _formKey = GlobalKey<FormState>();
  final _nameController = TextEditingController();
  final _phoneController = TextEditingController();
  final _passwordController = TextEditingController();
  final _confirmPasswordController = TextEditingController();
  
  String _selectedRole = 'CLIENT';
  bool _acceptTerms = false;

  bool _busy = false;
  ApiError? _error;

  Future<void> _register() async {
    if (_busy || !_formKey.currentState!.validate()) return;
    if (!_acceptTerms) {
      setState(() => _error = const ApiError('Please accept the terms and conditions.'));
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(authControllerProvider.notifier).register(
            fullName: _nameController.text.trim(),
            phone: Validators.kenyanPhone(_phoneController.text)!,
            password: _passwordController.text,
            role: _selectedRole,
          );
      TextInput.finishAutofillContext();
    } on ApiError catch (e) {
      if (mounted) setState(() => _error = e);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final fields = _error?.fields ?? const {};
    return Scaffold(
      appBar: AppBar(
        title: const Text('Create Account'),
      ),
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(24.0),
        child: Form(
          key: _formKey,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Expanded(
                    child: _RoleCard(
                      title: 'CLIENT',
                      icon: Icons.person_outline,
                      isSelected: _selectedRole == 'CLIENT',
                      onTap: () => setState(() => _selectedRole = 'CLIENT'),
                    ),
                  ),
                  const SizedBox(width: 16),
                  Expanded(
                    child: _RoleCard(
                      title: 'PROVIDER',
                      icon: Icons.work_outline,
                      isSelected: _selectedRole == 'PROVIDER',
                      onTap: () => setState(() => _selectedRole = 'PROVIDER'),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 32),
              AuthTextField(
                controller: _nameController,
                label: 'Full Name',
                hint: 'John Doe',
                prefixIcon: Icons.badge_outlined,
                validator: (v) => Validators.validateRequired(v, 'Full Name'),
              ),
              const SizedBox(height: 16),
              AuthTextField(
                controller: _phoneController,
                label: 'Phone Number',
                hint: '0712 345 678',
                prefixIcon: Icons.phone_outlined,
                keyboardType: TextInputType.phone,
                validator: Validators.validatePhone,
                errorText: fields['phoneNumber'],
              ),
              const SizedBox(height: 16),
              AuthTextField(
                controller: _passwordController,
                label: 'Password',
                hint: 'At least 10 characters',
                prefixIcon: Icons.lock_outline,
                obscureText: true,
                autofillHints: const [AutofillHints.newPassword],
                validator: Validators.validateNewPassword,
                errorText: fields['password'],
              ),
              const SizedBox(height: 16),
              AuthTextField(
                controller: _confirmPasswordController,
                label: 'Confirm Password',
                hint: 'Re-enter password',
                prefixIcon: Icons.lock_outline,
                obscureText: true,
                validator: (v) => v == _passwordController.text ? null : 'The two passwords are different.',
              ),
              const SizedBox(height: 16),
              CheckboxListTile(
                value: _acceptTerms,
                onChanged: (val) => setState(() => _acceptTerms = val ?? false),
                title: const Text('I accept the Terms and Conditions', style: TextStyle(color: AppColors.textSecondary, fontSize: 14)),
                controlAffinity: ListTileControlAffinity.leading,
                contentPadding: EdgeInsets.zero,
                activeColor: AppColors.primaryBlue,
              ),
              const SizedBox(height: 24),
              if (_error != null && fields.isEmpty) ...[
                Text(_error!.message, style: const TextStyle(color: AppColors.error)),
                const SizedBox(height: 16),
              ],
              GradientButton(
                text: 'Register',
                isLoading: _busy,
                onPressed: _register,
              ),
            ],
          ),
        ),
      ),
    );
  }

  @override
  void dispose() {
    _nameController.dispose();
    _phoneController.dispose();
    _passwordController.dispose();
    _confirmPasswordController.dispose();
    super.dispose();
  }
}

class _RoleCard extends StatelessWidget {
  final String title;
  final IconData icon;
  final bool isSelected;
  final VoidCallback onTap;

  const _RoleCard({
    required this.title,
    required this.icon,
    required this.isSelected,
    required this.onTap,
  });

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      onTap: onTap,
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 200),
        padding: const EdgeInsets.symmetric(vertical: 24),
        decoration: BoxDecoration(
          color: isSelected ? AppColors.backgroundElevated : AppColors.backgroundSurface,
          borderRadius: BorderRadius.circular(16),
          border: Border.all(
            color: isSelected ? AppColors.primaryBlueLight : AppColors.borderSubtle,
            width: isSelected ? 2 : 1,
          ),
          boxShadow: isSelected
              ? [BoxShadow(color: AppColors.primaryBlue.withOpacity(0.3), blurRadius: 12, spreadRadius: 1)]
              : [],
        ),
        child: Column(
          children: [
            Icon(icon, size: 40, color: isSelected ? AppColors.primaryBlueLight : AppColors.textMuted),
            const SizedBox(height: 12),
            Text(
              title,
              style: TextStyle(
                fontWeight: FontWeight.bold,
                color: isSelected ? AppColors.textPrimary : AppColors.textMuted,
              ),
            ),
          ],
        ),
      ),
    );
  }
}
