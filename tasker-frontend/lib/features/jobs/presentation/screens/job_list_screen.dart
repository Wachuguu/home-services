import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../shared/widgets/app_scaffold.dart';
import '../../../../shared/widgets/empty_state_widget.dart';
import '../../../../shared/widgets/gradient_app_bar.dart';
import '../../../../shared/widgets/shimmer_loading_widget.dart';
import '../../../../shared/widgets/try_again.dart';
import '../controllers/job_controller.dart';
import '../widgets/job_card.dart';

/// My jobs, newest first, for clients and providers.
class JobListScreen extends ConsumerWidget {
  const JobListScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final jobsAsync = ref.watch(myJobsProvider);

    return AppScaffold(
      appBar: const GradientAppBar(title: 'My Jobs'),
      body: jobsAsync.when(
        loading: () => ListView.separated(
          padding: const EdgeInsets.all(16),
          itemCount: 4,
          separatorBuilder: (_, __) => const SizedBox(height: 12),
          itemBuilder: (context, i) => const ShimmerLoadingWidget(height: 120, borderRadius: 16),
        ),
        error: (e, _) => TryAgain(error: e, onRetry: () => ref.invalidate(myJobsProvider)),
        data: (jobs) => jobs.isEmpty
            ? EmptyStateWidget(
                icon: Icons.work_outline,
                message: 'No jobs yet',
                ctaText: 'Look again',
                onCtaPressed: () => ref.invalidate(myJobsProvider),
              )
            : RefreshIndicator(
                onRefresh: () => ref.refresh(myJobsProvider.future),
                child: ListView.separated(
                  padding: const EdgeInsets.all(16),
                  itemCount: jobs.length,
                  separatorBuilder: (_, __) => const SizedBox(height: 12),
                  itemBuilder: (context, i) => InkWell(
                    onTap: () => context.push('/jobs/${jobs[i].id}'),
                    borderRadius: BorderRadius.circular(16),
                    child: JobCard(job: jobs[i]),
                  ),
                ),
              ),
      ),
    );
  }
}
