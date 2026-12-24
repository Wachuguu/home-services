import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../profile/presentation/screens/profile_screen.dart';
import '../../../provider/presentation/provider_data.dart' show ask;
import 'numbers_screen.dart';

/// Applications waiting for a decision, oldest first.
final waitingProvidersProvider = FutureProvider.autoDispose<List<Map<String, dynamic>>>((ref) async {
  ref.watch(userIdProvider);
  final answer = await ask(() => ref.read(dioClientProvider).get(ApiEndpoints.adminProviders));
  return List<Map<String, dynamic>>.from(answer.data);
});

/// Where an admin starts: what needs a decision. Payments, problems and held payouts join this list in Group 7.
class AdminHomeScreen extends ConsumerStatefulWidget {
  const AdminHomeScreen({super.key});

  @override
  ConsumerState<AdminHomeScreen> createState() => _AdminHomeScreenState();
}

class _AdminHomeScreenState extends ConsumerState<AdminHomeScreen> {
  int _tab = 0;

  @override
  Widget build(BuildContext context) => Scaffold(
        body: switch (_tab) { 1 => const NumbersScreen(), 2 => const ProfileScreen(), _ => _toDo() },
        bottomNavigationBar: BottomNavigationBar(
          currentIndex: _tab,
          onTap: (tab) => setState(() => _tab = tab),
          items: const [
            BottomNavigationBarItem(icon: Icon(Icons.list_alt), label: 'To do'),
            BottomNavigationBarItem(icon: Icon(Icons.tune), label: 'Numbers'),
            BottomNavigationBarItem(icon: Icon(Icons.person_outline), label: 'Me'),
          ],
        ),
      );

  Widget _toDo() {
    final waiting = ref.watch(waitingProvidersProvider);
    return ZPage(
      title: 'To do',
      subtitle: waiting.hasValue ? '${waiting.value!.length} open' : null,
      onRefresh: () => ref.refresh(waitingProvidersProvider.future),
      children: waiting.when(
        skipLoadingOnRefresh: true,
        loading: () => const [Loading()],
        error: (e, _) => [TryAgain(error: e, onRetry: () => ref.invalidate(waitingProvidersProvider))],
        data: (people) => [
          if (people.isEmpty) const ZCard(child: Text('Nothing is waiting for you.')),
          for (final person in people)
            LinkCard('New provider: ${person['fullName']}', 'Applied ${kenyaTime(DateTime.parse(person['submittedAt']))}',
                onTap: () => context.push('/admin/providers/${person['providerId']}')),
        ],
      ),
    );
  }
}
