import 'package:flutter/material.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../shared/widgets/look.dart';

/// Asks for a day and an hour, in Kenyan time.
Future<DateTime?> askForTime(BuildContext context) async {
  final today = DateTime.now().toUtc().add(const Duration(hours: 3));
  final day = await showDatePicker(
      context: context, firstDate: today, lastDate: today.add(const Duration(days: 89)), initialDate: today.add(const Duration(days: 1)));
  if (day == null || !context.mounted) return null;
  final time = await showTimePicker(context: context, initialTime: const TimeOfDay(hour: 9, minute: 0));
  return time == null ? null : fromKenya(day, time);
}

/// The chosen time, with a way to change it.
class TimeCard extends StatelessWidget {
  const TimeCard({super.key, required this.time, required this.onTap});
  final DateTime? time;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => ZCard(
        onTap: onTap,
        child: Row(children: [
          Expanded(
            child: Text(time == null ? 'Choose a day and time' : kenyaTime(time!), style: const TextStyle(fontWeight: FontWeight.w700)),
          ),
          if (time != null)
            const Text('Change', style: TextStyle(fontWeight: FontWeight.w700, color: AppColors.teal))
          else
            const Icon(Icons.calendar_month_outlined, color: AppColors.teal),
        ]),
      );
}

/// Small photos next to each other, and what must not be on them.
class PhotoRow extends StatelessWidget {
  const PhotoRow({super.key, required this.photos, this.onAdd, this.onRemove});
  final List<Widget> photos;
  final VoidCallback? onAdd;
  final void Function(int index)? onRemove;

  @override
  Widget build(BuildContext context) => Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 10, children: [
        if (photos.isNotEmpty)
          Wrap(spacing: 10, runSpacing: 10, children: [
            for (final (i, photo) in photos.indexed)
              Column(children: [
                ClipRRect(borderRadius: BorderRadius.circular(10), child: photo),
                if (onRemove != null) QuietButton('Remove', danger: true, onPressed: () => onRemove!(i)),
              ]),
          ]),
        if (onAdd != null) ...[
          SideButton('Add a photo', onPressed: onAdd),
          const Small('No phone numbers, addresses, papers or people on the photo.'),
        ],
      ]);
}
