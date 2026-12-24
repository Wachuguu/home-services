import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../../provider/presentation/provider_data.dart';
import '../../domain/models/job.dart';
import '../widgets/sending.dart';

/// More work than the first price covers. The client pays it before it is done.
class ExtraLabourScreen extends ConsumerStatefulWidget {
  const ExtraLabourScreen({super.key, required this.jobId});
  final String jobId;

  @override
  ConsumerState<ExtraLabourScreen> createState() => _ExtraLabourScreenState();
}

class _ExtraLabourScreenState extends ConsumerState<ExtraLabourScreen> with Sending {
  final _price = TextEditingController(), _why = TextEditingController();
  Uint8List? _photo;

  @override
  void dispose() {
    _price.dispose();
    _why.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => whenPossible(widget.jobId, 'More work found', 'SEND_CHANGE', _page);

  Widget _page(Job job, String client) {
    final limits = job.work!.limits!;
    final (before, most) = (job.work!.labourKes!, limits.mostLabourKes!);
    final extra = PriceInputs.read(_price.text);
    final good = extra != null && extra > 0 && extra <= most;
    return ZPage(
      title: 'More work found',
      subtitle: 'Agreed until now: ${kes(before)}',
      back: 'Your job',
      onBack: () => leave(job.id),
      bottom: [
        Small('$client answers within ${limits.answerMinutes} minutes. If the answer is no, do only the work that is paid.', center: true),
        MainButton(good ? 'Ask for ${kes(extra)}' : 'Ask $client',
            busy: busy,
            onPressed: good && _why.text.trim().isNotEmpty && _photo != null
                ? () => send(job.id, (jobs) => jobs.sendChange(job.id, 'EXTRA_LABOUR', labour: extra, reason: _why.text.trim(), photo: _photo))
                : null),
      ],
      children: [
        ZField('Extra labour',
            controller: _price,
            keyboard: TextInputType.number,
            hint: 'KES',
            helper: '${kes(most)} at most on this job.',
            error: _price.text.trim().isEmpty || good ? null : 'Write an amount up to ${kes(most)}.',
            onChanged: (_) => setState(() {})),
        ZField('Why?', controller: _why, lines: 3, maxLength: 500, onChanged: (_) => setState(() {})),
        PhotoCard('Photo that shows why', photo: _photo, onPhoto: busy ? null : (photo) => setState(() => _photo = photo)),
        if (good) InfoCard([('You then get', kes(limits.youGet(before + extra)))]),
      ],
    );
  }
}
