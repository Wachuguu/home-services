import 'package:flutter/material.dart';
import '../../../../app/theme/app_colors.dart';

/// The status in plain words. The names come from docs/FLOWS.md, section 1.
class JobStatusBadge extends StatelessWidget {
  final String status;
  const JobStatusBadge({super.key, required this.status});

  static const _looks = {
    'REQUESTED': ('Finding a provider', AppColors.warning),
    'ACCEPTED': ('Accepted, not paid yet', AppColors.warning),
    'BOOKED': ('Booked', AppColors.primaryBlueLight),
    'ON_THE_WAY': ('On the way', AppColors.primaryBlueLight),
    'INSPECTING': ('Preparing the price', AppColors.primaryBlueLight),
    'IN_PROGRESS': ('Work in progress', AppColors.primaryBlueLight),
    'RETURN_DUE': ('Return visit planned', AppColors.primaryBlueLight),
    'AWAITING_CONFIRMATION': ('Finished, please confirm', AppColors.warning),
    'DISPUTED': ('Problem reported', AppColors.error),
    'COMPLETED': ('Completed', AppColors.success),
    'CANCELLED': ('Cancelled', AppColors.error),
  };

  @override
  Widget build(BuildContext context) {
    final (words, color) = _looks[status] ?? ('Please update the app', AppColors.textMuted);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: color),
      ),
      child: Text(words, style: TextStyle(color: color, fontSize: 14, fontWeight: FontWeight.bold)),
    );
  }
}
