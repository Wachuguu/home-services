import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/domain/models/user.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';
import '../../../jobs/domain/models/job.dart';
import '../../../jobs/presentation/controllers/job_controller.dart';
import '../../../jobs/presentation/screens/job_list_screen.dart';
import '../../../jobs/presentation/widgets/job_card.dart';
import '../../../profile/presentation/screens/profile_screen.dart';
import '../../../provider/presentation/provider_data.dart';

/// Where a provider starts: switch on or off, and answer requests.
class ProviderHomeScreen extends ConsumerStatefulWidget {
  const ProviderHomeScreen({super.key});

  @override
  ConsumerState<ProviderHomeScreen> createState() => _ProviderHomeScreenState();
}

class _ProviderHomeScreenState extends ConsumerState<ProviderHomeScreen> {
  int _tab = 0;
  bool? _switched;

  Future<void> _setOpen(bool open, bool before) async {
    setState(() => _switched = open);
    try {
      await ask(() => ref.read(dioClientProvider).put(ApiEndpoints.availability, data: {'isAvailable': open}));
    } on ApiError catch (e) {
      if (!mounted) return;
      setState(() => _switched = before); // never show a switch that was not saved
      showMessage(context, e);
    }
  }

  @override
  Widget build(BuildContext context) {
    final user = ref.watch(authControllerProvider).valueOrNull;
    if (user == null) return const Scaffold();
    return Scaffold(
      body: switch (_tab) {
        1 => const JobListScreen(),
        2 => const ZPage(title: 'My earnings', children: [
            ZCard(child: Text('Nothing earned yet. After each finished job you see here what the client paid, what we keep and what you get.')),
          ]),
        3 => const ProfileScreen(),
        _ => user.approved ? _today(user) : _notApproved(user),
      },
      bottomNavigationBar: BottomNavigationBar(
        currentIndex: _tab,
        onTap: (tab) => setState(() => _tab = tab),
        items: const [
          BottomNavigationBarItem(icon: Icon(Icons.home_outlined), activeIcon: Icon(Icons.home), label: 'Today'),
          BottomNavigationBarItem(icon: Icon(Icons.list_alt), label: 'My jobs'),
          BottomNavigationBarItem(icon: Icon(Icons.payments_outlined), label: 'Earnings'),
          BottomNavigationBarItem(icon: Icon(Icons.person_outline), label: 'Me'),
        ],
      ),
    );
  }

  Widget _notApproved(User user) {
    final application = ref.watch(applicationProvider);
    return ZPage(
      title: 'Hello, ${user.fullName.split(' ').first}',
      subtitle: 'More work. More money.',
      onRefresh: () async {
        await ref.read(authControllerProvider.notifier).updateProfile();
        ref.invalidate(applicationProvider);
      },
      children: application.when(
        skipLoadingOnRefresh: true,
        loading: () => const [Loading()],
        error: (e, _) => [TryAgain(error: e, onRetry: () => ref.invalidate(applicationProvider))],
        data: (mine) => [
          switch (mine.status) {
            'PENDING' => LinkCard('We are checking your application', 'You find the answer here',
                tag: const Tag('Waiting for us', mood: Mood.wait), onTap: () => context.push('/apply')),
            'REJECTED' => LinkCard('Not approved yet', 'See why, correct it and send it again',
                tag: const Tag('Needs you', mood: Mood.bad), onTap: () => context.push('/apply')),
            _ => LinkCard('Apply for work', 'Your ID, your prices and two people we can call. About 10 minutes.',
                icon: Icons.badge_outlined, onTap: () => context.push('/apply')),
          },
          const Small('Clients can find you after we have checked who you are.'),
        ],
      ),
    );
  }

  Widget _today(User user) {
    final open = _switched ?? user.isAvailable ?? false;
    final requests = ref.watch(requestsProvider);
    final coming = [
      for (final job in ref.watch(myJobsProvider).valueOrNull ?? const <Job>[])
        if (const {'ACCEPTED', 'BOOKED', 'ON_THE_WAY', 'INSPECTING', 'IN_PROGRESS', 'RETURN_DUE'}.contains(job.status)) job
    ]..sort((a, b) => a.startsAt.compareTo(b.startsAt));
    final unpriced = (ref.watch(pricesProvider).valueOrNull ?? const <PriceLine>[]).where((line) => line.priceKes == null).firstOrNull;
    return ZPage(
      title: 'Hello, ${user.fullName.split(' ').first}',
      top: MergeSemantics(
        child: Row(children: [
          Expanded(
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(open ? 'You are open for work' : 'You are not taking work',
                  style: const TextStyle(color: Colors.white, fontWeight: FontWeight.w700)),
              Text(open ? 'Clients can find and ask you' : 'Clients cannot find you now', style: const TextStyle(color: AppColors.onTeal, fontSize: 14)),
            ]),
          ),
          Switch(value: open, onChanged: (on) => _setOpen(on, open), activeTrackColor: AppColors.green, activeThumbColor: Colors.white),
        ]),
      ),
      onRefresh: () async {
        ref.invalidate(myJobsProvider);
        ref.invalidate(requestsProvider);
        await ref.read(requestsProvider.future);
      },
      children: [
        ...requests.when(
          skipLoadingOnRefresh: true,
          loading: () => const [Loading()],
          error: (e, _) => [TryAgain(error: e, onRetry: () => ref.invalidate(requestsProvider))],
          data: (list) => list.isEmpty
              ? [
                  ZCard(
                    child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 6, children: [
                      const Text('No requests yet', textAlign: TextAlign.center, style: TextStyle(fontSize: 18, fontWeight: FontWeight.w700)),
                      Text(
                          open
                              ? 'We send you an SMS as soon as a client asks you. Please answer quickly.'
                              : 'You are switched off, so clients cannot choose you.',
                          textAlign: TextAlign.center),
                    ]),
                  ),
                ]
              : [const Section('Waiting for your answer'), for (final job in list) _request(job)],
        ),
        if (coming.isNotEmpty) ...[const Section('Your next job'), JobCard(job: coming.first)],
        if (unpriced != null && (requests.valueOrNull?.isEmpty ?? false)) ...[
          const Section('Be easier to find'),
          LinkCard('Add a price for ${unpriced.service}, ${unpriced.name}', 'You are not listed for this yet', onTap: () => context.push('/prices')),
        ],
      ],
    );
  }

  Widget _request(Job job) => ZCard(
        strong: true,
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 10, children: [
          Text(job.title, style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700)),
          Text('${kenyaTime(job.startsAt)}\n${job.area}'),
          if (job.answerBy != null)
            Align(alignment: Alignment.centerLeft, child: Tag('Answer before ${kenyaTime(job.answerBy!).split(', ').last}', mood: Mood.wait)),
          if (job.youGetKes != null)
            Row(children: [
              const Expanded(child: Text('You get')),
              Text(kes(job.youGetKes!), style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700)),
            ]),
          MainButton('See the request', onPressed: () => context.push('/jobs/${job.id}')),
        ]),
      );
}
