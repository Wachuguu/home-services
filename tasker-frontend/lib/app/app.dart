import 'package:flutter/material.dart';
import '../core/config/brand.dart';
import '../core/config/demo.dart';
import '../features/demo/demo.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'router.dart';
import 'theme/app_theme.dart';

/// The whole app: its name, look and pages.
class HomeServicesApp extends ConsumerWidget {
  const HomeServicesApp({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final goRouter = ref.watch(routerProvider);
    return MaterialApp.router(
      title: Brand.name,
      theme: AppTheme.light,
      routerConfig: goRouter,
      debugShowCheckedModeBanner: false,
      builder: Demo.on ? (context, page) => DemoFrame(child: page!) : null,
    );
  }
}
