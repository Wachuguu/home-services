import 'package:flutter/material.dart';
import 'package:go_router/go_router.dart';
import '../../app/theme/app_colors.dart';
import '../../core/network/api_error.dart';

// The building blocks of every screen (docs/design/DESIGN.md). Screens are put together from these,
// so sizes, colours and spacing are decided only here.

/// One page: a header, content that scrolls, and the main button fixed at the bottom.
class ZPage extends StatelessWidget {
  const ZPage({
    super.key,
    required this.title,
    this.subtitle,
    this.back,
    this.onBack,
    this.top,
    this.light = false,
    required this.children,
    this.bottom = const [],
    this.onRefresh,
  });

  final String title;
  final String? subtitle;

  /// Where the way back leads, for example "Home". No way back on the first page of a tab.
  final String? back;
  final VoidCallback? onBack;

  /// Something above the title, such as the switch of a provider.
  final Widget? top;

  /// Without the deep teal behind the header.
  final bool light;
  final List<Widget> children;
  final List<Widget> bottom;
  final Future<void> Function()? onRefresh;

  @override
  Widget build(BuildContext context) {
    final color = light ? AppColors.teal : Colors.white;
    // Not a lazy list: a form can only check fields that exist, also those scrolled out of sight.
    Widget list = SingleChildScrollView(
      padding: EdgeInsets.fromLTRB(20, light ? 4 : 20, 20, 20),
      physics: const AlwaysScrollableScrollPhysics(),
      child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
        for (final child in children) Padding(padding: const EdgeInsets.only(bottom: 14), child: child),
      ]),
    );
    if (onRefresh != null) list = RefreshIndicator(onRefresh: onRefresh!, child: list);
    return Material(
      color: AppColors.page,
      child: Column(children: [
        Container(
          width: double.infinity,
          color: light ? AppColors.page : AppColors.teal,
          child: SafeArea(
            bottom: false,
            child: _Narrow(
              child: Padding(
                padding: EdgeInsets.fromLTRB(20, 12, 20, light ? 10 : 20),
                child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                  if (back != null)
                    TextButton.icon(
                      onPressed: onBack ?? () => context.canPop() ? context.pop() : context.go('/'),
                      style: TextButton.styleFrom(foregroundColor: color, padding: const EdgeInsets.only(right: 16)),
                      icon: const Icon(Icons.arrow_back_ios_new, size: 18),
                      label: Text(back!),
                    ),
                  if (top != null) Padding(padding: const EdgeInsets.only(bottom: 10), child: top),
                  Semantics(
                    header: true,
                    child: Text(title,
                        style: TextStyle(
                            fontSize: 28, height: 1.15, fontWeight: FontWeight.w800, letterSpacing: -0.5, color: light ? AppColors.ink : color)),
                  ),
                  if (subtitle != null)
                    Padding(
                      padding: const EdgeInsets.only(top: 6),
                      child: Text(subtitle!, style: TextStyle(fontSize: 16, color: light ? AppColors.inkSoft : AppColors.onTeal)),
                    ),
                ]),
              ),
            ),
          ),
        ),
        Expanded(child: _Narrow(child: SizedBox.expand(child: list))), // short pages start at the top
        if (bottom.isNotEmpty)
          SafeArea(
            top: false,
            child: _Narrow(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(20, 8, 20, 16),
                child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, mainAxisSize: MainAxisSize.min, spacing: 8, children: bottom),
              ),
            ),
          ),
      ]),
    );
  }
}

/// Keeps lines readable on a computer.
class _Narrow extends StatelessWidget {
  const _Narrow({required this.child});
  final Widget child;

  @override
  Widget build(BuildContext context) =>
      Center(heightFactor: 1, child: ConstrainedBox(constraints: const BoxConstraints(maxWidth: 560), child: SizedBox(width: double.infinity, child: child)));
}

/// A page that is still loading, or that could not load.
class ZWaiting extends StatelessWidget {
  const ZWaiting({super.key, required this.title, this.back, this.error, this.onRetry});
  final String title;
  final String? back;
  final Object? error;
  final VoidCallback? onRetry;

  @override
  Widget build(BuildContext context) => ZPage(title: title, back: back, children: [
        if (error == null) const Loading() else TryAgain(error: error!, onRetry: onRetry!),
      ]);
}

class Loading extends StatelessWidget {
  const Loading({super.key});

