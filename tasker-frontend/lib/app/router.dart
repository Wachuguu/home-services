import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../core/config/demo.dart';
import '../features/auth/domain/models/user.dart';
import '../features/auth/presentation/controllers/auth_controller.dart';
import '../features/admin/presentation/screens/admin_home_screen.dart';
import '../features/admin/presentation/screens/case_screen.dart';
import '../features/admin/presentation/screens/check_number_screen.dart';
import '../features/admin/presentation/screens/check_provider_screen.dart';
import '../features/admin/presentation/screens/history_screen.dart';
import '../features/admin/presentation/screens/money_screens.dart';
import '../features/auth/presentation/screens/welcome_screen.dart';
import '../features/provider/presentation/screens/apply_screen.dart';
import '../features/provider/presentation/screens/payout_number_screens.dart';
import '../features/provider/presentation/screens/prices_screen.dart';
import '../features/auth/presentation/screens/login_screen.dart';
import '../features/auth/presentation/screens/register_screen.dart';
import '../features/home/presentation/screens/client_home_screen.dart';
import '../features/home/presentation/screens/provider_home_screen.dart';
import '../features/jobs/presentation/screens/answer_report_screen.dart';
import '../features/jobs/presentation/screens/at_the_door_screen.dart';
import '../features/jobs/presentation/screens/create_job_screen.dart';
import '../features/jobs/presentation/screens/job_detail_screen.dart';
import '../features/jobs/presentation/screens/job_list_screen.dart';
import '../features/jobs/presentation/screens/no_one_here_screen.dart';
import '../features/jobs/presentation/screens/provider_match_screen.dart';
import '../features/jobs/presentation/screens/details_screen.dart';
import '../features/jobs/presentation/screens/extra_labour_screen.dart';
import '../features/jobs/presentation/screens/price_screen.dart';
import '../features/jobs/presentation/screens/problem_screens.dart';
import '../features/jobs/presentation/screens/return_screen.dart';
import '../features/jobs/presentation/screens/size_screen.dart';
import '../features/jobs/presentation/screens/shopping_list_screen.dart';
import '../features/payment/presentation/screens/payment_screen.dart';

/// Open to everyone. All other pages need a login.
const _publicPages = {'/client-home'};
const _loginPages = {'/welcome', '/login', '/register'};

String _home(User user) => switch (user.role) { 'CLIENT' => '/client-home', 'ADMIN' => '/admin', _ => '/provider-home' };

/// The page someone wanted before they had to log in. Only pages inside the app.
String? _wanted(Uri page) {
  final from = page.queryParameters['from'];
  return from != null && from.startsWith('/') && !from.startsWith('//') ? from : null;
}

