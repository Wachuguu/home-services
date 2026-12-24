import 'dart:async';
import 'dart:math';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../jobs/domain/models/job.dart';
import '../../../jobs/presentation/controllers/job_controller.dart';
import '../../data/datasources/payment_remote_ds.dart';
import '../../domain/payment.dart';

/// Pay the agreed price by M-Pesa. What is shown always comes from the server, so closing the app
/// changes nothing. There is no "send again" while M-Pesa has not answered: that could take the money twice.
class PaymentScreen extends ConsumerStatefulWidget {
  final String jobId;
  const PaymentScreen({super.key, required this.jobId});

  @override
  ConsumerState<PaymentScreen> createState() => _PaymentScreenState();
}

class _PaymentScreenState extends ConsumerState<PaymentScreen> {
  final _form = GlobalKey<FormState>();
  late final TextEditingController _phone;
  late final Timer _refresh;
  bool _busy = false;
  bool _otherNumber = false;
  String? _problem;
  bool _lost = false;

  /// Belongs to one charge and number. Used again after a lost answer, so M-Pesa is asked only once.
  ({String use, String key})? _key;

  @override
  void initState() {
    super.initState();
    _phone = TextEditingController(text: localPhone(ref.read(authControllerProvider).valueOrNull?.phoneNumber ?? ''));
    _refresh = Timer.periodic(const Duration(seconds: 3), (_) {
      if (ref.read(paymentsProvider(widget.jobId)).valueOrNull?.newest?.isOpen ?? false) ref.invalidate(paymentsProvider(widget.jobId));
    });
  }

  @override
  void dispose() {
    _refresh.cancel();
    _phone.dispose();
    super.dispose();
  }

  Future<void> _pay(String chargeId, String phone) async {
    if (_busy) return;
    final use = '$chargeId $phone';
    if (_key?.use != use) {
      _key = (use: use, key: [for (var i = 0; i < 16; i++) Random.secure().nextInt(256).toRadixString(16).padLeft(2, '0')].join());
    }
    setState(() {
      _busy = true;
      _problem = null;
      _lost = false;
    });
    try {
      await ref.read(paymentRemoteDsProvider).ask(widget.jobId, chargeId: chargeId, phone: phone, key: _key!.key);
      _key = null;
      _otherNumber = false;
    } on ApiError catch (e) {
      _lost = e.code == null; // no clear answer from the server
      _problem = _lost
          ? 'We do not know if your request arrived. Check your internet and tap Pay again. You are never charged twice.'
          : e.fields.values.firstOrNull ?? e.message;
      if (!_lost) {
        _key = null;
        ref.invalidate(jobProvider(widget.jobId));
      }
    }
    if (!mounted) return;
    ref.invalidate(paymentsProvider(widget.jobId));
    await ref.read(paymentsProvider(widget.jobId).future).then((_) {}, onError: (_) {});
    if (mounted) setState(() => _busy = false);
  }

  void _lookAtJob() {
    refreshJobs(ref, widget.jobId);
    context.canPop() ? context.pop() : context.go('/jobs/${widget.jobId}');
  }

  @override
  Widget build(BuildContext context) {
    ref.listen(paymentsProvider(widget.jobId), (before, now) {
      if ((before?.valueOrNull?.newest?.isOpen ?? false) && now.valueOrNull?.newest?.isOpen == false) refreshJobs(ref, widget.jobId);
    });
    final jobState = ref.watch(jobProvider(widget.jobId));
    final paymentState = ref.watch(paymentsProvider(widget.jobId));
    final (job, money) = (jobState.valueOrNull, paymentState.valueOrNull);
    if (job == null || money == null) {
      return Scaffold(
        body: ZWaiting(
            title: 'Pay',
            back: 'Back',
            error: jobState.error ?? paymentState.error,
            onRetry: () {
              ref.invalidate(jobProvider(widget.jobId));
              ref.invalidate(paymentsProvider(widget.jobId));
            }),
      );
    }
    final payment = money.newest;
    return Scaffold(
      body: switch (payment?.state) {
        'SENDING' || 'ENTER_PIN' || 'CHECKING' || 'REVIEW' => _waiting(payment!, money),
        'PAID' when money.chargeId == null => _paid(job, payment!, money),
        _ when money.chargeId == null || money.dueKes == null => const ZPage(
            title: 'Nothing to pay', back: 'Back', children: [Text('There is nothing to pay for this job now.')]),
        'FAILED' when payment!.chargeId == money.chargeId && !_otherNumber && !_lost => _failed(job, payment, money),
        _ => _askForMoney(job, money),
      },
    );
  }

  Widget _waiting(Payment payment, PaymentOverview money) {
    final phone = localPhone(payment.phone);
    final (title, text) = switch (payment.state) {
      'SENDING' => ('Sending', 'We are asking M-Pesa to send a message to $phone.'),
      'ENTER_PIN' => ('Check your phone', 'Type your M-Pesa PIN in the message sent to $phone. We’re waiting for M-Pesa to confirm.'),
      'CHECKING' => (
          'We are checking',
          'M-Pesa has not told us the result yet. Do not pay again. You can close the app: we keep asking, and send you an SMS when it is confirmed.'
        ),
      _ => (
          'Our team is checking',
          'Something about this payment does not fit, so a person looks at it. Do not pay again. If we received money that your job does not need, all of it goes back to $phone.'
        ),
    };
    return ZPage(light: true, title: title, bottom: [
      MainButton('Look at my job', onPressed: _lookAtJob)
    ], children: [
      _Picture(payment.state == 'ENTER_PIN' || payment.state == 'SENDING' ? Icons.phonelink_ring_outlined : Icons.hourglass_empty, AppColors.soft, AppColors.green),
      Semantics(liveRegion: true, child: Text(text)),
      if (money.testMode) const _TestMode(),
      const Panel('${Brand.name} will never ask you for your PIN.'),
    ]);
  }