  @override
  Widget build(BuildContext context) =>
      const Padding(padding: EdgeInsets.all(40), child: Center(child: CircularProgressIndicator(semanticsLabel: 'Loading')));
}

/// The one solid button of a screen. It says what happens, for example "Pay KES 1,800".
class MainButton extends StatelessWidget {
  const MainButton(this.text, {super.key, required this.onPressed, this.busy = false});
  final String text;
  final VoidCallback? onPressed;
  final bool busy;

  @override
  Widget build(BuildContext context) => FilledButton(
        onPressed: busy ? null : onPressed,
        style: FilledButton.styleFrom(
          minimumSize: const Size.fromHeight(56),
          backgroundColor: AppColors.teal,
          disabledBackgroundColor: AppColors.border,
          disabledForegroundColor: AppColors.inkSoft,
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
          textStyle: const TextStyle(fontFamily: 'Plus Jakarta Sans', fontSize: 17, fontWeight: FontWeight.w700),
        ),
        child: busy
            ? const SizedBox.square(dimension: 24, child: CircularProgressIndicator(strokeWidth: 2.5, semanticsLabel: 'Please wait'))
            : Text(text, textAlign: TextAlign.center),
      );
}

/// Another choice next to the main one. [danger] is for ending or refusing something.
class SideButton extends StatelessWidget {
  const SideButton(this.text, {super.key, required this.onPressed, this.danger = false});
  final String text;
  final VoidCallback? onPressed;
  final bool danger;

  @override
  Widget build(BuildContext context) {
    final color = danger ? AppColors.problem : AppColors.teal;
    return OutlinedButton(
      onPressed: onPressed,
      style: OutlinedButton.styleFrom(
        minimumSize: const Size.fromHeight(50),
        backgroundColor: AppColors.card,
        foregroundColor: color,
        side: BorderSide(color: color, width: 1.5),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(8)),
        textStyle: const TextStyle(fontFamily: 'Plus Jakarta Sans', fontSize: 16, fontWeight: FontWeight.w700),
      ),
      child: Text(text, textAlign: TextAlign.center),
    );
  }
}

/// A small step that is not the point of the screen.
class QuietButton extends StatelessWidget {
  const QuietButton(this.text, {super.key, required this.onPressed, this.danger = false});
  final String text;
  final VoidCallback? onPressed;
  final bool danger;

  @override
  Widget build(BuildContext context) => TextButton(
        onPressed: onPressed,
        style: danger ? TextButton.styleFrom(foregroundColor: AppColors.problem) : null,
        child: Text(text, textAlign: TextAlign.center),
      );
}

/// A text field with its name above it. A password can be shown while typing.
class ZField extends StatefulWidget {
  const ZField(this.label,
      {super.key,
      required this.controller,
      this.hint,
      this.helper,
      this.error,
      this.secret = false,
      this.keyboard,
      this.autofill,
      this.maxLength,
      this.lines = 1,
      this.focus = false,
      this.validator,
      this.onChanged});

  final String label;
  final TextEditingController controller;
  final String? hint, helper, error;
  final bool secret, focus;
  final TextInputType? keyboard;
  final Iterable<String>? autofill;
  final int? maxLength;
  final int lines;
  final String? Function(String?)? validator;
  final ValueChanged<String>? onChanged;

  @override
  State<ZField> createState() => _ZFieldState();
}

class _ZFieldState extends State<ZField> {
  late bool _hidden = widget.secret;

  @override
  Widget build(BuildContext context) {
    final w = widget;
    return Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
      Row(children: [
        Expanded(child: ExcludeSemantics(child: Text(w.label, style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w700)))),
        if (w.secret)
          TextButton(
            onPressed: () => setState(() => _hidden = !_hidden),
            child: Text(_hidden ? 'Show' : 'Hide', semanticsLabel: _hidden ? 'Show the password' : 'Hide the password'),
          ),
      ]),
      if (!w.secret) const SizedBox(height: 6),
      MergeSemantics(
        child: Semantics(
          label: w.label,
          child: TextFormField(
            key: ValueKey(w.label),
            controller: w.controller,
            obscureText: _hidden,
            autofocus: w.focus,
            keyboardType: w.keyboard,
            autofillHints: w.autofill,
            maxLength: w.maxLength,
            maxLines: w.lines,
            onChanged: w.onChanged,
            validator: w.validator,
            style: const TextStyle(fontSize: 17),
            // The counter appears only when space is nearly used up.
            buildCounter: (context, {required currentLength, required isFocused, required maxLength}) =>
                maxLength != null && currentLength > maxLength * 0.8 ? Text('$currentLength/$maxLength') : null,
            decoration: InputDecoration(hintText: w.hint, helperText: w.helper, errorText: w.error),
          ),
        ),
      ),
    ]);
  }
}

