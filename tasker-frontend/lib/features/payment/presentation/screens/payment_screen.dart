import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/app_scaffold.dart';
import '../../../../shared/widgets/try_again.dart';
import '../../../../shared/widgets/gradient_app_bar.dart';
import '../../../auth/presentation/widgets/auth_text_field.dart';
import '../../../auth/presentation/widgets/gradient_button.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../jobs/presentation/controllers/job_controller.dart';
import '../../data/datasources/payment_remote_ds.dart';
import '../widgets/mpesa_prompt_dialog.dart';

class PaymentScreen extends ConsumerStatefulWidget {
  final String jobId;
  const PaymentScreen({super.key, required this.jobId});

  @override
  ConsumerState<PaymentScreen> createState() => _PaymentScreenState();
}

class _PaymentScreenState extends ConsumerState<PaymentScreen> {
  late final _phoneController = TextEditingController(text: ref.read(authControllerProvider).value?.phoneNumber);
  bool _isProcessing = false;

  /// A refusal is shown as a refusal. Only a sent prompt says "Check your phone".
  Future<void> _pay(int amount) async {
    setState(() => _isProcessing = true);
    try {
      await ref.read(paymentRemoteDsProvider).askForPayment(widget.jobId, _phoneController.text.trim());
      if (!mounted) return;
      await showModalBottomSheet(
        context: context,
        isDismissible: false,
        backgroundColor: Colors.transparent,
        builder: (ctx) => MpesaPromptDialog(amount: amount),
      );
      ref.invalidate(jobProvider(widget.jobId));
      if (mounted) context.pop();
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e.fields.values.firstOrNull ?? e.message);
    } finally {
      if (mounted) setState(() => _isProcessing = false);
    }
  }

  @override
  void dispose() {
    _phoneController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final jobAsync = ref.watch(jobProvider(widget.jobId));

    return AppScaffold(
      appBar: const GradientAppBar(title: 'Payment'),
      body: jobAsync.when(
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (e, _) => TryAgain(error: e, onRetry: () => ref.invalidate(jobProvider(widget.jobId))),
        data: (job) {
          final amount = job.priceKes;
          if (amount == null || !job.steps.contains('PAY')) {
            return const Center(child: Text('There is nothing to pay for this job now.'));
          }
          return SingleChildScrollView(
            padding: const EdgeInsets.all(24),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                // Job info summary
                Container(
                  padding: const EdgeInsets.all(16),
                  decoration: BoxDecoration(
                    color: AppColors.backgroundElevated,
                    borderRadius: BorderRadius.circular(16),
                    border: Border.all(color: AppColors.borderSubtle),
                  ),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(job.title,
                          style: const TextStyle(
                              fontWeight: FontWeight.w600, fontSize: 16)),
                      const SizedBox(height: 4),
                      Text(kenyaTime(job.startsAt),
                          style: const TextStyle(
                              color: AppColors.textMuted, fontSize: 13)),
                    ],
                  ),
                ),
                const SizedBox(height: 24),

                // Amount card
                Container(
                  padding: const EdgeInsets.all(24),
                  decoration: BoxDecoration(
                    color: AppColors.backgroundSurface,
                    borderRadius: BorderRadius.circular(16),
                    border: Border.all(
                        color: AppColors.mPesaGreen.withOpacity(0.5)),
                  ),
                  child: Column(
                    children: [
                      const Text('Total Amount',
                          style: TextStyle(color: AppColors.textMuted)),
                      const SizedBox(height: 8),
                      Text(
                        kes(amount),
                        style: const TextStyle(
                            fontSize: 32,
                            fontWeight: FontWeight.bold,
                            color: AppColors.textPrimary),
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 32),

                // Phone input
                AuthTextField(
                  controller: _phoneController,
                  label: 'M-Pesa Number',
                  hint: '254...',
                  prefixIcon: Icons.phone,
                  keyboardType: TextInputType.phone,
                ),
                const SizedBox(height: 32),

                // Pay button
                GradientButton(
                  text: 'Pay ${kes(amount)}',
                  gradient: const LinearGradient(
                      colors: [AppColors.mPesaGreen, Color(0xFF007A3B)]),
                  isLoading: _isProcessing,
                  onPressed: () => _pay(amount),
                ),
              ],
            ),
          );
        },
      ),
    );
  }
}
