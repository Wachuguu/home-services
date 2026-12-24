import 'package:flutter/material.dart';
import 'package:url_launcher/url_launcher.dart';
import '../../../../shared/widgets/look.dart';

/// The phone's own dialler or map.
Future<void> openOutside(BuildContext context, Uri address) async {
  final opened = await launchUrl(address, mode: LaunchMode.externalApplication).catchError((_) => false);
  if (!opened && context.mounted) showMessage(context, 'This device cannot open it. The number is on the page of the job.');
}

Future<void> call(BuildContext context, String phone) => openOutside(context, Uri(scheme: 'tel', path: phone));