/// A white card. [strong] marks the one that matters most on the screen.
class ZCard extends StatelessWidget {
  const ZCard({super.key, required this.child, this.strong = false, this.selected = false, this.done = false, this.onTap});
  final Widget child;

  /// [done] is something that is there already.
  final bool strong, selected, done;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => Material(
        color: selected || done ? AppColors.selected : AppColors.card,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(10),
          side: selected
              ? const BorderSide(color: AppColors.teal, width: 2)
              : strong
                  ? const BorderSide(color: AppColors.green, width: 2)
                  : const BorderSide(color: AppColors.border),
        ),
        clipBehavior: Clip.antiAlias,
        child: InkWell(onTap: onTap, child: Padding(padding: const EdgeInsets.all(15), child: child)),
      );
}

/// A card that opens something: a title, a line below it, and an arrow.
class LinkCard extends StatelessWidget {
  const LinkCard(this.title, this.text, {super.key, this.icon, this.tag, required this.onTap});
  final String title, text;
  final IconData? icon;
  final Widget? tag;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => ZCard(
        onTap: onTap,
        child: Row(spacing: 12, children: [
          if (icon != null) Icon(icon, size: 32, color: AppColors.teal),
          Expanded(
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, spacing: 2, children: [
              Text(title, style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w700)),
              Small(text),
              if (tag != null) Padding(padding: const EdgeInsets.only(top: 6), child: tag),
            ]),
          ),
          const Icon(Icons.chevron_right, color: AppColors.inkSoft),
        ]),
      );
}

/// Lines of "name: value" in one card.
class InfoCard extends StatelessWidget {
  const InfoCard(this.lines, {super.key});
  final List<(String, String)> lines;

  @override
  Widget build(BuildContext context) => ZCard(
        child: Column(spacing: 10, children: [
          for (final (name, value) in lines)
            Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Expanded(flex: 2, child: Text(name)),
              const SizedBox(width: 12),
              Expanded(flex: 3, child: Text(value, textAlign: TextAlign.right, style: const TextStyle(fontWeight: FontWeight.w700))),
            ]),
        ]),
      );
}

/// The most important number of a screen.
class BigNumber extends StatelessWidget {
  const BigNumber({super.key, required this.name, required this.value, required this.text, this.spaced = false});
  final String name, value, text;

  /// Digits apart, to read a code aloud.
  final bool spaced;

  @override
  Widget build(BuildContext context) => ZCard(
        strong: true,
        child: SizedBox(
          width: double.infinity,
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Text(name),
            Text(value,
                semanticsLabel: spaced ? value.split('').join(' ') : null,
                style: TextStyle(fontSize: spaced ? 44 : 32, height: 1.25, fontWeight: FontWeight.w800, letterSpacing: spaced ? 6 : null)),
            Small(text),
          ]),
        ),
      );
}

/// The one fact or question of a short screen, with a line or two below it. The second part of a line is bold.
class Fact extends StatelessWidget {
  const Fact(this.value, this.lines, {super.key, this.question = false});
  final String value;
  final List<(String, String?)> lines;

  /// Words instead of an amount, so a little smaller.
  final bool question;

  @override
  Widget build(BuildContext context) => Padding(
        padding: const EdgeInsets.fromLTRB(4, 28, 4, 8),
        child: Column(spacing: 10, children: [
          Text(value,
              textAlign: TextAlign.center,
              style: TextStyle(fontSize: question ? 28 : 40, height: 1.2, fontWeight: FontWeight.w800, letterSpacing: question ? -0.5 : -1)),
          for (final (text, strong) in lines)
            Text.rich(TextSpan(text: text, children: [if (strong != null) TextSpan(text: strong, style: const TextStyle(fontWeight: FontWeight.w700))]),
                textAlign: TextAlign.center, style: const TextStyle(fontSize: 19, color: AppColors.inkSoft)),
        ]),
      );
}

/// Explains something on a soft green panel.
class Panel extends StatelessWidget {
  const Panel(this.text, {super.key, this.title});
  final String text;
  final String? title;

