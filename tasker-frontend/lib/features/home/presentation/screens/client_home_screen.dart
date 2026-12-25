import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../categories/domain/models/service_category.dart';
import '../../../categories/presentation/controllers/category_controller.dart';
import '../../../jobs/presentation/controllers/job_controller.dart';
import '../../../jobs/data/datasources/job_remote_ds.dart';
import '../../../jobs/presentation/screens/job_list_screen.dart';
import '../../../jobs/presentation/widgets/call.dart';
import '../../../profile/presentation/screens/profile_screen.dart';

final _areasProvider = FutureProvider((ref) => ref.read(jobRemoteDsProvider).areas());

/// Where a client starts: services, own jobs, help and "Me". Services and prices need no account.
class ClientHomeScreen extends ConsumerStatefulWidget {
  const ClientHomeScreen({super.key});

  @override
  ConsumerState<ClientHomeScreen> createState() => _ClientHomeScreenState();
}

class _ClientHomeScreenState extends ConsumerState<ClientHomeScreen> {
  static const _help = 2;
  int _tab = 0;
  String _search = '';

  @override
  Widget build(BuildContext context) {
    final user = ref.watch(authControllerProvider).valueOrNull;
    if (user == null && _tab != _help) _tab = 0;
    if (user != null) ref.watch(myJobsProvider.select((_) => null)); // loaded now, so the start code also opens without signal
    return Scaffold(
      body: switch (_tab) { 1 => const JobListScreen(), _help => const _Help(), 3 => const ProfileScreen(), _ => _home() },
      bottomNavigationBar: BottomNavigationBar(
        currentIndex: _tab,
        onTap: (tab) => user == null && tab != 0 && tab != _help ? context.push('/login') : setState(() => _tab = tab),
        items: const [
          BottomNavigationBarItem(icon: Icon(Icons.home_outlined), activeIcon: Icon(Icons.home), label: 'Home'),
          BottomNavigationBarItem(icon: Icon(Icons.list_alt), label: 'My jobs'),
          BottomNavigationBarItem(icon: Icon(Icons.help_outline), label: 'Help'),
          BottomNavigationBarItem(icon: Icon(Icons.person_outline), label: 'Me'),
        ],
      ),
    );
  }

  Widget _home() {
    final areas = ref.watch(_areasProvider).valueOrNull ?? const [];
    return ZPage(
      title: 'Need it done?',
      top: areas.isEmpty
          ? null
          : Row(spacing: 8, children: [
              const Icon(Icons.location_on_outlined, color: AppColors.green, size: 20),
              Flexible(
                child: Text(areas.map((area) => area.name).join(', '),
                    style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w700)),
              ),
            ]),
      onRefresh: () => ref.refresh(categoryControllerProvider.future),
      children: [
        Semantics(
          label: 'Search for a service',
          child: TextField(
            onChanged: (text) => setState(() => _search = text.trim().toLowerCase()),
            decoration: const InputDecoration(hintText: 'Try “cleaning”', prefixIcon: Icon(Icons.search, color: AppColors.teal)),
          ),
        ),
        const Section('What do you need?'),
        ...ref.watch(categoryControllerProvider).when(
              skipLoadingOnRefresh: true,
              loading: () => const [Loading()],
              error: (e, _) => [TryAgain(error: e, onRetry: () => ref.invalidate(categoryControllerProvider))],
              data: (all) {
                final found = [for (final s in all) if ('${s.name} ${s.description}'.toLowerCase().contains(_search)) s];
                return [
                  if (found.isEmpty) Text(all.isEmpty ? 'No services are open right now.' : 'We do not have that yet. Try another word.'),
                  for (final service in found)
                    LinkCard(service.name, '${_how(service)}\n${service.fromKes == null ? 'Nobody available today' : 'From ${kes(service.fromKes!)}'}',
                        icon: ServiceCategory.getIconData(service.iconName), onTap: () => context.push('/jobs/create/${service.id}')),
                ];
              },
            ),
      ],
    );
  }

  static String _how(ServiceCategory service) => switch (service.pricingType) {
        'HOURLY' => 'Pay by the hour, 2 hours or more',
        'QUOTE' => 'Visit first, then your price',
        _ => 'Fixed price by home size',
      };
}

/// Short answers from the approved rules (docs/DECISIONS.md), and our number.
class _Help extends StatelessWidget {
  const _Help();

  @override
  Widget build(BuildContext context) => const ZPage(title: 'Help', bottom: [CallUs(main: true)], children: [
        Panel('Call 999 or 112.', title: 'In danger?'),
        _Answer('When do I pay?', 'Only after the provider says yes. You see the full price before you ask anyone.'),
        _Answer('Can I cancel?', 'Yes. It costs nothing until the provider has set off. After that, the provider gets KES 300 or 30% of the price for the trip, whichever is lower, or the call-out fee. You see the exact amount first.'),
        _Answer('Who sees my address?', 'The provider sees only your area. Your estate, landmark and phone number stay hidden until you have paid.'),
        _Answer('Will ${Brand.name} ask for my M-Pesa PIN?', 'Never. You type it only in the M-Pesa message on your own phone.'),
      ]);
}

class _Answer extends StatelessWidget {
  const _Answer(this.question, this.answer);
  final String question, answer;

  @override
  Widget build(BuildContext context) => ZCard(
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 4, children: [
          Text(question, style: const TextStyle(fontWeight: FontWeight.w700)),
          Text(answer),
        ]),
      );
}
