import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';

/// My jobs, newest first. Watching the user makes sure nobody sees the last person's jobs.
final myJobsProvider = FutureProvider<List<Job>>((ref) async {
  if (ref.watch(userIdProvider) == null) return [];
  return ref.read(jobRemoteDsProvider).mine();
});

/// Requests waiting for this provider's answer.
final requestsProvider = FutureProvider<List<Job>>((ref) async {
  if (ref.watch(userIdProvider) == null) return [];
  return ref.read(jobRemoteDsProvider).requests();
});

final jobProvider = FutureProvider.autoDispose.family<Job, String>((ref, id) {
  ref.watch(userIdProvider);
  return ref.read(jobRemoteDsProvider).job(id);
});

/// Kept while the page is open, because the server records each look.
final contactProvider = FutureProvider.autoDispose.family<Contact, String>((ref, id) {
  ref.watch(userIdProvider);
  return ref.read(jobRemoteDsProvider).contact(id);
});

/// After any change: load every place that shows jobs again.
void refreshJobs(WidgetRef ref, String id) {
  ref.invalidate(jobProvider(id));
  ref.invalidate(myJobsProvider);
  ref.invalidate(requestsProvider);
}
