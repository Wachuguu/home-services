import 'package:flutter/material.dart';
import '../../../core/utils/money.dart';
import '../../../shared/widgets/look.dart';
import 'provider_data.dart';

/// A price for each size, hour or visit. The allowed range is shown before anything is refused.
class PriceFields extends StatelessWidget {
  const PriceFields({super.key, required this.lines, required this.inputs, required this.onChanged});
  final List<PriceLine> lines;
  final PriceInputs inputs;
  final VoidCallback onChanged;

  @override
  Widget build(BuildContext context) => Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 14, children: [
        for (final service in {for (final line in lines) line.service}) ...[
          Section(service),
          ZCard(
            child: Column(spacing: 12, children: [
              for (final line in lines.where((l) => l.service == service)) _line(line),
            ]),
          ),
        ],
      ]);

  Widget _line(PriceLine line) {
    final field = inputs.of(line);
    final ok = PriceInputs.allowed(line, field.text);
    final range = '${kes(line.minKes)} to ${kes(line.maxKes).substring(4)}';
    return Row(spacing: 12, children: [
      Expanded(
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(line.name, style: const TextStyle(fontWeight: FontWeight.w700)),
          Small(ok ? (field.text.trim().isEmpty ? '$range. Empty: you are not listed' : range) : 'Choose $range', bad: !ok),
        ]),
      ),
      SizedBox(
        width: 112,
        child: MergeSemantics(
          child: Semantics(
            label: '${line.service}, ${line.name}, price in shillings',
            child: TextField(
              key: ValueKey('price ${line.serviceId} ${line.sizeId}'),
              controller: field,
              keyboardType: TextInputType.number,
              textAlign: TextAlign.right,
              style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w700),
              decoration: InputDecoration(error: ok ? null : const SizedBox.shrink()),
              onChanged: (_) => onChanged(),
            ),
          ),
        ),
      ),
    ]);
  }
}
