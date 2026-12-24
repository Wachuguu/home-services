import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/photos/photos.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../../provider/presentation/provider_data.dart';
import '../../domain/models/job.dart';
import '../widgets/sending.dart';

/// The home is bigger or smaller than booked. The provider picks a size, and never types an amount.
class SizeScreen extends ConsumerStatefulWidget {
  const SizeScreen({super.key, required this.jobId});
  final String jobId;

  @override
  ConsumerState<SizeScreen> createState() => _SizeScreenState();
}

class _SizeScreenState extends ConsumerState<SizeScreen> with Sending {
  int? _size;
  Uint8List? _photo;

  @override
  Widget build(BuildContext context) => whenPossible(widget.jobId, 'Size is different', 'SEND_CHANGE', _page);

  Widget _page(Job job, String client) {
    final limits = job.work!.limits!;
    final paid = job.priceKes!;
    final prices = ref.watch(pricesProvider);
    final mayBeBigger = !DateTime.now().isAfter(limits.sizeUntil!);
    final sizes = [
      for (final line in prices.valueOrNull ?? const <PriceLine>[])
        if ('${line.serviceId}' == job.serviceId && line.size != job.size && line.priceKes != null && line.priceKes != paid && (mayBeBigger || line.priceKes! < paid)) line
    ];
    final chosen = sizes.where((line) => line.sizeId == _size).firstOrNull;
    final bigger = chosen != null && chosen.priceKes! > paid;
    return ZPage(
      title: 'Size is different',
      subtitle: 'Booked and paid: ${job.size}, ${kes(paid)}',
      back: 'Your job',
      onBack: () => leave(job.id),
      bottom: [
        Small(
            bigger
                ? 'Possible until ${kenyaHour(limits.sizeUntil!)}. Until $client pays, do only the ${job.size}.'
                : 'Nothing changes before $client agrees.',
            center: true),
        MainButton('Ask $client',
            busy: busy,
            onPressed: chosen == null || bigger && _photo == null
                ? null
                : () => send(job.id, (jobs) => jobs.sendChange(job.id, 'SIZE', sizeId: chosen.sizeId, photo: bigger ? _photo : null))),
      ],
      children: [
        if (prices.hasError && !prices.hasValue)
          TryAgain(error: prices.error!, onRetry: () => ref.invalidate(pricesProvider))
        else if (!prices.hasValue)
          const Loading()
        else if (sizes.isEmpty)
          const Panel('You have no price for another size, so nothing can change. You can add prices on your home page.')
        else ...[
          const Text('What size is it really?', style: TextStyle(fontWeight: FontWeight.w700)),
          for (final line in sizes)
            Pick(line.size!,
                text: line.priceKes! > paid ? '$client pays ${kes(line.priceKes! - paid)} more' : '$client gets ${kes(paid - line.priceKes!)} back',
                value: kes(line.priceKes!),
                chosen: line == chosen,
                onTap: busy ? null : () => setState(() => _size = line.sizeId)),
          if (!mayBeBigger) const Small('It is too late to say that it is bigger.'),
        ],
        if (bigger) PhotoCard('Photo that shows the size', photo: _photo, onPhoto: busy ? null : (photo) => setState(() => _photo = photo)),
        if (chosen != null) InfoCard([('You then get', kes(limits.youGet(chosen.priceKes!)))]),
      ],
    );
  }
}
