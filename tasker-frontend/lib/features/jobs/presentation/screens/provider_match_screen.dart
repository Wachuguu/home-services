import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../core/network/api_error.dart';
import '../../../../shared/widgets/app_scaffold.dart';
import '../../../../shared/widgets/gradient_app_bar.dart';
import '../../../../shared/widgets/try_again.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/provider_match.dart';
import '../controllers/job_controller.dart';
import '../widgets/provider_match_card.dart';

final _providersProvider = FutureProvider.autoDispose
    .family<List<ProviderMatch>, String>((ref, jobId) => ref.read(jobRemoteDsProvider).providers(jobId));

/// The client compares providers for one job and asks one of them (BOOK-02).
class ProviderMatchScreen extends ConsumerStatefulWidget {
  final String jobId;
  const ProviderMatchScreen({super.key, required this.jobId});

  @override
  ConsumerState<ProviderMatchScreen> createState() => _ProviderMatchScreenState();
}

class _ProviderMatchScreenState extends ConsumerState<ProviderMatchScreen> {
  String? _asking;

  Future<void> _ask(ProviderMatch provider) async {
    setState(() => _asking = provider.providerId);
    try {
      await ref.read(jobRemoteDsProvider).choose(widget.jobId, provider.providerId, provider.priceKes);
      refreshJobs(ref, widget.jobId);
      if (mounted) context.pushReplacement('/jobs/${widget.jobId}');
    } on ApiError catch (e) {
      // A changed price or a provider who just left: show why, and the list as it is now.
      ref.invalidate(_providersProvider(widget.jobId));
      if (mounted) showMessage(context, e);
    } finally {
      if (mounted) setState(() => _asking = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final list = _providersProvider(widget.jobId);
    final quote = ref.watch(jobProvider(widget.jobId)).value?.pricingType == 'QUOTE';
    return AppScaffold(
      appBar: const GradientAppBar(title: 'Choose a provider'),
      body: ref.watch(list).when(
            loading: () => const Center(child: CircularProgressIndicator()),
            error: (e, _) => TryAgain(error: e, onRetry: () => ref.invalidate(list)),
            data: (providers) => RefreshIndicator(
              onRefresh: () => ref.refresh(list.future),
              child: ListView(
                padding: const EdgeInsets.all(20),
                children: [
                  if (providers.isEmpty)
                    const Text('Nobody is available for this job right now. Pull down to look again, or try another time.',
                        textAlign: TextAlign.center, style: TextStyle(fontSize: 16))
                  else
                    const Text('You pay only after the provider says yes. Cancel free until then.', style: TextStyle(fontSize: 16)),
                  for (final provider in providers) ...[
                    const SizedBox(height: 16),
                    ProviderMatchCard(
                      provider: provider,
                      priceLabel: quote ? 'Call-out fee' : 'Price',
                      isLoading: _asking == provider.providerId,
                      onSelect: () => _asking == null ? _ask(provider) : null,
                    ),
                  ],
                ],
              ),
            ),
          ),
    );
  }
}
