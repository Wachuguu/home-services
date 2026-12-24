import 'package:flutter/material.dart';
import '../../../../core/utils/kenya_time.dart';
import '../../../../shared/widgets/look.dart';

/// Without a connection: what we show may have changed.
class OldNews extends StatelessWidget {
  const OldNews(this.at, {super.key});
  final DateTime at;

  @override
  Widget build(BuildContext context) => Panel('This is what we knew on ${kenyaTime(at)}. You can look, but not change anything.', title: 'No connection.');
}
