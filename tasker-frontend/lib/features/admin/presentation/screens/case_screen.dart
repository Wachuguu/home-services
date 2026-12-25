import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../jobs/presentation/widgets/booking_parts.dart';
import '../../../jobs/presentation/widgets/call.dart';
import '../../../provider/presentation/provider_data.dart' show PriceInputs;
import '../admin_data.dart';
import '../queue_words.dart';

/// One case: what happened, what both sides say, and the decision (docs/FLOWS.md, sections 6 and 8).
class CaseScreen extends ConsumerStatefulWidget {
  const CaseScreen({super.key, required this.caseId});
  final String caseId;

  @override
  ConsumerState<CaseScreen> createState() => _CaseScreenState();
}

class _CaseScreenState extends ConsumerState<CaseScreen> with Deciding {
  final _reason = TextEditingController(), _refund = TextEditingController();
  String? _choice;
  DateTime? _time;

  @override
  void dispose() {
    _reason.dispose();
    _refund.dispose();
    super.dispose();
  }

  String get _path => ApiEndpoints.adminCase(widget.caseId);

  Future<void> _decide(String outcome, {int? refund, String? reason}) => act('$_path/decide',
      {'outcome': outcome, if (refund != null) 'refundKes': refund, if (outcome == 'REBOOK') 'newTime': _time!.toUtc().toIso8601String(), 'reason': reason ?? _reason.text.trim()},
      done: 'Decided.');

  @override
  Widget build(BuildContext context) => whenThere(_path, 'Case', (data) => _page(data as Map<String, dynamic>));

