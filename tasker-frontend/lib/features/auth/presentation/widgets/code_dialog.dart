import 'package:flutter/material.dart';
import '../../../../core/network/api_error.dart';

/// Asks for the 6-digit SMS code. Returns true once [onCode] accepted it.
/// A plain dialog until the real code screen is designed.
Future<bool> askForCode(BuildContext context,
    {required String why, required Future<void> Function(String code) onCode, Future<void> Function()? onSendAgain}) async {
  return await showDialog<bool>(
        context: context,
        barrierDismissible: false,
        builder: (_) => _CodeDialog(why: why, onCode: onCode, onSendAgain: onSendAgain),
      ) ??
      false;
}

class _CodeDialog extends StatefulWidget {
  const _CodeDialog({required this.why, required this.onCode, this.onSendAgain});

  final String why;
  final Future<void> Function(String code) onCode;
  final Future<void> Function()? onSendAgain;

  @override
  State<_CodeDialog> createState() => _CodeDialogState();
}

class _CodeDialogState extends State<_CodeDialog> {
  final _code = TextEditingController();
  String? _error;
  bool _busy = false;

  Future<void> _run(Future<void> Function() action, {bool closes = false}) async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await action();
      if (closes && mounted) Navigator.of(context).pop(true);
    } catch (e) {
      if (mounted) setState(() => _error = ApiError.from(e).message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: const Text('Enter the SMS code'),
      content: SingleChildScrollView(
        child: Column(mainAxisSize: MainAxisSize.min, crossAxisAlignment: CrossAxisAlignment.start, children: [
          Text(widget.why),
          const SizedBox(height: 16),
          TextField(
            controller: _code,
            autofocus: true,
            keyboardType: TextInputType.number,
            autofillHints: const [AutofillHints.oneTimeCode],
            decoration: InputDecoration(labelText: 'Code', errorText: _error, errorMaxLines: 4),
          ),
        ]),
      ),
      actions: [
        TextButton(onPressed: _busy ? null : () => Navigator.of(context).pop(false), child: const Text('Not now')),
        if (widget.onSendAgain != null)
          TextButton(onPressed: _busy ? null : () => _run(widget.onSendAgain!), child: const Text('Send again')),
        TextButton(
          onPressed: _busy ? null : () => _run(() => widget.onCode(_code.text.trim()), closes: true),
          child: const Text('Continue'),
        ),
      ],
    );
  }

  @override
  void dispose() {
    _code.dispose();
    super.dispose();
  }
}
