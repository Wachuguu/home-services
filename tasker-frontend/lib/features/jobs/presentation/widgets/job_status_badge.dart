import 'package:flutter/material.dart';
import '../../../../shared/widgets/look.dart';

/// The status in plain words. The names come from docs/FLOWS.md, section 1.
class JobStatusBadge extends StatelessWidget {
  const JobStatusBadge({super.key, required this.status});
  final String status;

  static const _looks = {
    'REQUESTED': ('Finding a provider', Mood.wait),
    'ACCEPTED': ('Accepted, not paid yet', Mood.wait),
    'BOOKED': ('Booked', Mood.good),
    'ON_THE_WAY': ('On the way', Mood.good),
    'INSPECTING': ('Preparing the price', Mood.good),
    'IN_PROGRESS': ('Work in progress', Mood.good),
    'RETURN_DUE': ('Return visit planned', Mood.good),
    'AWAITING_CONFIRMATION': ('Finished, please confirm', Mood.wait),
    'DISPUTED': ('Problem reported', Mood.bad),
    'COMPLETED': ('Completed', Mood.good),
    'CANCELLED': ('Cancelled', Mood.plain),
  };

  @override
  Widget build(BuildContext context) {
    final (words, mood) = _looks[status] ?? ('Please update the app', Mood.plain);
    return Tag(words, mood: mood);
  }
}