  @override
  Widget build(BuildContext context) => Container(
        padding: const EdgeInsets.all(15),
        decoration: BoxDecoration(color: AppColors.soft, borderRadius: BorderRadius.circular(10)),
        child: Text.rich(TextSpan(children: [
          if (title != null) TextSpan(text: '$title ', style: const TextStyle(fontWeight: FontWeight.w700)),
          TextSpan(text: text),
        ])),
      );
}

class Section extends StatelessWidget {
  const Section(this.text, {super.key});
  final String text;

  @override
  Widget build(BuildContext context) => Semantics(
      header: true,
      child: Padding(
          padding: const EdgeInsets.only(top: 4), child: Text(text, style: const TextStyle(fontSize: 19, fontWeight: FontWeight.w700))));
}

class Small extends StatelessWidget {
  const Small(this.text, {super.key, this.center = false, this.bad = false});
  final String text;
  final bool center, bad;

  @override
  Widget build(BuildContext context) => Text(text,
      textAlign: center ? TextAlign.center : null, style: TextStyle(fontSize: 14, height: 1.4, color: bad ? AppColors.problem : AppColors.inkSoft));
}

enum Mood { plain, good, wait, bad }

/// A short word about the state of something. The words carry the meaning, the colour only helps.
class Tag extends StatelessWidget {
  const Tag(this.text, {super.key, this.mood = Mood.plain});
  final String text;
  final Mood mood;

  @override
  Widget build(BuildContext context) {
    final (back, front) = switch (mood) {
      Mood.plain => (const Color(0xFFE7ECEA), AppColors.ink),
      Mood.good => (AppColors.soft, const Color(0xFF14593A)),
      Mood.wait => (const Color(0xFFFBEBCB), const Color(0xFF6B4600)),
      Mood.bad => (const Color(0xFFF9E1DE), const Color(0xFF96281E)),
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 4),
      decoration: BoxDecoration(color: back, borderRadius: BorderRadius.circular(6)),
      child: Text(text, style: TextStyle(fontSize: 14, fontWeight: FontWeight.w700, color: front)),
    );
  }
}

/// Choices next to each other. One is chosen.
class Choices<T> extends StatelessWidget {
  const Choices({super.key, required this.all, required this.chosen, required this.onChoose});
  final Map<T, String> all;
  final T? chosen;
  final ValueChanged<T>? onChoose;

  @override
  Widget build(BuildContext context) => Wrap(spacing: 8, runSpacing: 8, children: [
        for (final MapEntry(:key, :value) in all.entries)
          Semantics(
            selected: key == chosen,
            button: true,
            child: Material(
              color: key == chosen ? AppColors.teal : AppColors.card,
              shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(8), side: BorderSide(color: key == chosen ? AppColors.teal : AppColors.border, width: 1.5)),
              child: InkWell(
                onTap: onChoose == null ? null : () => onChoose!(key),
                child: Container(
                  constraints: const BoxConstraints(minHeight: 48),
                  padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
                  child: Text(value, style: TextStyle(fontWeight: FontWeight.w700, color: key == chosen ? Colors.white : AppColors.ink)),
                ),
              ),
            ),
          ),
      ]);
}

/// One of several whole lines. Only one is chosen.
class Pick extends StatelessWidget {
  const Pick(this.title, {super.key, this.text, this.value, required this.chosen, required this.onTap});
  final String title;
  final String? text, value;
  final bool chosen;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => Semantics(
        inMutuallyExclusiveGroup: true,
        checked: chosen,
        child: ZCard(
          selected: chosen,
          onTap: onTap,
          child: Row(spacing: 12, children: [
            Icon(chosen ? Icons.radio_button_checked : Icons.radio_button_off, color: chosen ? AppColors.teal : AppColors.inkSoft),
            Expanded(
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                Text(title, style: const TextStyle(fontWeight: FontWeight.w700)),
                if (text != null) Small(text!),
              ]),
            ),
            if (value != null) Text(value!, style: const TextStyle(fontWeight: FontWeight.w700)),
          ]),
        ),
      );
}

/// A tick box with a whole sentence to tap on.
class Tick extends StatelessWidget {
  const Tick(this.text, {super.key, required this.value, required this.onChanged});
  final String text;
  final bool value;
  final ValueChanged<bool> onChanged;

  @override
  Widget build(BuildContext context) => CheckboxListTile(
        value: value,
        onChanged: (on) => onChanged(on ?? false),
        title: Text(text, style: const TextStyle(fontSize: 15, fontWeight: FontWeight.w700)),
        controlAffinity: ListTileControlAffinity.leading,
        contentPadding: EdgeInsets.zero,
      );
}

