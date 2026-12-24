import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../domain/models/job.dart';
import 'job_status_badge.dart';

/// One job in a list: what, when, where, and the money once a provider is chosen.
class JobCard extends StatelessWidget {
  const JobCard({super.key, required this.job});
  final Job job;

  @override
  Widget build(BuildContext context) => LinkCard(
        job.title,
        [
          '${kenyaTime(job.startsAt)}. ${job.area}',
          if (job.youGetKes != null) 'You get ${kes(job.youGetKes!)}' else if (job.priceKes != null) kes(job.priceKes!),
        ].join('\n'),
        tag: JobStatusBadge(status: job.status),
        onTap: () => context.push('/jobs/${job.id}'),
      );
}
