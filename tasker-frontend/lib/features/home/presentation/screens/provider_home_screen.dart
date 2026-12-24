import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../shared/widgets/try_again.dart';
import '../../../auth/domain/models/user.dart';
import '../../../jobs/presentation/controllers/job_controller.dart';
import '../../../jobs/presentation/widgets/job_card.dart';
import '../widgets/stats_card.dart';
import '../../../jobs/presentation/screens/job_list_screen.dart';
import '../../../profile/presentation/screens/profile_screen.dart';

/// Where a provider starts: switch on or off, and answer requests.
class ProviderHomeScreen extends ConsumerStatefulWidget {
  const ProviderHomeScreen({super.key});

  @override
  ConsumerState<ProviderHomeScreen> createState() => _ProviderHomeScreenState();
}

class _ProviderHomeScreenState extends ConsumerState<ProviderHomeScreen> {
  int _currentIndex = 0;
  bool? _switched;

  /// The saved answer from the server, or what was just switched.
  bool get _isOnline => _switched ?? ref.read(authControllerProvider).value?.isAvailable ?? false;

  Future<void> _setOnline(bool online) async {
    final before = _isOnline;
    setState(() => _switched = online);
    try {
      await ref.read(dioClientProvider).put(ApiEndpoints.availability, data: {'isAvailable': online});
    } on DioException catch (e) {
      if (!mounted) return;
      setState(() => _switched = before); // never show a switch that was not saved
      showMessage(context, ApiError.from(e));
    }
  }

  @override
  Widget build(BuildContext context) {
    final authState = ref.watch(authControllerProvider);
    final user = authState.value;

    final tabs = [
      _buildDashboardTab(user),
      const JobListScreen(),
      const Center(child: Text('Your earnings will be shown here.')),
      const ProfileScreen(),
    ];

    return Scaffold(
      backgroundColor: AppColors.backgroundPrimary,
      body: tabs[_currentIndex],
      bottomNavigationBar: BottomNavigationBar(
        currentIndex: _currentIndex,
        type: BottomNavigationBarType.fixed,
        onTap: (i) {
          setState(() => _currentIndex = i);
        },
        items: const [
          BottomNavigationBarItem(icon: Icon(Icons.dashboard), label: 'Dashboard'),
          BottomNavigationBarItem(icon: Icon(Icons.work), label: 'Jobs'),
          BottomNavigationBarItem(icon: Icon(Icons.account_balance_wallet), label: 'Earnings'),
          BottomNavigationBarItem(icon: Icon(Icons.person), label: 'Profile'),
        ],
      ),
    );
  }

  Widget _buildDashboardTab(User? user) {
    return SafeArea(
      child: RefreshIndicator(onRefresh: () => ref.refresh(requestsProvider.future), child: ListView(
        padding: const EdgeInsets.all(20),
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text('Welcome back,\n${user?.fullName ?? ''}', style: const TextStyle(fontSize: 24, fontWeight: FontWeight.bold)),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
                decoration: BoxDecoration(
                  color: _isOnline ? AppColors.success.withOpacity(0.2) : AppColors.backgroundElevated,
                  borderRadius: BorderRadius.circular(20),
                ),
                child: Row(
                  children: [
                    Icon(Icons.circle, size: 12, color: _isOnline ? AppColors.success : AppColors.textMuted),
                    const SizedBox(width: 8),
                    Switch(
                      value: _isOnline,
                      onChanged: _setOnline,
                      activeColor: AppColors.success,
                    ),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: 32),
          Row(
            children: [
              Expanded(child: StatsCard(title: 'Reviews', value: '${user?.totalReviews ?? 0}', icon: Icons.reviews_outlined, color: AppColors.success)),
              const SizedBox(width: 16),
              Expanded(
                  child: StatsCard(
                      title: 'Rating',
                      value: (user?.totalReviews ?? 0) == 0 ? 'None yet' : user!.rating!.toStringAsFixed(1),
                      icon: Icons.star_outline,
                      color: AppColors.warning)),
            ],
          ),
          const SizedBox(height: 32),
          const Text('Incoming Requests', style: TextStyle(fontSize: 18, fontWeight: FontWeight.bold)),
          const SizedBox(height: 16),
          ...ref.watch(requestsProvider).when(
                loading: () => [const Center(child: CircularProgressIndicator())],
                error: (e, _) => [TryAgain(error: e, onRetry: () => ref.invalidate(requestsProvider))],
                data: (requests) => [
                  if (requests.isEmpty)
                    Text(_isOnline ? 'No requests right now. We send you an SMS when one comes.' : 'You are switched off, so clients cannot choose you.'),
                  for (final job in requests)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 12),
                      child: InkWell(onTap: () => context.push('/jobs/${job.id}'), child: JobCard(job: job)),
                    ),
                ],
              ),
        ],
      )),
    );
  }
}
