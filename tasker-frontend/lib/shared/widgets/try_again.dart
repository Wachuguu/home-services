import 'package:flutter/material.dart';
import '../../core/network/api_error.dart';

/// What went wrong, in plain words, with a way to try again.
class TryAgain extends StatelessWidget {
  final Object error;
  final VoidCallback onRetry;
  const TryAgain({super.key, required this.error, required this.onRetry});

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(mainAxisSize: MainAxisSize.min, children: [
          Text('${ApiError.from(error)}', textAlign: TextAlign.center, style: const TextStyle(fontSize: 16)),
          const SizedBox(height: 16),
          ElevatedButton(onPressed: onRetry, child: const Text('Try again')),
        ]),
      ),
    );
  }
}

/// Shows a message at the bottom of the screen.
void showMessage(BuildContext context, Object message) =>
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('$message')));
