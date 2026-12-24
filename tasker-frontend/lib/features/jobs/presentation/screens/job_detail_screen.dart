import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/location/location.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../payment/data/datasources/payment_remote_ds.dart';
import '../../../payment/domain/payment.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../controllers/job_controller.dart';
import '../widgets/booking_parts.dart';
import '../widgets/call.dart';
import '../widgets/old_news.dart';

/// One job, for the client and for the provider. The buttons follow [Job.steps] from the server.
class JobDetailScreen extends ConsumerStatefulWidget {
  final String jobId;
  const JobDetailScreen({super.key, required this.jobId});

  @override
  ConsumerState<JobDetailScreen> createState() => _JobDetailScreenState();
}

class _JobDetailScreenState extends ConsumerState<JobDetailScreen> {
  bool _busy = false;
  late final Timer _refresh;

  @override
  void initState() {
    super.initState();
    // While someone is waiting for the other side, look every 20 seconds.
    _refresh = Timer.periodic(const Duration(seconds: 20), (_) {
      final status = ref.read(jobProvider(widget.jobId)).valueOrNull?.status;
      if (const {'REQUESTED', 'ACCEPTED', 'BOOKED', 'ON_THE_WAY'}.contains(status)) ref.invalidate(jobProvider(widget.jobId));
    });
  }

  @override
  void dispose() {
    _refresh.cancel();
    super.dispose();
  }

