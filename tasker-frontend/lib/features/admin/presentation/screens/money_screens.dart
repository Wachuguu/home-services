import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../admin_data.dart';

/// A payment that is unclear, or money of ours that did not arrive. [kind] is payments, refunds or payouts.
class MoneyScreen extends ConsumerStatefulWidget {
  const MoneyScreen({super.key, required this.kind, required this.id});
  final String kind, id;

  @override
  ConsumerState<MoneyScreen> createState() => _MoneyScreenState();
}

class _MoneyScreenState extends ConsumerState<MoneyScreen> with Deciding {
  bool _ticked = false;

  String get _path => 'admin/${widget.kind}';

  @override
  Widget build(BuildContext context) => whenThere(_path, 'Money', (all) {
        final it = [for (final line in all as List) if (line['id'] == widget.id) line as Map<String, dynamic>].firstOrNull;
        if (it == null) return gone('Money');
        final advice = it['advice'] as Map<String, dynamic>?;
        final failed = it['status'] == 'FAILED';
        final payment = widget.kind == 'payments';
        final word = payment ? 'Payment' : widget.kind == 'refunds' ? 'Refund' : 'Payout';
        final fix = advice?['again'] == 'AFTER_FIX';
        return ZPage(
          title: failed ? '$word failed' : '$word is unclear',
          subtitle: '${kes(it['amountKes'])} ${payment ? 'from' : 'to'} ${it['client'] ?? it['provider']}',
          back: 'To do',
          onBack: leave,
          bottom: [
            if (failed && advice != null) ...[
              if (fix || advice['canSendNow'] == true)
                MainButton('Send again', busy: busy, onPressed: advice['canSendNow'] == true || _ticked
                    ? () => act('$_path/${widget.id}/retry', {'reason': fix ? 'Repaired, then sent again' : 'Sent again', 'fixed': _ticked}, done: 'It is on its way.')
                    : null),
            ] else if (!failed) ...[
              MainButton('Ask M-Pesa again', busy: busy, onPressed: () => act('$_path/${widget.id}/recheck', {}, done: 'We asked. Look again in a minute.')),
              if (payment && it['status'] == 'REVIEW') SideButton('It never arrived', danger: true, onPressed: busy ? null : _never),
            ],
          ],
          children: [
            if (failed && advice != null) ...[
              Fact(advice['meaning'], const [], question: true),
              Panel(advice['whatToDo'], title: 'What to do:'),
              if (fix) Tick('It is repaired', value: _ticked, onChanged: (on) => setState(() => _ticked = on)),
            ] else
              Fact('M-Pesa gave no clear answer', const [('Nothing is sent twice.', null)], question: true),
            InfoCard([
              ('Phone', localPhone(it['phoneNumber'])),
              if (it['receipt'] != null) ('M-Pesa', it['receipt']),
              ('Since', kenyaTime(timeOf(it['createdAt'])!)),
            ]),
            if (it['jobId'] != null) QuietButton('See details', onPressed: () => context.push('/admin/jobs/${it['jobId']}')),
          ],
        );
      });

  Future<void> _never() async {
    final reason = await askForWords(context,
        title: 'It never arrived?', text: 'Look at the M-Pesa statement first. If the money is there, the client would pay twice.', label: 'What does the statement show?', send: 'Mark as failed');
    if (reason != null) await act('$_path/${widget.id}/mark-failed', {'reason': reason}, done: 'Marked as failed.');
  }
}

/// A large decision of another admin (A-31).
class ApprovalScreen extends ConsumerStatefulWidget {
  const ApprovalScreen({super.key, required this.id});
  final String id;

  @override
  ConsumerState<ApprovalScreen> createState() => _ApprovalScreenState();
}

class _ApprovalScreenState extends ConsumerState<ApprovalScreen> with Deciding {
  @override
  Widget build(BuildContext context) => whenThere(ApiEndpoints.adminApprovals, 'Agree?', (all) {
        final it = [for (final line in all as List) if (line['id'] == widget.id) line as Map<String, dynamic>].firstOrNull;
        if (it == null) return gone('Agree?');
        final job = ref.watch(adminPageProvider(ApiEndpoints.adminJob(it['jobId']))).valueOrNull?['job'];
        final (client, provider) = (firstName(job?['client']?['name'] ?? 'the client'), firstName(job?['provider']?['name'] ?? 'the provider'));
        final refund = it['refundKes'] as int? ?? 0;
        final back = refund > 0 || const {'REFUND', 'CANCEL'}.contains(it['outcome']);
        final mine = it['askedBy'] == ref.watch(userIdProvider);
        return ZPage(
          title: mine ? 'Waiting for a second admin' : 'Agree?',
          subtitle: it['runsAt'] == null ? null : 'Happens ${kenyaSoon(timeOf(it['runsAt'])!)} without an answer',
          back: 'To do',
          onBack: leave,
          bottom: [
            if (!mine) MainButton('Agree', busy: busy, onPressed: () => act('admin/approvals/${widget.id}/approve', {'reason': 'Agreed'}, done: 'Done.')),
            SideButton(mine ? 'Take it back' : 'Refuse', onPressed: busy ? null : _refuse),
          ],
          children: [
            Fact(kes(refund > 0 ? refund : it['largestKes']), [('${back ? 'back to' : 'to'} ${back ? client : provider}', null)]),
            InfoCard([('Asked by', it['askedByName'] ?? 'An admin'), ('Asked', kenyaTime(timeOf(it['askedAt'])!))]),
            Text('“${it['reason']}”', style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w600)),
            QuietButton('See details', onPressed: () => context.push('/admin/jobs/${it['jobId']}')),
          ],
        );
      });

  Future<void> _refuse() async {
    final reason = await askForWords(context, title: 'Why not?', label: 'In a few words', send: 'Refuse');
    if (reason != null) await act('admin/approvals/${widget.id}/refuse', {'reason': reason}, done: 'Refused. No money moves.');
  }
}
