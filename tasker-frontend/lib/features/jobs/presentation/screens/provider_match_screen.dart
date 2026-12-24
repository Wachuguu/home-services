import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/utils/money.dart';
import '../../../../shared/widgets/look.dart';
import '../../../categories/presentation/controllers/category_controller.dart';
import '../../data/datasources/job_remote_ds.dart';
import '../../domain/models/job.dart';
import '../../domain/models/provider_match.dart';
import '../controllers/job_controller.dart';
import '../widgets/booking_parts.dart';

final _providersProvider = FutureProvider.autoDispose
    .family<List<ProviderMatch>, String>((ref, jobId) => ref.read(jobRemoteDsProvider).providers(jobId));

/// The client compares providers for one job and asks one of them (BOOK-02). Size and time can still change here.
class ProviderMatchScreen extends ConsumerStatefulWidget {
  final String jobId;
  const ProviderMatchScreen({super.key, required this.jobId});

  @override
  ConsumerState<ProviderMatchScreen> createState() => _ProviderMatchScreenState();
}

class _ProviderMatchScreenState extends ConsumerState<ProviderMatchScreen> {
  String? _chosen;
  bool _busy = false;

  void _loadAgain() => ref.invalidate(_providersProvider(widget.jobId));

  Future<void> _ask(ProviderMatch provider) async {
    setState(() => _busy = true);
    try {
      await ref.read(jobRemoteDsProvider).choose(widget.jobId, provider.providerId, provider.priceKes);
      refreshJobs(ref, widget.jobId);
      if (mounted) context.pushReplacement('/jobs/${widget.jobId}');
    } on ApiError catch (e) {
      _loadAgain(); // a changed price or a provider who just left: show why, and the list as it is now
      if (mounted) showMessage(context, e);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _change(Map<String, dynamic> body) async {
    setState(() => _busy = true);
    try {
      await ref.read(jobRemoteDsProvider).change(widget.jobId, body);
      refreshJobs(ref, widget.jobId);
      _loadAgain();
    } on ApiError catch (e) {
      if (mounted) showMessage(context, e);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _changeTime() async {
    final time = await askForTime(context);
    if (time != null) await _change({'startsAt': time.toIso8601String()});
  }

  @override
  Widget build(BuildContext context) {
    final job = ref.watch(jobProvider(widget.jobId)).valueOrNull;
    final list = ref.watch(_providersProvider(widget.jobId));
    final providers = list.valueOrNull ?? const [];
    final chosen = providers.where((p) => p.providerId == _chosen).firstOrNull ?? providers.firstOrNull;
    final quote = job?.pricingType == 'QUOTE';
    return Scaffold(
      body: ZPage(
        light: true,
        title: job != null && job.service.toLowerCase().contains('clean') ? 'Who should clean?' : 'Who should come?',
        back: 'Back',
        onRefresh: () => ref.refresh(_providersProvider(widget.jobId).future),
        bottom: [
          if (chosen != null) ...[
            Text.rich(TextSpan(children: [
              TextSpan(
                  text: quote ? '${kes(chosen.priceKes)} call-out fee. ' : '${kes(chosen.priceKes)} in total. ',
                  style: const TextStyle(fontWeight: FontWeight.w700)),
              TextSpan(text: 'You pay only after ${chosen.name} says yes. Cancel free until then.'),
            ])),
            MainButton('Ask ${chosen.name}', busy: _busy, onPressed: () => _ask(chosen)),
          ],
        ],
        children: [
          if (job != null) ..._details(job),
          ...list.when(
            skipLoadingOnRefresh: true,
            loading: () => const [Loading()],
            error: (e, _) => [TryAgain(error: e, onRetry: _loadAgain)],
            data: (_) => [
              if (providers.isEmpty)
                const ZCard(child: Text('Nobody is available for this job right now. Pull down to look again, or try another time.')),
              for (final provider in providers)
                _Provider(
                    provider: provider,
                    quote: quote,
                    selected: provider == chosen,
                    onTap: () => setState(() => _chosen = provider.providerId)),
            ],
          ),
        ],
      ),
    );
  }

  List<Widget> _details(Job job) {
    final sizes = ref.watch(categoryControllerProvider).valueOrNull?.where((s) => s.id == job.serviceId).firstOrNull?.sizes ?? const [];
    return [
      if (sizes.isNotEmpty)
        Choices(
          all: {for (final size in sizes) size.id: size.name},
          chosen: sizes.where((size) => size.name == job.size).firstOrNull?.id,
          onChoose: _busy ? null : (size) => _change({'sizeId': size}),
        )
      else
        Text(job.title, style: const TextStyle(fontWeight: FontWeight.w700)),
      TimeCard(time: job.startsAt, onTap: _busy ? null : _changeTime),
    ];
  }
}

/// One provider to choose from: the full price, rating and rough distance. Only checked providers are ever listed.
class _Provider extends StatelessWidget {
  const _Provider({required this.provider, required this.quote, required this.selected, required this.onTap});
  final ProviderMatch provider;
  final bool quote, selected;
  final VoidCallback onTap;

  static const _tints = [Color(0xFFF7D6A6), Color(0xFFC3DFD9), Color(0xFFE2DCEF)];

  @override
  Widget build(BuildContext context) {
    final p = provider;
    return Semantics(
      selected: selected,
      button: true,
      child: ZCard(
        selected: selected,
        onTap: onTap,
        child: Row(spacing: 14, children: [
          CircleAvatar(
            radius: 27,
            backgroundColor: _tints[p.name.codeUnits.fold(0, (sum, c) => sum + c) % _tints.length],
            child: ExcludeSemantics(
                child: Text(p.name.characters.first.toUpperCase(),
                    style: const TextStyle(fontSize: 20, fontWeight: FontWeight.w800, color: AppColors.ink))),
          ),
          Expanded(
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(p.name, style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w700)),
              Text(p.reviews == 0
                  ? 'New, no ratings yet'
                  : '${p.rating.toStringAsFixed(1)} stars, ${p.reviews} ${p.reviews == 1 ? 'review' : 'reviews'}'),
              Small(['ID checked', if (p.distanceKm != null) 'about ${p.distanceKm} km'].join(', ')),
            ]),
          ),
          // Very large letters make the price smaller instead of cutting it off.
          ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 120),
            child: FittedBox(
              fit: BoxFit.scaleDown,
              child: Column(crossAxisAlignment: CrossAxisAlignment.end, children: [
                if (quote) const Small('Call-out fee'),
                Text(kes(p.priceKes), style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700)),
              ]),
            ),
          ),
        ]),
      ),
    );
  }
}