  /// [leave] is for steps after which the job is no longer this person's business.
  Future<void> _do(Future<void> Function(JobRemoteDs jobs) step, {bool leave = false}) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await step(ref.read(jobRemoteDsProvider));
      if (mounted && leave) context.canPop() ? context.pop() : context.go('/');
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
    } finally {
      if (mounted) setState(() => _busy = false);
      if (mounted) refreshJobs(ref, widget.jobId);
    }
  }

  @override
  Widget build(BuildContext context) {
    final job = ref.watch(jobProvider(widget.jobId));
    return Scaffold(
      body: job.hasValue
          ? _page(job.value!)
          : ZWaiting(title: 'Your job', back: 'Back', error: job.error, onRetry: () => ref.invalidate(jobProvider(widget.jobId))),
    );
  }

  Widget _page(Job job) {
    final id = job.id;
    final (title, subtitle) = _now(job);
    final asked = job.steps.contains('ACCEPT');
    final open = job.questions.where((q) => q.answer == null).toList();
    final isClient = job.clientName != null;
    final code = job.hasCode ? ref.watch(startCodeProvider(id)).valueOrNull : null;
    final contact = job.savedAt == null && job.mayHaveContact ? ref.watch(contactProvider(id)).valueOrNull : null;
    // The provider has something more important to do than calling.
    final atTheDoor = job.steps.contains('SET_OFF') || job.status == 'ON_THE_WAY' && job.steps.contains('ARRIVE');
    final refunds = isClient ? ref.watch(refundsProvider(id)).valueOrNull ?? const <Refund>[] : const <Refund>[];
    return ZPage(
      title: title,
      subtitle: subtitle,
      back: 'Back',
      onRefresh: () => ref.refresh(jobProvider(id).future),
      bottom: [
        if (job.steps.contains('SET_OFF')) MainButton('I’m on my way', busy: _busy, onPressed: () => _setOff(job)),
        if (atTheDoor && !job.steps.contains('SET_OFF')) MainButton('I’m at the door', onPressed: () => context.push('/jobs/$id/arrive')),
        if (contact != null)
          atTheDoor
              ? SideButton('Call ${contact.name.split(' ').first}', onPressed: () => call(context, contact.phone))
              : MainButton('Call ${contact.name.split(' ').first}', onPressed: () => call(context, contact.phone)),
        if (asked) ...[
          const Small('You see the address and phone number after the client pays.'),
          MainButton('Accept${job.youGetKes == null ? '' : ' for ${kes(job.youGetKes!)}'}',
              busy: _busy, onPressed: () => _do((jobs) => jobs.act(id, 'accept'))),
        ],
        if (job.steps.contains('CHOOSE_PROVIDER')) MainButton('Choose who comes', onPressed: () => context.push('/jobs/$id/providers')),
        if (job.steps.contains('PAY')) MainButton('Pay ${kes(job.priceKes ?? 0)}', onPressed: () => context.push('/payment/$id')),
        if (job.steps.contains('DECLINE'))
          SideButton('I can’t do this one', onPressed: _busy ? null : () => _do((jobs) => jobs.act(id, 'decline'), leave: true)),
        if (job.steps.contains('WITHDRAW_REQUEST'))
          SideButton('Ask someone else', onPressed: _busy ? null : () => _do((jobs) => jobs.takeRequestBack(id))),
        if (job.steps.contains('WITHDRAW'))
          QuietButton('I can no longer come', danger: true, onPressed: _busy ? null : () => _leave(job)),
        if (job.steps.contains('CANCEL'))
          QuietButton('Cancel this job', danger: true, onPressed: _busy ? null : () => _cancel(job)),
      ],
      children: [
        if (job.savedAt case final at?) OldNews(at),
        if (code != null)
          BigNumber(name: 'Your start code', value: code, text: 'Give it only when ${job.providerFirstName} is at your door.', spaced: true),
        if (!isClient && job.status == 'BOOKED' && !job.steps.contains('SET_OFF') && job.visit != null && job.savedAt == null)
          Panel(kenyaTime(job.visit!.setOffFrom), title: 'You can set off from:'),
        if (job.visit?.needsPhoto ?? false)
          ZCard(
            strong: true,
            child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 12, children: [
              const Text('We could not see your location at the door. One photo of the work area shows that you came. No people on it.'),
              SideButton('Add a photo of the work area', onPressed: _busy ? null : () => _addWorkArea(job)),
            ]),
          ),
        for (final refund in refunds) Panel(_refundText(refund), title: 'Your refund:'),
        // For the client: what the provider wants to know comes first.
        if (job.steps.contains('ANSWER_QUESTION'))
          for (final question in open)
            _AnswerCard(question: question, onAnswer: (text) => _do((jobs) => jobs.answer(id, question.id, text))),
        if (job.youGetKes != null)
          BigNumber(
              name: 'You get',
              value: kes(job.youGetKes!),
              text: 'Client pays ${kes(job.priceKes!)}. ${Brand.name} keeps ${kes(job.priceKes! - job.youGetKes!)}.'),
        if (job.clientName != null && job.status != 'CANCELLED') _Progress(job: job),
        if (contact != null) ...[
          InfoCard([(isClient ? 'Provider' : 'Client', contact.name), ('Phone', localPhone(contact.phone))]),
          if (!isClient && contact.latitude != null)
            SideButton('Show the place on a map',
                onPressed: () => openOutside(context, Uri.https('www.google.com', '/maps/search/', {'api': '1', 'query': '${contact.latitude},${contact.longitude}'}))),
        ],
        InfoCard([
          if (!asked) ('Job', job.title),
          ('When', kenyaTime(job.startsAt)),
          ('Where', [if ((job.estate ?? contact?.estate) case final estate?) estate, job.area].join(', ')),
          if ((job.landmark ?? contact?.landmark) case final landmark?) ('Landmark', landmark),
          if (job.distanceKm != null) ('Distance', 'About ${job.distanceKm} km'),
          if (job.clientName != null && job.providerName != null && contact == null) ('Provider', job.providerName!),
          if (job.youGetKes == null && job.priceKes != null) (job.pricingType == 'QUOTE' ? 'Call-out fee' : 'Price', kes(job.priceKes!)),
          for (final answer in job.answers) (answer.question, answer.answer),
          for (final question in job.questions)
            if (question.answer != null) (question.text, question.answer!),
        ]),
        if (job.description.isNotEmpty) ZCard(child: SizedBox(width: double.infinity, child: Text(job.description))),
        ..._photos(job),
        if (job.steps.contains('ASK_QUESTION')) ...[
          const Section('Ask before you answer'),
          if (open.isNotEmpty)
            Panel(open.first.text, title: 'Waiting for the client:')
          else if (job.canAsk.isNotEmpty)
            SideButton('Choose a question', onPressed: _busy ? null : () => _askQuestion(job)),
        ],
      ],
    );
  }

  Future<void> _setOff(Job job) => _do((jobs) async => jobs.setOff(job.id, await ref.read(placeFinderProvider)()));

  Future<void> _addWorkArea(Job job) async {
    final photo = await askForPhoto(context, ref);
    if (photo != null) await _do((jobs) => jobs.addWorkAreaPhoto(job.id, photo));
  }

  static String _refundText(Refund refund) {
    final (amount, phone) = (kes(refund.amountKes), localPhone(refund.phone));
    return switch (refund.state) {
      'DONE' => '$amount is back on $phone.${refund.receipt == null ? '' : ' M-Pesa receipt ${refund.receipt}.'}',
      'DELAYED' => 'Sending $amount to $phone takes longer than normal. Our team is on it. You have nothing to do.',
      'SENT' => '$amount is on its way back to $phone.',
      _ => 'We are sending $amount back to $phone.',
    };
  }

  List<Widget> _photos(Job job) {
    final mayChange = job.clientName != null && job.status == 'REQUESTED' && (job.steps.contains('CHOOSE_PROVIDER') || job.steps.contains('WITHDRAW_REQUEST'));
    if (job.photos.isEmpty && !mayChange) return const [];
    return [
      const Section('Photos'),
      PhotoRow(
        photos: [
          for (final (i, photo) in job.photos.indexed) PrivatePhoto('${ApiEndpoints.photos(job.id)}/$photo', label: 'Photo ${i + 1} of the job'),
        ],
        onAdd: mayChange && job.photos.length < 5 && !_busy ? () => _addPhoto(job) : null,
        onRemove: mayChange && !_busy ? (i) => _do((jobs) => jobs.removePhoto(job.id, job.photos[i])) : null,
      ),
    ];
  }

  Future<void> _addPhoto(Job job) async {
    final photo = await askForPhoto(context, ref);
    if (photo != null) await _do((jobs) => jobs.addPhoto(job.id, photo));
  }

  /// What is happening now and what comes next.
  static (String, String?) _now(Job job) => switch (job.status) {
        'REQUESTED' when job.steps.contains('ACCEPT') => (job.title, 'Please answer before ${kenyaTime(job.answerBy!)}'),
        'REQUESTED' when job.askedName != null => (
            'Waiting for ${job.askedName}',
            '${job.askedName} can answer until ${kenyaTime(job.answerBy!)}. You have not paid anything.'
          ),
        'REQUESTED' => ('Choose who comes', 'You have not paid anything.'),
        'ACCEPTED' when job.steps.contains('PAY') => (
            '${job.providerName!.split(' ').first} said yes',
            'Pay before ${kenyaTime(job.payBy!)} to book.'
          ),
        'ACCEPTED' => ('You accepted', 'We tell you as soon as the client has paid. Please do not go before that.'),
        'BOOKED' => (job.clientName != null ? 'You’re booked' : 'Booked and paid', kenyaTime(job.startsAt)),
        'ON_THE_WAY' when job.clientName != null => ('${job.providerFirstName} is on the way', 'Booked for ${kenyaTime(job.startsAt)}'),
        'ON_THE_WAY' => ('You are on the way', 'The client knows. Booked for ${kenyaTime(job.startsAt)}'),
        'IN_PROGRESS' || 'INSPECTING' when job.visit?.arrivedAt != null => (
            job.clientName != null ? '${job.providerFirstName} has arrived' : 'You have started',
            'Started ${kenyaTime(job.visit!.arrivedAt!)}'
          ),
        'CANCELLED' => ('Cancelled', 'Nothing more will happen with this job.'),
        _ => (job.title, null),
      };

  Future<void> _askQuestion(Job job) async {
    final question = await showModalBottomSheet<JobQuestion>(
      context: context,
      shape: const RoundedRectangleBorder(),
      builder: (context) => SafeArea(
        child: ListView(shrinkWrap: true, padding: const EdgeInsets.symmetric(vertical: 12), children: [
          for (final question in job.canAsk) ListTile(title: Text(question.text), onTap: () => Navigator.pop(context, question)),
        ]),
      ),
    );
    if (question != null) await _do((jobs) => jobs.ask(job.id, question.id));
  }

  Future<void> _leave(Job job) async {
    if (await areYouSure(context,
        title: 'You cannot come?', text: job.status == 'ACCEPTED'
            ? 'We tell the client, who then chooses someone else.'
            : 'We tell the client, who gets all the money back and can choose someone else. You are not paid.', yes: 'I cannot come', no: 'Keep this job')) {
      await _do((jobs) => jobs.act(job.id, 'withdraw'), leave: true);
    }
  }

  Future<void> _cancel(Job job) async {
    if (job.status != 'REQUESTED' && job.status != 'ACCEPTED') return _cancelPaid(job);
    if (await areYouSure(context,
        title: 'Cancel this job?', text: 'You have not paid, so it costs nothing.', yes: 'Cancel this job', no: 'Keep my booking')) {
      await _do((jobs) => jobs.cancel(job.id));
    }
  }

  /// The exact amounts first. If the provider sets off in the meantime, the new amounts are shown before anything happens.
  Future<void> _cancelPaid(Job job) async {
    final jobs = ref.read(jobRemoteDsProvider);
    final name = job.providerFirstName;
    setState(() => _busy = true);
    try {
      while (true) {
        final cost = await jobs.cancelCost(job.id);
        if (!mounted) return;
        final back = 'You get ${kes(cost.refundKes)} back to M-Pesa.';
        final sure = await areYouSure(context,
            title: 'Cancel this job?',
            text: cost.feeKes == 0
                ? back
                : cost.adminDecides
                    ? '$name has set off. $back Our team decides who gets the other ${kes(cost.feeKes)}.'
                    : '$name has already set off, so ${kes(cost.feeKes)} goes to $name for the trip. ${cost.refundKes == 0 ? 'You get nothing back.' : back}',
            yes: cost.feeKes == 0 ? 'Cancel this job' : cost.adminDecides ? 'Cancel and let the team decide' : 'Cancel and pay ${kes(cost.feeKes)}',
            no: 'Keep my booking');
        if (!sure) return;
        try {
          await jobs.cancel(job.id, shownRefund: cost.refundKes);
          return;
        } on ApiError catch (e) {
          if (e.code != 'REFUND_CHANGED') rethrow;
          if (mounted) showMessage(context, e);
        }
      }
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
    } finally {
      if (mounted) {
        setState(() => _busy = false);
        refreshJobs(ref, job.id);
        ref.invalidate(refundsProvider(job.id));
      }
    }
  }
}

