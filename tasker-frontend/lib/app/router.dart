import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../features/auth/domain/models/user.dart';
import '../features/auth/presentation/controllers/auth_controller.dart';
import '../features/auth/presentation/screens/splash_screen.dart';
import '../features/auth/presentation/screens/login_screen.dart';
import '../features/auth/presentation/screens/register_screen.dart';
import '../features/home/presentation/screens/client_home_screen.dart';
import '../features/home/presentation/screens/provider_home_screen.dart';
import '../features/categories/presentation/screens/category_grid_screen.dart';
import '../features/jobs/presentation/screens/create_job_screen.dart';
import '../features/jobs/presentation/screens/job_detail_screen.dart';
import '../features/jobs/presentation/screens/job_list_screen.dart';
import '../features/jobs/presentation/screens/provider_match_screen.dart';
import '../features/payment/presentation/screens/payment_screen.dart';
import '../features/profile/presentation/screens/profile_screen.dart';

/// Open to everyone. All other pages need a login.
const _publicPages = {'/client-home', '/categories'};
const _loginPages = {'/login', '/register'};

String _home(User user) => user.role == 'CLIENT' ? '/client-home' : '/provider-home';

/// The page someone wanted before they had to log in. Only pages inside the app.
String? _wanted(Uri page) {
  final from = page.queryParameters['from'];
  return from != null && from.startsWith('/') && !from.startsWith('//') ? from : null;
}

/// Moves by itself when someone logs in or out.
final routerProvider = Provider<GoRouter>((ref) {
  final navigator = GlobalKey<NavigatorState>();
  final changed = ValueNotifier(0);
  ref.onDispose(changed.dispose);
  ref.listen(authControllerProvider.select((auth) => (auth.isLoading, auth.value?.id)), (_, __) => changed.value++);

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
      final user = auth.value;
      if (user == null) {
        if (page == '/') return wanted ?? '/login';
        return _publicPages.contains(page) || _loginPages.contains(page) ? null : withWanted('/login');
      }
      if (page != '/' && !_loginPages.contains(page)) return null;
      return wanted ?? _home(user);
    },
    routes: [
      GoRoute(
        path: '/',
        builder: (context, state) => const SplashScreen(),
      ),
      GoRoute(
        path: '/login',
        builder: (context, state) => const LoginScreen(),
      ),
      GoRoute(
        path: '/register',
        builder: (context, state) => const RegisterScreen(),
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
        path: '/categories',
        builder: (context, state) => const CategoryGridScreen(),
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
        path: '/jobs',
        builder: (context, state) => const JobListScreen(),
      ),
      GoRoute(
        path: '/providers/nearby/:categoryId',
        builder: (context, state) => ProviderMatchScreen(
          categoryId: state.pathParameters['categoryId']!,
          jobId: state.uri.queryParameters['jobId'] ?? (state.extra as String?),
        ),
      ),
      GoRoute(
        path: '/payment/:jobId',
        builder: (context, state) => PaymentScreen(jobId: state.pathParameters['jobId']!),
      ),
      GoRoute(
        path: '/profile',
        builder: (context, state) => const ProfileScreen(),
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
      router.go(_home(ref.read(authControllerProvider).value!));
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
      final now = ref.read(authControllerProvider).value;
      if (now != null && now.id != before) router.go(_home(now));
    }
  });
  return router;
});
