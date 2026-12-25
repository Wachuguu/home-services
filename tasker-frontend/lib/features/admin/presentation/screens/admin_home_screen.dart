import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../shared/widgets/look.dart';
import '../../../profile/presentation/screens/profile_screen.dart';
import '../admin_data.dart';
import '../queue_words.dart';
import 'numbers_screen.dart';

/// Where an admin starts: everything that needs a decision, safety first and then the earliest deadline (ADM-01).
class AdminHomeScreen extends ConsumerStatefulWidget {
  const AdminHomeScreen({super.key});

  @override
  ConsumerState<AdminHomeScreen> createState() => _AdminHomeScreenState();
}

class _AdminHomeScreenState extends ConsumerState<AdminHomeScreen> with Deciding {
  int _tab = 0;
  String _group = 'ALL';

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
    final waiting = ref.watch(adminPageProvider(ApiEndpoints.adminQueue));
    final all = [for (final it in waiting.valueOrNull as List? ?? []) it as Map<String, dynamic>];
    int count(String group) => all.where((it) => group == 'ALL' || it['group'] == group).length;
    final next = all.map((it) => timeOf(it['dueAt'])).nonNulls.fold<DateTime?>(null, (a, b) => a == null || b.isBefore(a) ? b : a);
    return ZPage(
      title: 'To do',
      subtitle: waiting.hasValue ? ['${all.length} open', if (next != null) 'next deadline ${_left(next).$1.toLowerCase()}'].join(', ') : null,
      onRefresh: () => ref.refresh(adminPageProvider(ApiEndpoints.adminQueue).future),
      children: waiting.when(
        skipLoadingOnRefresh: true,
        loading: () => const [Loading()],
        error: (e, _) => [TryAgain(error: e, onRetry: () => ref.invalidate(adminPageProvider(ApiEndpoints.adminQueue)))],
        data: (_) => [
          if (all.isEmpty) const ZCard(child: Text('Nothing is waiting for you.')) else
            Choices<String>(
                all: {for (final (key, name) in const [('ALL', 'All'), ('MONEY', 'Money'), ('PEOPLE', 'People'), ('JOBS', 'Jobs')]) key: '$name ${count(key)}'},
                chosen: _group, onChoose: (group) => setState(() => _group = group)),
          for (final it in all) if (_group == 'ALL' || it['group'] == _group) _line(it),
        ],
      ),
    );
  }

  Widget _line(Map<String, dynamic> it) {
    final (title, address) = queueLine(it);
    final (words, mood) = _left(timeOf(it['dueAt'])!);
    return LinkCard(title, it['kind'] == 'DIFFERENCE' ? it['detail'] : [it['service'], if (it['kind'] != 'APPLICATION' && it['kind'] != 'PAYOUT_NUMBER') it['name']].nonNulls.join(', '),
        tag: Tag(words, mood: mood), onTap: () => address == null ? _close(it) : context.push(address));
  }

  /// How long there is to decide.
  static (String, Mood) _left(DateTime due) {
    final minutes = due.difference(DateTime.now()).inMinutes;
    return minutes < 0 ? ('Late', Mood.bad) : (minutes < 120 ? 'In ${howLong(minutes)}' : minutes < 24 * 60 ? 'In ${minutes ~/ 60} hours' : 'By ${kenyaSoon(due)}', minutes < 120 ? Mood.bad : minutes < 720 ? Mood.wait : Mood.plain);
  }

  Future<void> _close(Map<String, dynamic> it) async {
    final reason = await askForWords(context, title: 'The nightly check', text: it['detail'], label: 'What was the reason?', send: 'Close it');
    if (reason != null) await act('admin/differences/${it['id']}/close', {'reason': reason});
  }
}