/// What went wrong, in plain words, with a way to try again.
class TryAgain extends StatelessWidget {
  const TryAgain({super.key, required this.error, required this.onRetry});
  final Object error;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) => ZCard(
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 14, children: [
          Text('${ApiError.from(error)}', textAlign: TextAlign.center),
          SideButton('Try again', onPressed: onRetry),
        ]),
      );
}

/// Checks every field, and moves to the first one that needs attention.
bool formIsReady(GlobalKey<FormState> form) {
  final wrong = form.currentState!.validateGranularly();
  if (wrong.isEmpty) return true;
  Scrollable.ensureVisible(wrong.first.context, alignment: 0.3, duration: const Duration(milliseconds: 250));
  return false;
}

/// Shows a message at the bottom of the screen.
void showMessage(BuildContext context, Object message) =>
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('$message')));

/// A question from the bottom of the screen. [build] gives what stands below the title.
Future<T?> askBelow<T>(BuildContext context, {required String title, required List<Widget> Function(BuildContext context, StateSetter setState) build}) =>
    showModalBottomSheet<T>(
      context: context,
      isScrollControlled: true,
      shape: const RoundedRectangleBorder(),
      backgroundColor: AppColors.card,
      builder: (context) => SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(20, 28, 20, 24),
          child: StatefulBuilder(
            builder: (context, setState) => Column(mainAxisSize: MainAxisSize.min, crossAxisAlignment: CrossAxisAlignment.stretch, spacing: 12, children: [
              Text(title, style: const TextStyle(fontSize: 24, height: 1.2, fontWeight: FontWeight.w800)),
              ...build(context, setState),
            ]),
          ),
        ),
      ),
    );

/// A few words from the bottom of the screen. Empty when the person went back.
Future<String?> askForWords(BuildContext context, {required String title, String? text, required String label, required String send}) async {
  final words = TextEditingController();
  final answer = await askBelow<String>(context, title: title, build: (context, setState) => [
    if (text != null) Text(text, style: const TextStyle(fontSize: 17)),
    Padding(
      padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
      child: ZField(label, controller: words, lines: 3, maxLength: 500, onChanged: (_) => setState(() {})),
    ),
    MainButton(send, onPressed: words.text.trim().isEmpty ? null : () => Navigator.pop(context, words.text.trim())),
    SideButton('Go back', onPressed: () => Navigator.pop(context)),
  ]);
  // The sheet still shows the field while it slides away.
  Future<void>.delayed(const Duration(seconds: 1), words.dispose);
  return answer;
}

/// Asks before something that cannot be undone. The safe choice is the solid button.
Future<bool> areYouSure(BuildContext context, {required String title, required String text, required String yes, required String no}) async =>
    await askBelow<bool>(context, title: title, build: (context, _) => [
      Text(text, style: const TextStyle(fontSize: 17)),
      MainButton(no, onPressed: () => Navigator.pop(context, false)),
      SideButton(yes, danger: true, onPressed: () => Navigator.pop(context, true)),
    ]) ??
    false;

/// Steps in order: those before [now] are done, [now] is happening, the rest comes later.
class StepList extends StatelessWidget {
  const StepList(this.steps, {super.key, required this.now});
  final List<(String text, String? time)> steps;
  final int now;

  @override
  Widget build(BuildContext context) => Column(spacing: 12, children: [
        for (final (i, (text, time)) in steps.indexed)
          MergeSemantics(
            child: Row(spacing: 12, children: [
              Container(
                width: 26,
                height: 26,
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  color: i < now ? AppColors.success : i == now ? AppColors.green : AppColors.card,
                  border: Border.all(width: 2.5, color: i < now ? AppColors.success : i == now ? AppColors.teal : const Color(0xFFA9B1AD)),
                ),
                child: i < now ? const Icon(Icons.check, size: 16, color: Colors.white, semanticLabel: 'Done') : null,
              ),
              Expanded(
                child: Text(text,
                    style: TextStyle(fontWeight: i == now ? FontWeight.w800 : FontWeight.w400, color: i <= now ? AppColors.ink : AppColors.inkSoft)),
              ),
              // A long one may use two lines, so that it also fits with large letters.
              if (time != null)
                if (time.length < 6) Small(time) else Expanded(child: Align(alignment: Alignment.centerRight, child: Small(time))),
            ]),
          ),
      ]);
}
