import 'package:flutter/material.dart';
import 'package:url_launcher/url_launcher.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../../../app/theme/app_colors.dart';
import '../../../../core/config/brand.dart';
import '../../../../core/config/demo.dart';
import '../../../../core/constants/api_endpoints.dart';
import '../../../../core/network/api_error.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../core/utils/validators.dart';
import '../../../../shared/widgets/look.dart';

/// The phone's own dialler or map.
Future<void> openOutside(BuildContext context, Uri address, {String cannot = 'This device cannot open it.'}) async {
  final opened = await launchUrl(address, mode: LaunchMode.externalApplication).catchError((_) => false);
  if (!opened && context.mounted) showMessage(context, cannot);
}

Future<void> call(BuildContext context, String phone) async => Demo.on
    ? showMessage(context, 'Nobody is called in the demo. In a real emergency, dial 999 yourself.')
    : openOutside(context, Uri(scheme: 'tel', path: phone), cannot: 'This device cannot call. The number is ${localPhone(phone)}.');

/// Our own number. It comes from the server, so it is in one place.
final supportPhoneProvider = FutureProvider<String>((ref) async => (await ref.read(dioClientProvider).get(ApiEndpoints.support)).data['phone']);

Future<void> callUs(BuildContext context, WidgetRef ref) async {
  try {
    final phone = await ref.read(supportPhoneProvider.future);
    if (context.mounted) await call(context, phone);
  } catch (e) {
    ref.invalidate(supportPhoneProvider);
    if (context.mounted) showMessage(context, ApiError.from(e));
  }
}

/// "Call Zeidi", as the main or the second button.
class CallUs extends ConsumerWidget {
  const CallUs({super.key, this.text = 'Call ${Brand.name}', this.main = false});
  final String text;
  final bool main;

  @override
  Widget build(BuildContext context, WidgetRef ref) =>
      main ? MainButton(text, onPressed: () => callUs(context, ref)) : SideButton(text, onPressed: () => callUs(context, ref));
}

/// 999 and 112, large.
class Emergency extends StatelessWidget {
  const Emergency({super.key});

  @override
  Widget build(BuildContext context) => Row(spacing: 10, children: [
        for (final number in const ['999', '112'])
          Expanded(
            child: OutlinedButton(
              onPressed: () => call(context, number),
              style: OutlinedButton.styleFrom(
                minimumSize: const Size.fromHeight(78),
                backgroundColor: AppColors.card,
                foregroundColor: AppColors.problem,
                side: const BorderSide(color: AppColors.problem, width: 2),
                shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
              ),
              child: Text.rich(
                  TextSpan(text: number, style: const TextStyle(fontSize: 30, height: 1.15, fontWeight: FontWeight.w800), children: const [
                    TextSpan(text: '\nCall', style: TextStyle(fontSize: 15, fontWeight: FontWeight.w600)),
                  ]),
                  textAlign: TextAlign.center),
            ),
          ),
      ]);
}