  Widget _failed(Job job, Payment payment, PaymentOverview money) => ZPage(light: true, title: 'You have not been charged', back: 'Back', bottom: [
        MainButton('Try again', busy: _busy, onPressed: () => _pay(money.chargeId!, payment.phone)),
        QuietButton('Use another number', onPressed: () => setState(() => _otherNumber = true)),
      ], children: [
        const _Picture(Icons.priority_high, Color(0xFFF6E0DC), AppColors.problem),
        Semantics(
          liveRegion: true,
          child: Text([
            payment.reason ?? 'M-Pesa could not finish the payment.',
            'Try again, or use another number instead of ${localPhone(payment.phone)}.',
            if (job.work?.change case final change?) 'You can pay until ${kenyaTime(change.answerBy)}.'
            else if (job.payBy != null) '${_name(job)}’s time is saved until ${kenyaTime(job.payBy!)}.',
          ].join(' ')),
        ),
        if (money.testMode) const _TestMode(),
      ]);

  Widget _paid(Job job, Payment payment, PaymentOverview money) => ZPage(light: true, title: job.work == null ? 'You’re booked' : 'Paid', bottom: [
        MainButton('See my job', onPressed: _lookAtJob),
      ], children: [
        const _Picture(Icons.check, AppColors.success, Colors.white),
        Semantics(
            liveRegion: true,
            child: Text('${job.work == null ? '${_name(job)} is coming on ${kenyaTime(job.startsAt)}' : '${_name(job)} knows it and can go on'}. We’re holding your ${kes(payment.amountKes)} until the job is done.')),
        InfoCard([('M-Pesa receipt', payment.receipt ?? 'On its way from M-Pesa')]),
        if (money.testMode) const _TestMode(),
      ]);

  Widget _askForMoney(Job job, PaymentOverview money) {
    final amount = money.dueKes!;
    final name = _name(job);
    final change = job.work?.change;
    return Form(
      key: _form,
      child: ZPage(
        light: true,
        title: change == null ? '$name said yes' : 'Pay for what you agreed',
        subtitle: change == null ? 'Pay now to confirm ${kenyaTime(job.startsAt)}.' : 'Pay before ${kenyaHour(change.answerBy)}. Nothing changes before that.',
        back: 'Back',
        bottom: [
          MainButton('Pay ${kes(amount)}', busy: _busy, onPressed: () {
            if (formIsReady(_form)) _pay(money.chargeId!, Validators.kenyanPhone(_phone.text)!);
          })
        ],
        children: [
          if (_problem != null)
            ZCard(
              child: Semantics(
                liveRegion: true,
                child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 4, children: [
                  Small(_lost ? 'No answer' : 'Not paid', bad: true),
                  Text(_problem!),
                ]),
              ),
            ),
          ZCard(
            child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 10, children: [
              _line(switch (change?.kind) { null => job.title, 'LABOUR' => 'Labour, without the call-out fee', _ => change!.what }, kes(amount)),
              _line('Extra fees', 'None'),
              const Divider(),
              Wrap(alignment: WrapAlignment.spaceBetween, crossAxisAlignment: WrapCrossAlignment.center, children: [
                const Text('You pay', style: TextStyle(fontWeight: FontWeight.w700)),
                Text(kes(amount), style: const TextStyle(fontSize: 28, fontWeight: FontWeight.w800)),
              ]),
            ]),
          ),
          if (money.testMode) const _TestMode(),
          ZField('M-Pesa number', controller: _phone, keyboard: TextInputType.phone, validator: Validators.validatePhone),
          Panel('${Brand.name} holds it. $name is paid after you say the job is done.', title: 'Your money is safe.'),
          const Small('Refunds and problem reports only cover jobs paid in the app. We do not insure damage.'),
        ],
      ),
    );
  }

  static String _name(Job job) => job.providerName?.split(' ').first ?? 'The provider';

  static Widget _line(String name, String value) => Row(children: [Expanded(child: Text(name)), Text(value)]);
}

/// The words below it say the same, so screen readers skip it.
class _Picture extends StatelessWidget {
  const _Picture(this.icon, this.back, this.front);
  final IconData icon;
  final Color back, front;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
        child: Center(
          child: Container(
            width: 126,
            height: 126,
            margin: const EdgeInsets.symmetric(vertical: 16),
            decoration: BoxDecoration(color: back, shape: BoxShape.circle),
            child: Icon(icon, size: 72, color: front),
          ),
        ),
      );
}

class _TestMode extends StatelessWidget {
  const _TestMode();

  @override
  Widget build(BuildContext context) => const Wrap(spacing: 8, runSpacing: 4, crossAxisAlignment: WrapCrossAlignment.center, children: [
        Tag('Test mode', mood: Mood.wait),
        Small('No real money moves.'),
      ]);
}
