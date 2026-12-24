import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../shared/widgets/look.dart';
import '../../domain/models/job.dart';
import '../widgets/sending.dart';

/// A time to come back with the parts, or another time than the agreed one. Only possible times can be chosen.
class ReturnScreen extends ConsumerStatefulWidget {
  const ReturnScreen({super.key, required this.jobId});
  final String jobId;

  @override
  ConsumerState<ReturnScreen> createState() => _ReturnScreenState();
}

class _ReturnScreenState extends ConsumerState<ReturnScreen> with Sending {
  String? _day;
  DateTime? _time;

  @override
  Widget build(BuildContext context) => whenPossible(widget.jobId, 'Come back later', 'PROPOSE_RETURN', _page);

  Widget _page(Job job, String client) {
    final moving = job.status == 'RETURN_DUE';
    final other = job.clientName == null ? client : job.providerFirstName;
    final latest = job.work!.returnVisit?.latest ?? job.work!.limits!.returnUntil!;
    final now = DateTime.now();
    final today = now.toUtc().add(const Duration(hours: 3));
    // From 7 in the morning to 6 in the evening, for each day that is left.
    final days = <String, List<DateTime>>{};
    for (var day = 0; day <= 3; day++) {
      for (var hour = 7; hour <= 18; hour++) {
        final time = fromKenya(today.add(Duration(days: day)), TimeOfDay(hour: hour, minute: 0));
        if (time.isAfter(now) && !time.isAfter(latest) && time != job.startsAt) days.putIfAbsent(kenyaTime(time).split(',').first, () => []).add(time);
      }
    }
    return ZPage(
      title: moving ? 'Another time' : 'Come back later',
      subtitle: moving ? 'Now: ${kenyaTime(job.startsAt)}' : 'When $other has to buy parts',
      back: 'Your job',
      onBack: () => leave(job.id),
      bottom: [
        MainButton(_time == null ? 'Ask $other' : 'Ask $other for ${kenyaTime(_time!)}',
            busy: busy, onPressed: _time == null ? null : () => send(job.id, (jobs) => jobs.suggestReturn(job.id, _time!))),
      ],
      children: [
        if (days.isEmpty) const Panel('There is no time left for a return visit.') else ...[
          const Text('Which day?', style: TextStyle(fontWeight: FontWeight.w700)),
          Choices<String>(
              all: {for (final day in days.keys) day: day},
              chosen: _day,
              onChoose: (day) => setState(() {
                    _day = day;
                    _time = null;
                  })),
        ],
        if (days[_day] case final times?) ...[
          const Text('What time?', style: TextStyle(fontWeight: FontWeight.w700)),
          Choices<DateTime>(all: {for (final time in times) time: kenyaHour(time)}, chosen: _time, onChoose: (time) => setState(() => _time = time)),
        ],
        Small('Not later than ${kenyaTime(latest)}.'),
        if (moving)
          Panel('The time can move only once. If $other says no, it stays as it is.')
        else ...[
          const Panel('You get your money after the work is done. Until then we keep it safe.'),
          const Panel('There is one return visit on a job. The time can move once, if you both agree.'),
          if (job.steps.contains('WRITE_SHOPPING_LIST'))
            LinkCard('Shopping list', 'Write which parts $other buys', icon: Icons.checklist, onTap: () => context.push('/jobs/${job.id}/shopping-list')),
        ],
      ],
    );
  }
}
