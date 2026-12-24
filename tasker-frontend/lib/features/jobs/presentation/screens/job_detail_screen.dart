import 'dart:async';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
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
import '../widgets/answer_change.dart';
import '../widgets/booking_parts.dart';
import '../widgets/call.dart';
import '../widgets/old_news.dart';
import '../widgets/work_cards.dart';

/// One job, for the client and for the provider. The buttons follow [Job.steps] from the server.
class JobDetailScreen extends ConsumerStatefulWidget {
  final String jobId;
  const JobDetailScreen({super.key, required this.jobId});

  @override
  ConsumerState<JobDetailScreen> createState() => _JobDetailScreenState();
}

class _JobDetailScreenState extends ConsumerState<JobDetailScreen> {
  bool _busy = false;

  /// The photo of the finished work, sent together with "I'm finished".
  Uint8List? _photo;
  late final Timer _refresh;

  @override
  void initState() {
    super.initState();
    // While someone is waiting for the other side, look every 20 seconds.
    _refresh = Timer.periodic(const Duration(seconds: 20), (_) {
      final status = ref.read(jobProvider(widget.jobId)).valueOrNull?.status;
      if (const {'REQUESTED', 'ACCEPTED', 'BOOKED', 'ON_THE_WAY', 'INSPECTING', 'IN_PROGRESS', 'RETURN_DUE', 'AWAITING_CONFIRMATION'}.contains(status)) ref.invalidate(jobProvider(widget.jobId));
    });
  }

  @override
  void dispose() {
    _refresh.cancel();
    super.dispose();
  }

