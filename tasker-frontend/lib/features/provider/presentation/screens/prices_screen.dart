import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../shared/widgets/look.dart';
import '../price_fields.dart';
import '../provider_data.dart';

/// A provider decides what their work is worth, inside the range of an admin (PRICE-02).
class PricesScreen extends ConsumerStatefulWidget {
  const PricesScreen({super.key});

  @override
  ConsumerState<PricesScreen> createState() => _PricesScreenState();
}

class _PricesScreenState extends ConsumerState<PricesScreen> {
  final _inputs = PriceInputs();
  bool _busy = false;

  @override
  void dispose() {
    _inputs.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    setState(() => _busy = true);
    try {
      await ask(() => ref.read(dioClientProvider).put(ApiEndpoints.myPrices, data: {'prices': _inputs.body}));
      ref.invalidate(pricesProvider);
      if (mounted) showMessage(context, 'Your prices are saved.');
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e.fields.values.firstOrNull ?? e.message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final prices = ref.watch(pricesProvider);
    final lines = prices.valueOrNull;
    if (lines == null) {
      return Scaffold(body: ZWaiting(title: 'My prices', back: 'Back', error: prices.error, onRetry: () => ref.invalidate(pricesProvider)));
    }
    return Scaffold(
      body: ZPage(
        title: 'My prices',
        subtitle: 'You decide what your work is worth',
        back: 'Back',
        bottom: [
          const Small('Clients pay exactly this. Each request shows what you get after our commission. New prices never change jobs you already agreed.'),
          MainButton('Save my prices', busy: _busy, onPressed: _inputs.valid ? _save : null),
        ],
        children: [PriceFields(lines: lines, inputs: _inputs, onChanged: () => setState(() {}))],
      ),
    );
  }
}
