import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/config/demo.dart';
import '../../../demo/demo.dart';
import '../../../../shared/widgets/zeidi_logo.dart';

/// Shown only while the saved login is read. The router leaves it by itself, so it never holds anyone up.
class SplashScreen extends StatelessWidget {
  const SplashScreen({super.key});

  @override
  Widget build(BuildContext context) => const _Teal(children: []);
}

/// The first page for someone who is not logged in.
class WelcomeScreen extends StatelessWidget {
  const WelcomeScreen({super.key});

  @override
  Widget build(BuildContext context) => Demo.on ? const _Teal(children: [DemoStart()]) : _Teal(children: [
        FilledButton(
          onPressed: () => context.go('/client-home'),
          style: FilledButton.styleFrom(
            minimumSize: const Size.fromHeight(56),
            backgroundColor: Colors.white,
            foregroundColor: AppColors.teal,
            shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
            textStyle: const TextStyle(fontFamily: 'Plus Jakarta Sans', fontSize: 17, fontWeight: FontWeight.w700),
          ),
          child: const Text('Find someone'),
        ),
        OutlinedButton(
          onPressed: () => context.push('/register?as=provider'),
          style: OutlinedButton.styleFrom(
            minimumSize: const Size.fromHeight(56),
            foregroundColor: Colors.white,
            side: const BorderSide(color: AppColors.onTeal),
            shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
            textStyle: const TextStyle(fontFamily: 'Plus Jakarta Sans', fontSize: 17, fontWeight: FontWeight.w700),
          ),
          child: const Text('I want to work with ${Brand.name}'),
        ),
        TextButton(
          onPressed: () => context.push('/login'),
          style: TextButton.styleFrom(foregroundColor: Colors.white),
          child: const Text('I already have an account'),
        ),
        const Text('Look around first. No account needed.', textAlign: TextAlign.center, style: TextStyle(fontSize: 15, color: AppColors.onTeal)),
      ]);
}

class _Teal extends StatelessWidget {
  const _Teal({required this.children});
  final List<Widget> children;

  @override
  Widget build(BuildContext context) => Scaffold(
        backgroundColor: AppColors.teal,
        body: SafeArea(
          child: LayoutBuilder(
            builder: (context, space) => SingleChildScrollView(
              child: Center(
                child: ConstrainedBox(
                  constraints: BoxConstraints(minHeight: space.maxHeight, maxWidth: 480),
                  child: Padding(
                    padding: const EdgeInsets.fromLTRB(24, 48, 24, 20),
                    child: Column(mainAxisAlignment: MainAxisAlignment.spaceBetween, crossAxisAlignment: CrossAxisAlignment.stretch, children: [
                      const Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                        ZeidiLogo(),
                        SizedBox(height: 18),
                        Text(Brand.slogan, style: TextStyle(fontSize: 28, fontWeight: FontWeight.w700, color: Colors.white)),
                        SizedBox(height: 6),
                        Text('Trusted cleaners near you, at a price you see first.', style: TextStyle(fontSize: 17, color: AppColors.onTeal)),
                        SizedBox(height: 24),
                      ]),
                      Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 10, children: children),
                    ]),
                  ),
                ),
              ),
            ),
          ),
        ),
      );
}
