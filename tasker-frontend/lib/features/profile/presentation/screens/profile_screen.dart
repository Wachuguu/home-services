import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../../../auth/presentation/controllers/auth_controller.dart';

/// "Me": the person's name and number, a provider's prices, and logout.
class ProfileScreen extends ConsumerWidget {
  const ProfileScreen({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final user = ref.watch(authControllerProvider).valueOrNull;
    if (user == null) return const SizedBox();
    return ZPage(title: user.fullName, subtitle: localPhone(user.phoneNumber), children: [
      if (user.role == 'PROVIDER') ...[
        LinkCard('My prices', 'You decide what your work is worth', icon: Icons.payments_outlined, onTap: () => context.push('/prices')),
        LinkCard('M-Pesa number', 'Where your earnings go', icon: Icons.phone_iphone, onTap: () => context.push('/payout-number')),
        if (!user.approved)
          LinkCard('My application', 'Your ID, prices and two people we can call', icon: Icons.badge_outlined, onTap: () => context.push('/apply')),
      ],
      SideButton('Log out', danger: true, onPressed: () => ref.read(authControllerProvider.notifier).logout()),
    ]);
  }
}
