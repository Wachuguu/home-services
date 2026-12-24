import 'package:flutter/material.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/utils/money.dart';
import '../../../auth/presentation/widgets/gradient_button.dart';
import '../../domain/models/provider_match.dart';

/// One provider to choose from: the full price, rating and rough distance.
class ProviderMatchCard extends StatelessWidget {
  final ProviderMatch provider;

  /// "Price", or "Call-out fee" on a quote job, where the final price is not known yet (A-08).
  final String priceLabel;
  final bool isLoading;
  final VoidCallback onSelect;

  const ProviderMatchCard(
      {super.key, required this.provider, required this.priceLabel, required this.isLoading, required this.onSelect});

  @override
  Widget build(BuildContext context) {
    final rating = provider.reviews == 0
        ? 'New, no ratings yet'
        : '${provider.rating.toStringAsFixed(1)} stars, ${provider.reviews} ${provider.reviews == 1 ? 'review' : 'reviews'}';
    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: AppColors.backgroundSurface,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: AppColors.borderSubtle),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Expanded(child: Text(provider.name, style: const TextStyle(fontWeight: FontWeight.bold, fontSize: 18))),
              Column(crossAxisAlignment: CrossAxisAlignment.end, children: [
                Text(priceLabel, style: const TextStyle(color: AppColors.textSecondary, fontSize: 14)),
                Text(kes(provider.priceKes), style: const TextStyle(fontWeight: FontWeight.bold, fontSize: 18)),
              ]),
            ],
          ),
          const SizedBox(height: 8),
          Text(rating, style: const TextStyle(color: AppColors.textSecondary)),
          // Only checked providers are ever listed.
          Text(['ID checked', if (provider.distanceKm != null) 'about ${provider.distanceKm} km away'].join(', '),
              style: const TextStyle(color: AppColors.textSecondary)),
          const SizedBox(height: 16),
          GradientButton(text: 'Ask ${provider.name}', isLoading: isLoading, onPressed: onSelect),
        ],
      ),
    );
  }
}
