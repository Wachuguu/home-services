import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/storage/secure_storage_service.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';

/// My jobs, newest first. Watching the user makes sure nobody sees the last person's jobs.
final myJobsProvider = FutureProvider<List<Job>>((ref) async {
  if (ref.watch(userIdProvider) == null) return [];
  final storage = ref.read(secureStorageProvider);
  final server = ref.read(jobRemoteDsProvider);
  try {
    final jobs = await server.mine();
    await storage.saveJobs([for (final job in jobs) job.raw], DateTime.now());
    // Also when the client never opens the job again before the provider is at the door.
    for (final job in jobs.where((job) => job.hasCode)) {
      unawaited(server.code(job.id).then((code) => storage.saveCode(job.id, code)).catchError((_) {}));
    }
    return jobs;
  } on ApiError catch (e) {
    final saved = e.offline ? await storage.getJobs() : null;
    if (saved == null) rethrow;
    return [for (final job in saved.jobs) Job.fromJson(job, savedAt: saved.at)];
  }
});

/// Requests waiting for this provider's answer.
final requestsProvider = FutureProvider<List<Job>>((ref) async {
  if (ref.watch(userIdProvider) == null) return [];
  return ref.read(jobRemoteDsProvider).requests();
});

final jobProvider = FutureProvider.autoDispose.family<Job, String>((ref, id) async {
  ref.watch(userIdProvider);
  try {
    return await ref.read(jobRemoteDsProvider).job(id);
  } on ApiError catch (e) {
    final saved = e.offline ? await ref.read(secureStorageProvider).getJobs() : null;
    final known = saved?.jobs.where((job) => job['id'] == id).firstOrNull;
    if (known == null) rethrow;
    return Job.fromJson(known, savedAt: saved!.at);
  }
});

/// The client's start code. Without signal: the one this phone kept.
final startCodeProvider = FutureProvider.autoDispose.family<String?, String>((ref, id) async {
  ref.watch(userIdProvider);
  final storage = ref.read(secureStorageProvider);
  try {
    final code = await ref.read(jobRemoteDsProvider).code(id);
    await storage.saveCode(id, code);
    return code;
  } on ApiError catch (e) {
    if (!e.offline) rethrow;
    return storage.getCode(id);
  }
});

/// What cancelling costs now. The server checks the amount again when it happens.
final cancelCostProvider = FutureProvider.autoDispose.family<CancelCost, String>((ref, id) {
  ref.watch(userIdProvider);
  return ref.read(jobRemoteDsProvider).cancelCost(id);
});

final shoppingListProvider = FutureProvider.autoDispose.family<ShoppingList, String>((ref, id) {
  ref.watch(userIdProvider);
  return ref.read(jobRemoteDsProvider).shoppingList(id);
});

/// Kept while the page is open, because the server records each look.
final contactProvider = FutureProvider.autoDispose.family<Contact, String>((ref, id) {
  ref.watch(userIdProvider);
  return ref.read(jobRemoteDsProvider).contact(id);
});

/// After any change: load every place that shows jobs again.
void refreshJobs(WidgetRef ref, String id) {
  ref.invalidate(jobProvider(id));
  ref.invalidate(startCodeProvider(id));
  ref.invalidate(myJobsProvider);
  ref.invalidate(requestsProvider);
}
