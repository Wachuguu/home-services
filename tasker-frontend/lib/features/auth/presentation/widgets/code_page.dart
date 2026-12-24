import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../../../../core/network/api_error.dart';
import '../../../../shared/widgets/look.dart';

/// Asks for a 6-digit code on top of what someone was doing. Returns true once [onCode] accepted it.
/// [why] is always shown: people should know what a security step protects them from (docs/SECURITY.md).
Future<bool> askForCode(BuildContext context,
    {String title = 'Check your messages',
    required String subtitle,
    String label = 'Code',
    required String why,
    String? setupKey,
    required String button,
    required Future<void> Function(String code) onCode,
    Future<void> Function()? onSendAgain}) async {
  return await Navigator.of(context).push<bool>(MaterialPageRoute(
        builder: (_) => _CodePage(
            title: title, subtitle: subtitle, label: label, why: why, setupKey: setupKey, button: button, onCode: onCode, onSendAgain: onSendAgain),
      )) ??
      false;
}

class _CodePage extends StatefulWidget {
  const _CodePage(
      {required this.title,
      required this.subtitle,
      required this.label,
      required this.why,
      required this.setupKey,
      required this.button,
      required this.onCode,
      required this.onSendAgain});

  final String title, subtitle, label, why, button;
  final String? setupKey;
  final Future<void> Function(String code) onCode;
  final Future<void> Function()? onSendAgain;

  @override
  State<_CodePage> createState() => _CodePageState();
}

class _CodePageState extends State<_CodePage> {
  final _code = TextEditingController();
  String? _error;
  bool _busy = false;

  @override
  void dispose() {
    _code.dispose();
    super.dispose();
  }

  Future<void> _run(Future<void> Function() action, {bool closes = false}) async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await action();
      if (!mounted) return;
      closes ? Navigator.of(context).pop(true) : showMessage(context, 'We sent a new code.');
    } catch (e) {
      if (mounted) setState(() => _error = ApiError.from(e).message);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final key = widget.setupKey;
    return Scaffold(
      body: ZPage(
        title: widget.title,
        subtitle: widget.subtitle,
        back: 'Back',
        onBack: () => Navigator.of(context).pop(false),
        bottom: [
          MainButton(widget.button, busy: _busy, onPressed: () => _run(() => widget.onCode(_code.text.replaceAll(' ', '')), closes: true)),
          if (widget.onSendAgain != null) QuietButton('Send a new code', onPressed: _busy ? null : () => _run(widget.onSendAgain!)),
        ],
        children: [
          if (key != null) ...[
            const Text('Add a new account in your authenticator app, choose "Enter a setup key", and type this key:'),
            ZCard(strong: true, child: SelectableText(key.replaceAllMapped(RegExp('.{4}'), (four) => '${four[0]} ').trim(), style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w700))),
            SideButton('Copy the key', onPressed: () async {
              await Clipboard.setData(ClipboardData(text: key));
              if (context.mounted) showMessage(context, 'Copied. Keep it secret.');
            }),
          ],
          ZField(widget.label,
              controller: _code, focus: true, keyboard: TextInputType.number, autofill: const [AutofillHints.oneTimeCode], error: _error),
          Panel(widget.why),
        ],
      ),
    );
  }
}
