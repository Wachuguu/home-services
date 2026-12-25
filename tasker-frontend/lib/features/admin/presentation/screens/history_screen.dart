import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../admin_data.dart';
import '../queue_words.dart';

/// Everything that happened with one job, and two urgent steps: stop its money, or cancel it.
class HistoryScreen extends ConsumerStatefulWidget {
  const HistoryScreen({super.key, required this.jobId});
  final String jobId;

  @override
  ConsumerState<HistoryScreen> createState() => _HistoryScreenState();
}

class _HistoryScreenState extends ConsumerState<HistoryScreen> with Deciding {
  static const _steps = {
    'CHOOSE_PROVIDER': 'Provider asked', 'WITHDRAW_REQUEST': 'Request taken back', 'ACCEPT': 'Accepted', 'DECLINE': 'Said no', 'PAYMENT_CONFIRMED': 'Paid',
    'WITHDRAW': 'Provider withdrew', 'CANCEL': 'Cancelled', 'SET_OFF': 'On the way', 'ARRIVE': 'Start code', 'NO_SHOW': 'Nobody came', 'CLIENT_NOT_AVAILABLE': 'Client not there',
    'SEND_QUOTE': 'Price sent', 'DECLINE_QUOTE': 'Price refused', 'LEAVE_WITHOUT_QUOTE': 'Left without a price', 'FINISH': 'Finished', 'MORE_WORK': 'More work asked',
    'CONFIRM': 'Confirmed', 'REPORT_PROBLEM': 'Problem reported', 'DECIDE': 'Decided by our team', 'TIME_IS_UP': 'Time was up', 'AGREE_RETURN': 'Return agreed', 'NO_PARTS': 'No parts',
  };

  String get _path => ApiEndpoints.adminJob(widget.jobId);

  Future<void> _withReason(String title, String action, String send) async {
    final reason = await askForWords(context, title: title, label: 'Why?', send: send);
    if (reason != null) await act('$_path/$action', {'reason': reason});
  }

  @override
  Widget build(BuildContext context) => whenThere(_path, 'History', (data) {
        final job = data['job'] as Map<String, dynamic>;
        final money = data['money'] as Map<String, dynamic>;
        final frozen = data['frozen'] == true;
        final events = [for (final it in data['events'] as List) (_steps[it['step']] ?? '${it['step']}', kenyaTime(timeOf(it['at'])!))];
        return ZPage(
          title: job['service'],
          subtitle: [job['client']?['name'], job['provider']?['name']].nonNulls.join(', '),
          back: 'Back',
          onBack: leave,
          onRefresh: () => ref.refresh(adminPageProvider(_path).future),
          bottom: [
            if (!const {'COMPLETED', 'CANCELLED'}.contains(job['status'])) ...[
              SideButton(frozen ? 'Unfreeze this job' : 'Freeze this job',
                  danger: !frozen, onPressed: busy ? null : () => _withReason(frozen ? 'Unfreeze this job?' : 'Stop all money of this job?', frozen ? 'unfreeze' : 'freeze', frozen ? 'Unfreeze' : 'Freeze')),
              QuietButton('Cancel this job', danger: true, onPressed: busy ? null : () => _withReason('Cancel and give all the money back?', 'cancel', 'Cancel the job')),
            ],
          ],
          children: [
            if (frozen) const Panel('No money moves until you unfreeze it.', title: 'Frozen.'),
            InfoCard([
              ('Paid', kes(money['received'])),
              if (money['refunded'] + money['refundsWaiting'] > 0) ('Goes back', kes(money['refunded'] + money['refundsWaiting'])),
              if (money['providerDue'] + money['providerPaid'] > 0) ('Provider', kes(money['providerDue'] + money['providerPaid'])),
              ('Still with us', kes(money['held'])),
            ]),
            if (events.isNotEmpty) StepList(events, now: events.length),
            for (final check in data['locationChecks'] as List)
              Small('${check['moment'] == 'SET_OFF' ? 'Setting off' : 'At the door'}, ${kenyaTime(timeOf(check['at'])!)}: ${locationWords(check)}'),
            if ((job['photos'] as List? ?? []).isNotEmpty) ...[
              const Section('Photos'),
              Wrap(spacing: 10, runSpacing: 10, children: [for (final photo in job['photos']) PrivatePhoto('${ApiEndpoints.photos(widget.jobId)}/$photo', size: 72, label: 'Photo of the job')]),
            ],
          ],
        );
      });
}
