import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';
import '../admin_data.dart';

/// A provider lost the old payout number. An admin compares the ID with the face and the name (A-33).
class CheckNumberScreen extends ConsumerStatefulWidget {
  const CheckNumberScreen({super.key, required this.id});
  final String id;

  @override
  ConsumerState<CheckNumberScreen> createState() => _CheckNumberScreenState();
}

class _CheckNumberScreenState extends ConsumerState<CheckNumberScreen> with Deciding {
  bool _open = false, _compared = false;

  String get _path => ApiEndpoints.adminPayoutNumber(widget.id);

  @override
  Widget build(BuildContext context) => whenThere(_path, 'Lost number', (it) {
        if (it['status'] != 'PENDING') return gone('Lost number');
        return ZPage(
          title: it['provider'],
          subtitle: 'Asked ${kenyaTime(timeOf(it['askedAt'])!)}',
          back: 'To do',
          onBack: leave,
          bottom: [
            MainButton('Use the new number', busy: busy, onPressed: _compared ? () => act('$_path/approve', {'idChecked': true, 'reason': 'ID, face and name match'}, done: 'Saved.') : null),
            SideButton('Refuse', danger: true, onPressed: busy ? null : _refuse),
          ],
          children: [
            if (_open)
              Row(spacing: 10, children: [
                for (final (kind, label) in const [('ID', 'ID'), ('SELFIE', 'Face')]) Expanded(child: Center(child: PrivatePhoto('$_path/files/$kind', size: 140, label: label))),
              ])
            else ...[
              SideButton('Open the ID and the face photo', onPressed: () => setState(() => _open = true)),
              const Small('Each time you open them is recorded.'),
            ],
            InfoCard([('Old number', localPhone(it['oldNumber'])), ('New number', localPhone(it['newNumber'])), ('Login number', localPhone(it['accountPhone']))]),
            Tick('ID, face and name match', value: _compared, onChanged: _open ? (on) => setState(() => _compared = on) : (_) => showMessage(context, 'Open the photos first.')),
          ],
        );
      });

  Future<void> _refuse() async {
    final reason = await askForWords(context, title: 'Why not?', text: 'Only admins see the reason.', label: 'In a few words', send: 'Refuse');
    if (reason != null) await act('$_path/refuse', {'reason': reason}, done: 'Refused. Nothing changed.');
  }
}
