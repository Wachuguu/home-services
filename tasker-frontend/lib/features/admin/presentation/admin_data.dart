import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../core/network/api_error.dart';
import '../../../core/network/dio_client.dart';
import '../../../shared/widgets/look.dart';
import '../../auth/presentation/controllers/auth_controller.dart';
import '../../provider/presentation/provider_data.dart' show ask;

/// Any page of the admin's part of the server.
final adminPageProvider = FutureProvider.autoDispose.family<dynamic, String>((ref, path) async {
  ref.watch(userIdProvider);
  return (await ask(() => ref.read(dioClientProvider).get(path))).data;
});

DateTime? timeOf(Object? text) => text == null ? null : DateTime.parse(text as String);

String firstName(Object? name) => '${name ?? ''}'.split(' ').first;

/// A page on which an admin decides something. The server checks and records every step.
mixin Deciding<T extends ConsumerStatefulWidget> on ConsumerState<T> {
  bool busy = false;

  /// Returns true when it worked. With [done] the page closes and says it.
  Future<bool> act(String path, Map<String, dynamic> body, {String? done}) async {
    if (busy) return false;
    setState(() => busy = true);
    try {
      final answer = await ask(() => ref.read(dioClientProvider).post(path, data: body));
      ref.invalidate(adminPageProvider);
      if (mounted && done != null) {
        showMessage(context, answer.statusCode == 202 && path.startsWith('admin/cases') ? 'A second admin must agree first.' : done);
        leave();
      }
      return true;
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e.fields.values.firstOrNull ?? e);
      return false;
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  void leave() => context.canPop() ? context.pop() : context.go('/admin');

  /// The page once its data is there.
  Widget whenThere(String path, String title, Widget Function(dynamic data) page) {
    final state = ref.watch(adminPageProvider(path));
    return Scaffold(
        body: state.hasValue ? page(state.value) : ZWaiting(title: title, back: 'To do', error: state.error, onRetry: () => ref.invalidate(adminPageProvider(path))));
  }

  /// One line of a list on the server. Empty when somebody else already decided.
  Widget gone(String title) => ZPage(title: title, back: 'To do', onBack: leave, children: const [Panel('This is no longer open. Somebody may have decided it already.')]);
}