  /// [leave] is for steps after which the job is no longer this person's business.
  /// Returns false when it did not work.
  Future<bool> _do(Future<void> Function(JobRemoteDs jobs) step, {bool leave = false}) async {
    if (_busy) return false;
    setState(() => _busy = true);
    try {
      await step(ref.read(jobRemoteDsProvider));
      if (mounted && leave) context.canPop() ? context.pop() : context.go('/');
      return true;
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
      return false;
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
    final change = job.work?.change;
    if (change != null && !change.sentByMe && change.kind != 'HOURS' && job.savedAt == null) {
      return AnswerChange(job: job, change: change, busy: _busy, run: _do, onCancel: () => _cancel(job));
    }
    final id = job.id;
    final asked = job.steps.contains('ACCEPT');
    final absence = job.visit?.absence;
    final reported = absence?.submittedAt != null;
    final open = job.questions.where((q) => q.answer == null).toList();
    final isClient = job.clientName != null;
    final code = job.hasCode ? ref.watch(startCodeProvider(id)).valueOrNull : null;
    final contact = job.savedAt == null && job.mayHaveContact ? ref.watch(contactProvider(id)).valueOrNull : null;
    // The provider has something more important to do than calling.
    final atTheDoor = job.steps.contains('SET_OFF') || job.isOnTheWay && job.steps.contains('ARRIVE');
    final toAnswer = isClient && reported && !absence!.answered && job.savedAt == null;
    final refunds = isClient ? ref.watch(refundsProvider(id)).valueOrNull ?? const <Refund>[] : const <Refund>[];
    final shopping = job.steps.contains('TICK_SHOPPING_LIST') ? ref.watch(shoppingListProvider(id)).valueOrNull?.lines ?? const [] : const <ShoppingLine>[];
    final other = contact?.name.split(' ').first;
    final (title, subtitle) = _now(job, moneyBack: refunds.isNotEmpty, other: other);
    final name = isClient ? job.providerFirstName : other ?? 'the client';
    final back = job.work?.returnVisit;
    final toFinish = job.steps.contains('FINISH');
    // A question of the other side in the page has its own main button.
    final asksMe = change != null && !change.sentByMe || back?.proposedFor != null && !back!.proposedByMe;
    final writePrice = job.steps.contains('SEND_QUOTE');
    final working = const {'INSPECTING', 'IN_PROGRESS', 'RETURN_DUE'}.contains(job.status) || job.work?.visitOnly == true;
    return ZPage(
      title: title,
      subtitle: subtitle,
      back: 'Back',
      onRefresh: () => ref.refresh(jobProvider(id).future),
      bottom: [
        if (job.steps.contains('SET_OFF')) MainButton('I’m on my way', busy: _busy, onPressed: () => _setOff(job)),
        if (toAnswer) MainButton('Say what happened', onPressed: () => context.push('/jobs/$id/answer')),
        if (atTheDoor && !reported && !job.steps.contains('SET_OFF'))
          MainButton('I’m at the door', onPressed: () => context.push('/jobs/$id/arrive')),
        if (writePrice && change == null) MainButton('Write the price', onPressed: () => context.push('/jobs/$id/price')),
        if (toFinish) ...[
          MainButton('I’m finished', busy: _busy, onPressed: _photo == null ? null : () => _finish(job)),
          Small('${_photo == null ? 'Add the photo first. ' : ''}In danger? Call 999 or 112', center: true),
        ],
        if (contact != null)
          atTheDoor && !reported || toAnswer || toFinish || asksMe || writePrice && change == null
              ? SideButton('Call $other', onPressed: () => call(context, contact.phone))
              : MainButton('Call $other', onPressed: () => call(context, contact.phone)),
        if (atTheDoor && reported) SideButton('I have the start code', onPressed: () => context.push('/jobs/$id/arrive')),
        if (writePrice && change != null) SideButton('Change my price (once)', onPressed: () => context.push('/jobs/$id/price')),
        if (job.steps.contains('MORE_WORK')) SideButton('Ask for more work', onPressed: _busy ? null : () => _do((jobs) => jobs.act(id, 'more-work'))),
        if (job.steps.contains('REPORT_REQUEST')) QuietButton('Report this request', danger: true, onPressed: _busy ? null : () => _reportRequest(job, name)),
        if (job.status == 'RETURN_DUE' && job.steps.contains('PROPOSE_RETURN') && back?.proposedFor == null)
          SideButton('Ask for another time', onPressed: () => context.push('/jobs/$id/return')),
        if (job.steps.contains('NO_PARTS')) QuietButton('I can’t get the parts', danger: true, onPressed: _busy ? null : () => _noParts(job)),
        if (job.steps.contains('NO_SHOW'))
          QuietButton('${job.providerFirstName} did not come', danger: true, onPressed: _busy ? null : () => _noShow(job, contact)),
        if (asked) ...[
          const Small('You see the address and phone number after the client pays.'),
          MainButton('Accept${job.youGetKes == null ? '' : ' for ${kes(job.youGetKes!)}'}',
              busy: _busy, onPressed: () => _do((jobs) => jobs.act(id, 'accept'))),
        ],
        if (job.steps.contains('CHOOSE_PROVIDER')) MainButton('Choose who comes', onPressed: () => context.push('/jobs/$id/providers')),
        if (job.steps.contains('PAY') && change == null) MainButton('Pay ${kes(job.priceKes ?? 0)}', onPressed: () => context.push('/payment/$id')),
        if (job.steps.contains('DECLINE'))
          SideButton('I can’t do this one', onPressed: _busy ? null : () => _do((jobs) => jobs.act(id, 'decline'), leave: true)),
        if (job.steps.contains('WITHDRAW_REQUEST'))
          SideButton('Ask someone else', onPressed: _busy ? null : () => _do((jobs) => jobs.takeRequestBack(id))),
        if (job.steps.contains('WITHDRAW'))
          QuietButton('I can no longer come', danger: true, onPressed: _busy ? null : () => _leave(job)),
        // Without parts the money is the same, and the words fit better.
        if (job.steps.contains('CANCEL') && !job.steps.contains('NO_PARTS'))
          QuietButton('Cancel this job', danger: true, onPressed: _busy ? null : () => _cancel(job)),
      ],
      children: [
        if (job.savedAt case final at?) OldNews(at),
        if (absence != null) ..._absence(job, absence, isClient: isClient, client: other),
        if (code != null)
          BigNumber(name: job.status == 'RETURN_DUE' ? 'Your new start code' : 'Your start code', value: code, text: '${job.status == 'RETURN_DUE' ? 'The old code no longer works. ' : ''}Give it only when ${job.providerFirstName} is at your door.', spaced: true),
        ...workCards(context, job, other: name, busy: _busy, run: _do),
        if (toFinish) PhotoCard('Photo of the finished work', photo: _photo, onPhoto: _busy ? null : (photo) => setState(() => _photo = photo)),
        if (!isClient && (job.status == 'BOOKED' || job.status == 'RETURN_DUE' && !job.isOnTheWay) && !job.steps.contains('SET_OFF') && job.visit != null && job.savedAt == null)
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
        if (job.youGetKes != null && !working)
          BigNumber(
              name: 'You get',
              value: kes(job.youGetKes!),
              text: 'Client pays ${kes(job.wholeKes!)}. ${Brand.name} keeps ${kes(job.wholeKes! - job.youGetKes!)}.'),
        if (job.clientName != null && job.status != 'CANCELLED' && job.status != 'RETURN_DUE' && job.work?.visitOnly != true) _Progress(job: job),
        if (contact != null) ...[
          InfoCard([(isClient ? 'Provider' : 'Client', contact.name), ('Phone', localPhone(contact.phone))]),
          if (!isClient && contact.latitude != null)
            SideButton('Show the place on a map',
                onPressed: () => openOutside(context, Uri.https('www.google.com', '/maps/search/', {'api': '1', 'query': '${contact.latitude},${contact.longitude}'}))),
        ],
        if (job.steps.contains('WRITE_SHOPPING_LIST'))
          LinkCard('Shopping list', 'What ${other ?? 'the client'} must buy for the job', icon: Icons.checklist, onTap: () => context.push('/jobs/$id/shopping-list')),
        if (shopping.isNotEmpty)
          LinkCard('What to buy', 'You have ${shopping.where((line) => line.bought).length} of ${shopping.length}',
              icon: Icons.checklist, onTap: () => context.push('/jobs/$id/shopping-list')),
        InfoCard([
          if (!asked) ('Job', job.title),
          ('When', kenyaTime(job.startsAt)),
          ('Where', [if ((job.estate ?? contact?.estate) case final estate?) estate, job.area].join(', ')),
          if ((job.landmark ?? contact?.landmark) case final landmark?) ('Landmark', landmark),
          if (job.distanceKm != null) ('Distance', 'About ${job.distanceKm} km'),
          if (job.clientName != null && job.providerName != null && contact == null) ('Provider', job.providerName!),
          if (job.youGetKes != null && working) ('You get', kes(job.youGetKes!)),
          if (job.work case Work(labourKes: final labour?, visitOnly: false)) ('Labour, paid', kes(labour)),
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

  /// Nobody opened the door. Who is right, and about the money, only our team decides.
  List<Widget> _absence(Job job, Absence absence, {required bool isClient, String? client}) {
    final name = job.providerFirstName;
    if (isClient) {
      return [
        if (absence.submittedAt == null)
          Panel('Please open the door or call.', title: '$name is at the place and cannot find you.')
        else if (absence.answered)
          Panel('Our team reads it and decides by ${kenyaTime(absence.decidedBy!)}. You get an SMS.', title: 'We have your answer.')
        else
          Panel('Tell us your side before ${kenyaTime(absence.answerBy!)}. Your money is safe until our team has decided.', title: '$name reported that nobody opened.'),
      ];
    }
    if (absence.submittedAt == null) return const [];
    final who = client ?? 'The client';
    return [
      StepList([
        ('You reported it', kenyaTime(absence.submittedAt!)),
        absence.answered ? ('$who answered', null) : ('$who can answer', 'until ${kenyaTime(absence.answerBy!)}'),
        ('Our team decides', 'by ${kenyaTime(absence.decidedBy!)}'),
      ], now: absence.answered ? 2 : 1),
      const Panel('You can leave now. We send you an SMS with the decision.'),
      Panel('$who opens the door now? You can still enter the start code.'),
    ];
  }

  Future<void> _noShow(Job job, Contact? contact) async {
    final name = job.providerFirstName;
    final sure = await askBelow<bool>(context, title: '$name did not come?', build: (context, _) => [
      Text(
          job.visit?.absence != null
              ? '$name says that nobody opened the door. Our team looks at both sides and decides about the money.'
              : job.status == 'RETURN_DUE'
                  ? 'The money for the labour goes back to M-Pesa, and the job ends. Our team decides about the call-out fee of ${kes(job.priceKes!)}.'
              : 'You get all ${kes(job.priceKes ?? 0)} back to M-Pesa, and you can choose someone else. ${contact == null ? '' : 'Have you tried calling?'}',
          style: const TextStyle(fontSize: 17)),
      if (contact != null) MainButton('Call $name', onPressed: () => call(context, contact.phone)),
      if (contact == null)
        MainButton('Wait a little longer', onPressed: () => Navigator.pop(context, false))
      else
        SideButton('Wait a little longer', onPressed: () => Navigator.pop(context, false)),
      SideButton('$name did not come', danger: true, onPressed: () => Navigator.pop(context, true)),
    ]);
    if (sure != true) return;
    await _do((jobs) => jobs.act(job.id, 'no-show'));
    if (mounted) ref.invalidate(refundsProvider(job.id));
  }

  Future<void> _finish(Job job) async {
    if (await _do((jobs) => jobs.finish(job.id, _photo!)) && mounted) setState(() => _photo = null);
  }

  Future<void> _reportRequest(Job job, String client) async {
    final text = await askForWords(context,
        title: 'Report this request', text: 'Our team reads it. $client does not see it.', label: 'What did $client ask for?', send: 'Send to our team');
    if (text != null && await _do((jobs) => jobs.reportRequest(job.id, text)) && mounted) showMessage(context, 'Our team has it. You do not have to do that work.');
  }

  /// The exact amounts first, because it cannot be undone.
  Future<void> _noParts(Job job) async {
    CancelCost? cost;
    if (!await _do((jobs) async => cost = await jobs.cancelCost(job.id)) || !mounted) return;
    if (await areYouSure(context,
        title: 'End the job without parts?',
        text: 'You get ${kes(cost!.refundKes)} for the labour back to M-Pesa. ${job.providerFirstName} keeps the ${kes(cost!.feeKes)} call-out fee for the first visit.',
        yes: 'End the job',
        no: 'Keep the return visit')) {
      await _do((jobs) => jobs.act(job.id, 'no-parts'));
      if (mounted) ref.invalidate(refundsProvider(job.id));
    }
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
  static (String, String?) _now(Job job, {bool moneyBack = false, String? other}) => switch (job.status) {
        'REQUESTED' when job.steps.contains('ACCEPT') => (job.title, 'Please answer before ${kenyaTime(job.answerBy!)}'),
        'REQUESTED' when job.askedName != null => (
            'Waiting for ${job.askedName}',
            '${job.askedName} can answer until ${kenyaTime(job.answerBy!)}. ${moneyBack ? 'What you paid before goes back to you.' : 'You have not paid anything.'}'
          ),
        'REQUESTED' => ('Choose who comes', moneyBack ? 'What you paid goes back to you. You pay again only after someone says yes.' : 'You have not paid anything.'),
        'ACCEPTED' when job.steps.contains('PAY') => (
            '${job.providerName!.split(' ').first} said yes',
            'Pay before ${kenyaTime(job.payBy!)} to book.'
          ),
        'ACCEPTED' => ('You accepted', 'We tell you as soon as the client has paid. Please do not go before that.'),
        'BOOKED' => (job.clientName != null ? 'You’re booked' : 'Booked and paid', kenyaTime(job.startsAt)),
        'ON_THE_WAY' when job.visit?.absence?.submittedAt != null => (
            job.clientName != null ? '${job.providerFirstName} could not find you' : 'We are looking at it',
            job.clientName != null ? 'Reported ${kenyaTime(job.visit!.absence!.submittedAt!)}' : job.title
          ),
        'ON_THE_WAY' when job.clientName != null => ('${job.providerFirstName} is on the way', 'Booked for ${kenyaTime(job.startsAt)}'),
        'ON_THE_WAY' => ('You are on the way', 'The client knows. Booked for ${kenyaTime(job.startsAt)}'),
        'INSPECTING' when job.clientName != null => ('${job.providerFirstName} looks at the job', 'Then you get a price. Nothing starts before you agree.'),
        'INSPECTING' when job.work?.change != null => ('Price sent', job.title),
        'INSPECTING' => ('Look first, then price', job.title),
        'IN_PROGRESS' when job.clientName != null => ('${job.providerFirstName} is working', _started(job)),
        'IN_PROGRESS' when job.steps.contains('REPORT_REQUEST') => ('${other ?? 'The client'} has more work', _started(job)),
        'IN_PROGRESS' => ('Working now', _started(job)),
        'RETURN_DUE' when job.isOnTheWay => (job.clientName != null ? '${job.providerFirstName} is on the way' : 'You are on the way', 'Agreed for ${kenyaTime(job.startsAt)}'),
        'RETURN_DUE' => (job.clientName != null ? '${job.providerFirstName} comes back' : 'You come back', kenyaTime(job.startsAt)),
        'AWAITING_CONFIRMATION' || 'COMPLETED' when job.work?.visitOnly == true => ('The visit has ended', job.title),
        'AWAITING_CONFIRMATION' => (
            job.clientName != null ? '${job.providerFirstName} is finished' : 'You are finished',
            [job.title, if (job.work?.finish case final finish?) 'finished ${kenyaTime(finish.finishedAt)}'].join(', ')
          ),
        'CANCELLED' => ('Cancelled', 'Nothing more will happen with this job.'),
        _ => (job.title, null),
      };

  static String _started(Job job) => [job.title, if ((job.work?.startedAt ?? job.visit?.arrivedAt) case final at?) 'started ${kenyaTime(at)}'].join(', ');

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
    var asked = false; // the provider asked the client to cancel, so our team looks at the fee
    setState(() => _busy = true);
    try {
      while (true) {
        final cost = await jobs.cancelCost(job.id);
        if (!mounted) return;
        final back = 'You get ${kes(cost.refundKes)} back to M-Pesa.';
        final sure = await askBelow<bool>(context, title: 'Cancel this job?', build: (context, setSheet) {
          final teamDecides = cost.adminDecides || asked;
          return [
            Text(
                cost.feeKes == 0
                    ? back
                    : teamDecides
                        ? '$name has set off. $back Our team decides who gets the other ${kes(cost.feeKes)}.'
                        : '$name has already set off, so ${kes(cost.feeKes)} goes to $name for the trip. ${cost.refundKes == 0 ? 'You get nothing back.' : back}',
                style: const TextStyle(fontSize: 17)),
            if (cost.feeKes > 0 && !cost.adminDecides)
              Material(
                  type: MaterialType.transparency,
                  child: Tick('$name asked me to cancel', value: asked, onChanged: (on) => setSheet(() => asked = on))),
            MainButton('Keep my booking', onPressed: () => Navigator.pop(context, false)),
            SideButton(cost.feeKes == 0 ? 'Cancel this job' : teamDecides ? 'Cancel and let the team decide' : 'Cancel and pay ${kes(cost.feeKes)}',
                danger: true, onPressed: () => Navigator.pop(context, true)),
          ];
        });
        if (sure != true) return;
        try {
          await jobs.cancel(job.id, shownRefund: cost.refundKes, providerAskedMe: asked);
          return;
        } on ApiError catch (e) {
          if (e.code != 'REFUND_CHANGED') rethrow; // ask again, with the new amounts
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
    return StepList([for (final (i, step) in steps.indexed) (step, times[i] == null ? null : kenyaTime(times[i]!))], now: now);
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