/// Every page and its address. Moves by itself when someone logs in or out.
final routerProvider = Provider<GoRouter>((ref) {
  final navigator = GlobalKey<NavigatorState>();
  final changed = ValueNotifier(0);
  ref.onDispose(changed.dispose);
  ref.listen(authControllerProvider.select((auth) => (auth.isLoading, auth.valueOrNull?.id)), (_, __) => changed.value++);

  final router = GoRouter(
    navigatorKey: navigator,
    initialLocation: '/',
    refreshListenable: changed,
    redirect: (context, state) {
      final auth = ref.read(authControllerProvider);
      final page = state.matchedLocation;
      final wanted = _wanted(state.uri);
      String withWanted(String path) => Uri(path: path, queryParameters: {'from': wanted ?? state.uri.toString()}).toString();

      if (auth.isLoading) return page == '/' ? null : withWanted('/');
      final user = auth.valueOrNull;
      if (user == null) {
        if (Demo.on) return page == '/welcome' ? null : '/welcome';
        if (page == '/') return wanted ?? '/welcome';
        return _publicPages.contains(page) || _loginPages.contains(page) ? null : withWanted('/login');
      }
      // The server refuses everyone else anyway. This only avoids showing an empty page.
      if (page.startsWith('/admin') && user.role != 'ADMIN') return _home(user);
      if (page != '/' && !_loginPages.contains(page)) return null;
      return wanted ?? _home(user);
    },
    routes: [
      GoRoute(
        path: '/',
        builder: (context, state) => const SplashScreen(),
      ),
      GoRoute(
        path: '/welcome',
        builder: (context, state) => const WelcomeScreen(),
      ),
      GoRoute(
        path: '/login',
        builder: (context, state) => const LoginScreen(),
      ),
      GoRoute(
        path: '/register',
        builder: (context, state) => RegisterScreen(asProvider: state.uri.queryParameters['as'] == 'provider'),
      ),
      GoRoute(
        path: '/client-home',
        builder: (context, state) => const ClientHomeScreen(),
      ),
      GoRoute(
        path: '/provider-home',
        builder: (context, state) => const ProviderHomeScreen(),
      ),
      GoRoute(
        path: '/apply',
        builder: (context, state) => const ApplyScreen(),
      ),
      GoRoute(
        path: '/prices',
        builder: (context, state) => const PricesScreen(),
      ),
      GoRoute(
        path: '/payout-number',
        builder: (context, state) => const PayoutNumberScreen(),
      ),
      GoRoute(
        path: '/payout-number/lost',
        builder: (context, state) => const LostNumberScreen(),
      ),
      GoRoute(
        path: '/admin/cases/:id',
        builder: (context, state) => CaseScreen(caseId: state.pathParameters['id']!),
      ),
      GoRoute(
        path: '/admin/jobs/:id',
        builder: (context, state) => HistoryScreen(jobId: state.pathParameters['id']!),
      ),
      GoRoute(
        path: '/admin/approvals/:id',
        builder: (context, state) => ApprovalScreen(id: state.pathParameters['id']!),
      ),
      GoRoute(
        path: '/admin/money/:kind/:id',
        builder: (context, state) => MoneyScreen(kind: state.pathParameters['kind']!, id: state.pathParameters['id']!),
      ),
      GoRoute(
        path: '/admin/payout-numbers/:id',
        builder: (context, state) => CheckNumberScreen(id: state.pathParameters['id']!),
      ),
      GoRoute(
        path: '/admin',
        builder: (context, state) => const AdminHomeScreen(),
      ),
      GoRoute(
        path: '/admin/providers/:id',
        builder: (context, state) => CheckProviderScreen(providerId: state.pathParameters['id']!),
      ),
      GoRoute(
        path: '/jobs/create/:categoryId',
        builder: (context, state) => CreateJobScreen(categoryId: state.pathParameters['categoryId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId',
        builder: (context, state) => JobDetailScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId/arrive',
        builder: (context, state) => AtTheDoorScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId/no-one-here',
        builder: (context, state) => NoOneHereScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId/details',
        builder: (context, state) => DetailsScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId/problem',
        builder: (context, state) => ProblemScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId/tell',
        builder: (context, state) => TellScreen(jobId: state.pathParameters['jobId']!, kind: state.uri.queryParameters['kind']),
      ),
      GoRoute(
        path: '/jobs/:jobId/answer',
        builder: (context, state) => AnswerReportScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId/price',
        builder: (context, state) => PriceScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId/size',
        builder: (context, state) => SizeScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId/extra-labour',
        builder: (context, state) => ExtraLabourScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId/return',
        builder: (context, state) => ReturnScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs/:jobId/shopping-list',
        builder: (context, state) => ShoppingListScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/jobs',
        builder: (context, state) => const JobListScreen(),
      ),
      GoRoute(
        path: '/jobs/:jobId/providers',
        builder: (context, state) => ProviderMatchScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/payment/:jobId',
        builder: (context, state) => PaymentScreen(jobId: state.pathParameters['jobId']!),
      ),
    ],
  );
  ref.onDispose(router.dispose);

  // The login ended while someone was busy: log in on top, so the screen below keeps what was typed.
  Route<void>? onTop;
  String? before;
  ref.listen(userIdProvider, (before, now) {
    if (now == null) {
      if (before != null) router.go('/login'); // logged out
    } else if (before == null && onTop == null) {
      // The redirect above cannot close pages that were opened on top, such as login and sign-up.
      final open = router.routerDelegate.currentConfiguration;
      final pages = [open.uri, ...open.matches.whereType<ImperativeRouteMatch>().map((match) => match.matches.uri)];
      if (pages.length == 1) return;
      final wanted = pages.map(_wanted).nonNulls.lastOrNull;
      router.go(_home(ref.read(authControllerProvider).valueOrNull!));
      // On top of home, so that Back leads home.
      if (wanted != null) WidgetsBinding.instance.addPostFrameCallback((_) => router.push(wanted));
    }
  });
  ref.listen(loginNeededAgainProvider, (_, needed) {
    final top = navigator.currentState;
    if (top == null) return;
    if (needed && onTop == null) {
      before = ref.read(userIdProvider);
      onTop = MaterialPageRoute<void>(
          fullscreenDialog: true, builder: (_) => const PopScope(canPop: false, child: LoginScreen(again: true)));
      top.push(onTop!);
    } else if (!needed && onTop != null) {
      if (onTop!.isActive) top.removeRoute(onTop!);
      onTop = null;
      final now = ref.read(authControllerProvider).valueOrNull;
      if (now != null && now.id != before) router.go(_home(now));
    }
  });
  return router;
});
