import 'package:flutter/material.dart';
import '../../../../core/config/brand.dart';
import 'package:flutter_animate/flutter_animate.dart';
import '../../../../app/theme/app_colors.dart';

/// Shown only while the saved login is read. The router leaves it by itself.
class SplashScreen extends StatelessWidget {
  const SplashScreen({super.key});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.backgroundPrimary,
      body: Center(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            ShaderMask(
              shaderCallback: (bounds) => AppColors.heroGradient.createShader(bounds),
              child: const Text(
                Brand.name,
                style: TextStyle(
                  fontSize: 48,
                  fontWeight: FontWeight.bold,
                  color: Colors.white,
                  letterSpacing: 2,
                ),
              ),
            ).animate().fade(duration: 800.ms).scale(duration: 800.ms),
            const SizedBox(height: 16),
            const Text(
              Brand.slogan,
              style: TextStyle(color: AppColors.textSecondary, fontSize: 16),
            ).animate().fade(delay: 400.ms),
          ],
        ),
      ),
    );
  }
}
