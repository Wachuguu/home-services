import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../shared/widgets/look.dart';
import '../controllers/job_controller.dart';
import '../widgets/job_card.dart';
import '../widgets/old_news.dart';

/// My jobs, newest first, for clients and providers.
class JobListScreen extends ConsumerWidget {
  const JobListScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) => ZPage(
        title: 'My jobs',
        onRefresh: () => ref.refresh(myJobsProvider.future),
        children: ref.watch(myJobsProvider).when(
              skipLoadingOnRefresh: true,
              loading: () => const [Loading()],
              error: (e, _) => [TryAgain(error: e, onRetry: () => ref.invalidate(myJobsProvider))],
              data: (jobs) => [
                if (jobs.firstOrNull?.savedAt case final at?) OldNews(at),
                if (jobs.isEmpty) const ZCard(child: Text('No jobs yet. They appear here as soon as you have one.')),
                for (final job in jobs) JobCard(job: job),
              ],
            ),
      );
}
