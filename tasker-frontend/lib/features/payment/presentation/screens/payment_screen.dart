import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../jobs/presentation/controllers/job_controller.dart';
import '../../data/datasources/payment_remote_ds.dart';

/// Pay the agreed price by M-Pesa. A refusal is shown as a refusal: only a sent request says "Check your phone".
class PaymentScreen extends ConsumerStatefulWidget {
  final String jobId;
  const PaymentScreen({super.key, required this.jobId});

  @override
  ConsumerState<PaymentScreen> createState() => _PaymentScreenState();
}

class _PaymentScreenState extends ConsumerState<PaymentScreen> {
  final _form = GlobalKey<FormState>();
  late final _phone = TextEditingController(text: localPhone(ref.read(authControllerProvider).valueOrNull?.phoneNumber ?? ''));
  bool _busy = false;
  bool _sent = false;
  String? _refused;

  @override
  void dispose() {
    _phone.dispose();
    super.dispose();
  }

  Future<void> _pay() async {
    if (_busy || !formIsReady(_form)) return;
    setState(() {
      _busy = true;
      _refused = null;
    });
    try {
      await ref.read(paymentRemoteDsProvider).askForPayment(widget.jobId, Validators.kenyanPhone(_phone.text)!);
      if (mounted) setState(() => _sent = true);
    } on ApiError catch (e) {
      if (mounted) setState(() => _refused = e.fields.values.firstOrNull ?? e.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _lookAtJob() {
    refreshJobs(ref, widget.jobId);
    context.canPop() ? context.pop() : context.go('/jobs/${widget.jobId}');
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(jobProvider(widget.jobId));
    final job = state.valueOrNull;
    if (job == null) {
      return Scaffold(body: ZWaiting(title: 'Pay', back: 'Back', error: state.error, onRetry: () => ref.invalidate(jobProvider(widget.jobId))));
    }
    if (_sent) {
      return Scaffold(
        body: ZPage(title: 'Check your phone', bottom: [
          MainButton('Look at my booking', onPressed: _lookAtJob),
        ], children: [
          Text('Type your M-Pesa PIN in the message sent to ${_phone.text}. We’re waiting for M-Pesa to confirm.'),
          const Panel('${Brand.name} will never ask you for your PIN.'),
        ]),
      );
    }
    final amount = job.priceKes;
    if (amount == null || !job.steps.contains('PAY')) {
      return const Scaffold(body: ZPage(title: 'Nothing to pay', back: 'Back', children: [Text('There is nothing to pay for this job now.')]));
    }
    final name = job.providerName?.split(' ').first ?? 'The provider';
    return Scaffold(
      body: Form(
        key: _form,
        child: ZPage(
          light: true,
          title: '$name said yes',
          subtitle: 'Pay now to confirm ${kenyaTime(job.startsAt)}.',
          back: 'Back',
          bottom: [MainButton('Pay ${kes(amount)}', busy: _busy, onPressed: _pay)],
          children: [
            if (_refused != null)
              ZCard(
                child: Semantics(
                  liveRegion: true,
                  child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 4, children: [
                    const Small('Not paid', bad: true),
                    Text(_refused!),
                  ]),
                ),
              ),
            ZCard(
              child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 10, children: [
                _line(job.title, kes(amount)),
                _line('Extra fees', 'None'),
                const Divider(),
                Wrap(alignment: WrapAlignment.spaceBetween, crossAxisAlignment: WrapCrossAlignment.center, children: [
                  const Text('You pay', style: TextStyle(fontWeight: FontWeight.w700)),
                  Text(kes(amount), style: const TextStyle(fontSize: 28, fontWeight: FontWeight.w800)),
                ]),
              ]),
            ),
            ZField('M-Pesa number', controller: _phone, keyboard: TextInputType.phone, validator: Validators.validatePhone),
            Panel('${Brand.name} holds it. $name is paid after you say the job is done.', title: 'Your money is safe.'),
            const Small('Refunds and problem reports only cover jobs paid in the app. We do not insure damage.'),
          ],
        ),
      ),
    );
  }

  static Widget _line(String name, String value) => Row(children: [Expanded(child: Text(name)), Text(value)]);
}