  Widget _page(Map<String, dynamic> c) {
    final kind = c['kind'] as String;
    final jobId = c['jobId'] as String;
    final (client, provider) = (firstName(c['client']), firstName(c['provider']));
    final contact = ref.watch(adminPageProvider(ApiEndpoints.contact(jobId))).valueOrNull;
    final open = c['status'] == 'OPEN';
    final readyAt = timeOf(c['readyAt'])!;
    final ready = !DateTime.now().isBefore(readyAt);
    final held = c['heldKes'] as int;
    final checking = kind == 'HELD_PAYOUT' && c['askedBoth'] != true;
    final split = const {'DISPUTE', 'SAFETY'}.contains(kind) && held > 0 || kind == 'HELD_PAYOUT' && !checking;
    final options = _options(c, kind, held, client, provider);
    final contacts = c['contacts'] as List;
    final mayPay = contacts.length >= c['neededAttempts'] || contacts.any((it) => it['reached'] == true);
    final refund = PriceInputs.read(_refund.text);
    final good = refund != null && refund >= 0 && refund <= held;
    final parts = split && good ? _split(c, held, refund) : null;
    final written = _reason.text.trim().isNotEmpty;
    final location = [for (final it in c['locationChecks'] as List) if (it['moment'] != 'SET_OFF') it].lastOrNull;

    return ZPage(
      title: kind == 'DISPUTE' && c['problem'] != null ? problemWords(c['problem']) : caseTitles[kind] ?? 'Look into this',
      subtitle: [c['service'], if (c['size'] != null) c['size'], if (open) 'decide by ${kenyaSoon(timeOf(c['decideBy'])!)}'].join(', '),
      back: 'To do',
      onBack: leave,
      onRefresh: () => ref.refresh(adminPageProvider(_path).future),
      bottom: !open
          ? const []
          : [
              if (!ready) Small('They can still answer until ${kenyaSoon(readyAt)}.', center: true),
              if (checking) ...[
                MainButton('Pay $provider ${kes(_split(c, held, 0).$1)}', busy: busy, onPressed: ready && mayPay && c['frozen'] != true ? () => _decide('SETTLE', refund: 0, reason: written ? null : 'Checked. Nothing wrong was found.') : null),
                SideButton('Ask both what happened', onPressed: busy ? null : () => act('$_path/ask-evidence', {}, done: 'Both sides have been asked.')),
              ] else if (split) ...[
                MainButton(parts == null ? 'Write the refund first' : 'Refund ${kes(refund!)}, pay ${kes(parts.$1)}',
                    busy: busy, onPressed: ready && parts != null && written && c['frozen'] != true ? () => _decide('SETTLE', refund: refund) : null),
                if (kind == 'SAFETY') SideButton('Close it, no money moves', onPressed: busy || !written ? null : () => _decide('NOTED')),
              ] else if (options.isNotEmpty)
                MainButton(_choice == null ? 'Choose first' : 'Decide',
                    busy: busy, onPressed: ready && _choice != null && written && (_choice != 'REBOOK' || _time != null) ? () => _decide(_choice!) : null)
              else
                MainButton('Close it', busy: busy, onPressed: written ? () => _decide('NOTED') : null),
            ],
      children: [
        if (kind == 'SAFETY') Panel('$provider must not know about this report. Do not talk about it with $provider.', title: 'Private.'),
        if (kind == 'CLIENT_ABSENT')
          InfoCard([
            if (timeOf(c['arrivedAt']) case final at?) ('$provider arrived', kenyaHour(at)),
            if (timeOf(c['callTappedAt']) case final at?) ('Called $client', kenyaHour(at)),
            if (timeOf(c['leftAt']) case final at?) ('$provider left', kenyaHour(at)),
            if (c['waitedMinutes'] != null) ('Waited', '${c['waitedMinutes']} min'),
            if (location != null) ('Location', locationWords(location)),
          ])
        else
          InfoCard([
            for (final reason in '${c['reasons'] ?? ''}'.split(',')) if (stopReasons[reason] case (final name, final value)) (name, value),
            if (location != null) ('Location at the door', locationWords(location)),
            if (held > 0) ('Still with us', kes(held)),
          ]),
        if (c['clientsAnswer'] != null) _Quote(client, c['clientsAnswer']),
        if (c['note'] != null) _Quote(const {'DISPUTE', 'SAFETY', 'CASH_REQUEST'}.contains(kind) ? client : 'Note', c['note']),
        for (final it in c['evidence'] as List) if (it['text'] != null) _Quote(it['role'] == 'CLIENT' ? client : provider, it['text']),
        for (final (role, name) in [('CLIENT', client), ('PROVIDER', provider)])
          if ([for (final it in c['evidence'] as List) if (it['role'] == role && it['photoId'] != null) it['photoId']] case final photos when photos.isNotEmpty) ...[
            Text('Photos from $name', style: const TextStyle(fontWeight: FontWeight.w700)),
            Wrap(spacing: 10, runSpacing: 10, children: [for (final photo in photos) PrivatePhoto('${ApiEndpoints.photos(jobId)}/$photo', size: 72, label: 'Photo from $name')]),
          ],
        if (contact != null)
          ZCard(
            child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 8, children: [
              _phone(client, contact['phoneNumber']),
              if (contact['provider'] != null) _phone(provider, contact['provider']['phoneNumber']),
              for (final it in contacts) Small('${it['reached'] == true ? 'Reached' : 'No answer'}, ${kenyaTime(timeOf(it['at'])!)}: ${it['note']}'),
              if (open)
                Row(spacing: 8, children: [
                  Expanded(child: SideButton('No answer', onPressed: busy ? null : () => act('$_path/contact-attempts', {'reached': false, 'note': 'Called $client, no answer'}))),
                  Expanded(child: SideButton('Reached', onPressed: busy ? null : () => _reached(client))),
                ]),
            ]),
          ),
        if (open && split) ...[
          ZField('Refund to the client, KES', controller: _refund, keyboard: TextInputType.number, helper: 'From 0 to ${kes(held)}',
              error: _refund.text.trim().isEmpty || good ? null : 'Write an amount from 0 to ${kes(held)}.', onChanged: (_) => setState(() {})),
          if (parts != null)
            InfoCard([('$client gets back', kes(refund!)), ('$provider gets', kes(parts.$1)), ('${Brand.name} keeps', kes(parts.$2)), ('Together', kes(held))]),
        ],
        if (open)
          for (final (value, title, text) in options) Pick(title, text: text, chosen: _choice == value, onTap: () => setState(() => _choice = value)),
        if (open && _choice == 'REBOOK')
          TimeCard(time: _time, onTap: () async {
            final time = await askForTime(context);
            if (time != null && mounted) setState(() => _time = time);
          }),
        if (open)
          ZField(checking || options.isEmpty && !split ? 'Reason, only for our records' : kind == 'SAFETY' ? 'Reason, sent to $client only' : 'Reason, sent to both sides',
              controller: _reason, lines: 2, maxLength: 500, onChanged: (_) => setState(() {})),
        QuietButton('See details', onPressed: () => context.push('/admin/jobs/$jobId')),
      ],
    );
  }

  Widget _phone(String name, String phone) => LinkCard('Call $name', localPhone(phone), onTap: () => call(context, phone));

  Future<void> _reached(String client) async {
    final words = await askForWords(context, title: 'What did $client say?', label: 'In a few words', send: 'Save');
    if (words != null) await act('$_path/contact-attempts', {'reached': true, 'note': words});
  }

  /// The provider's part and ours, the same way as the server, which works it out again.
  static (int, int) _split(Map<String, dynamic> c, int held, int refund) {
    final kept = held - refund;
    final commission = kept <= c['feeWithout'] ? 0 : kept * (c['commissionPercent'] as int) ~/ 100;
    return (kept - commission, commission);
  }

  static List<(String, String, String)> _options(Map<String, dynamic> c, String kind, int held, String client, String provider) {
    final fee = c['awardKes'] as int? ?? 0;
    final rest = held - fee;
    return switch (kind) {
      'CLIENT_ABSENT' => [
          ('AWARD', 'Pay the trip', '$provider ${kes(fee)}, $client ${kes(rest)}'),
          ('REFUND', 'Give it all back', '$client ${kes(held)}'),
          ('REBOOK', 'New time', 'Only when both agreed'),
        ],
      'LATE_FEE' => [('AWARD', 'Pay the trip', '$provider ${kes(fee)}'), ('REFUND', 'Give it back', '$client ${kes(fee)}')],
      'NO_QUOTE' || 'RETURN_FAILED' => [('AWARD', 'Pay the visit', '$provider ${kes(fee)}${rest > 0 ? ', $client ${kes(rest)}' : ''}'), ('REFUND', 'Give it all back', '$client ${kes(held)}')],
      'NOBODY_ARRIVED' => [('REFUND', 'Give it all back', '$client ${kes(held)}')],
      _ => const [],
    };
  }
}

class _Quote extends StatelessWidget {
  const _Quote(this.name, this.words);
  final String name, words;

  @override
  Widget build(BuildContext context) => Text.rich(TextSpan(children: [
        TextSpan(text: '$name: ', style: const TextStyle(fontWeight: FontWeight.w700)),
        TextSpan(text: '“$words”'),
      ]), style: const TextStyle(fontSize: 17));
}