/// The steps of a job for the client: done, now, and still to come.
class _Progress extends StatelessWidget {
  const _Progress({required this.job});
  final Job job;

  @override
  Widget build(BuildContext context) {
    final name = job.providerFirstName;
    final visit = job.visit;
    final now = switch (job.status) {
      'REQUESTED' => 0,
      'ACCEPTED' => 1,
      'BOOKED' => 2,
      'COMPLETED' => 5,
      'AWAITING_CONFIRMATION' => 4,
      'ON_THE_WAY' => 2,
      _ => 3,
    };
    final times = {if (now == 2) 2: visit?.setOffAt, if (now > 2) 2: visit?.arrivedAt};
    final steps = [
      now > 0 ? '$name said yes' : '$name says yes',
      now > 1 ? 'You paid' : 'You pay',
      job.status == 'ON_THE_WAY' ? 'On the way' : now > 2 ? '$name came' : '$name comes to you',
      'The work',
      'You confirm it’s done'
    ];
    return Column(spacing: 12, children: [
      for (final (i, step) in steps.indexed)
        MergeSemantics(
          child: Row(spacing: 12, children: [
            Container(
              width: 26,
              height: 26,
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                color: i < now ? AppColors.success : i == now ? AppColors.green : AppColors.card,
                border: Border.all(width: 2.5, color: i < now ? AppColors.success : i == now ? AppColors.teal : const Color(0xFFA9B1AD)),
              ),
              child: i < now ? const Icon(Icons.check, size: 16, color: Colors.white, semanticLabel: 'Done') : null,
            ),
            Expanded(
              child: Text(step,
                  style: TextStyle(fontWeight: i == now ? FontWeight.w800 : FontWeight.w400, color: i <= now ? AppColors.ink : AppColors.inkSoft)),
            ),
            if (times[i] case final time?) Small(kenyaTime(time)),
          ]),
        ),
    ]);
  }
}

/// The client answers a ready-made question by tapping a choice, or in a few words.
class _AnswerCard extends StatefulWidget {
  final JobQuestion question;
  final void Function(String answer) onAnswer;
  const _AnswerCard({required this.question, required this.onAnswer});

  @override
  State<_AnswerCard> createState() => _AnswerCardState();
}

class _AnswerCardState extends State<_AnswerCard> {
  final _text = TextEditingController();

  @override
  void dispose() {
    _text.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => ZCard(
        strong: true,
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 12, children: [
          Text('The provider asks: ${widget.question.text}', style: const TextStyle(fontWeight: FontWeight.w700)),
          if (widget.question.choices.isNotEmpty)
            Choices<String>(all: {for (final choice in widget.question.choices) choice: choice}, chosen: null, onChoose: widget.onAnswer)
          else ...[
            ZField('Your answer', controller: _text, maxLength: 300, helper: 'Please leave out phone numbers.'),
            SideButton('Send my answer', onPressed: () => widget.onAnswer(_text.text)),
          ],
        ]),
      );
}
