import 'package:flutter/material.dart';
import '../../core/config/brand.dart';

// Copied from docs/design/logo/zeidi-symbol-white.svg and zeidi-name-white.svg. The logo is final: do not change the shapes.
const _strike = 'M9 34 91 18 50 57.5 91 66 9 82 50 42.5Z';
const _name = 'M3.5 80.0V67.6L44.7 18.7L47.1 25.7H4.4V10.0H64.7V22.4L23.5 71.3L21.1 64.3H66.2V80.0Z '
    'M77.9 80.0V10.0H132.8V25.3H97.5V64.7H134.1V80.0Z M96.1 51.9V37.1H128.6V51.9Z M148.1 80.0V10.0H167.9V80.0Z '
    'M185.0 80.0V10.0H218.1Q229.7 10.0 238.5 14.3Q247.3 18.6 252.2 26.4Q257.2 34.2 257.2 45.0Q257.2 55.7 252.2 63.6'
    'Q247.3 71.4 238.5 75.7Q229.7 80.0 218.1 80.0Z M204.8 64.2H217.3Q223.3 64.2 227.8 62.0Q232.2 59.7 234.7 55.4'
    'Q237.2 51.0 237.2 45.0Q237.2 38.9 234.7 34.6Q232.2 30.3 227.8 28.0Q223.3 25.8 217.3 25.8H204.8Z M270.6 80.0V10.0H290.4V80.0Z';

/// The white logo: the strike above the name. It plays its opening once, and never makes anyone wait.
class ZeidiLogo extends StatefulWidget {
  const ZeidiLogo({super.key});

  static bool _played = false;

  @override
  State<ZeidiLogo> createState() => _ZeidiLogoState();
}

class _ZeidiLogoState extends State<ZeidiLogo> with SingleTickerProviderStateMixin {
  late final _time = AnimationController(vsync: this, duration: const Duration(milliseconds: 750));

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (_time.isAnimating || _time.isCompleted) return;
    if (ZeidiLogo._played || MediaQuery.of(context).disableAnimations) {
      _time.value = 1; // someone who asked their phone for less movement sees the finished logo at once
    } else {
      _time.forward();
    }
    ZeidiLogo._played = true;
  }

  @override
  void dispose() {
    _time.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Semantics(
      label: Brand.name,
      image: true,
      child: AnimatedBuilder(
        animation: _time,
        builder: (context, _) {
          final strike = (_time.value / 0.53).clamp(0.0, 1.0);
          final name = Curves.easeOut.transform(((_time.value - 0.53) / 0.47).clamp(0.0, 1.0));
          return Column(crossAxisAlignment: CrossAxisAlignment.start, mainAxisSize: MainAxisSize.min, children: [
            CustomPaint(size: const Size(260, 207), painter: _Shape(_strike, const Rect.fromLTWH(6, 15, 88, 70), shown: strike)),
            const SizedBox(height: 36),
            ClipRect(
              child: CustomPaint(size: const Size(226, 56), painter: _Shape(_name, const Rect.fromLTWH(0, 8, 300, 74), moved: name - 1)),
            ),
          ]);
        },
      ),
    );
  }
}

class _Shape extends CustomPainter {
  _Shape(this.path, this.box, {this.shown = 1, this.moved = 0});

  final String path;
  final Rect box;

  /// How much is revealed from the left, and how far it still has to slide in. Both in parts of the width.
  final double shown, moved;

  @override
  void paint(Canvas canvas, Size size) {
    canvas
      ..clipRect(Rect.fromLTWH(0, 0, size.width * shown, size.height))
      ..translate(size.width * moved, 0)
      ..scale(size.width / box.width)
      ..translate(-box.left, -box.top)
      ..drawPath(_read(path), Paint()..color = Colors.white);
  }

  /// Reads the few SVG commands our logo uses: M, L, H, V, Q and Z.
  static Path _read(String text) {
    final path = Path()..fillType = PathFillType.evenOdd;
    var x = 0.0, y = 0.0;
    for (final part in RegExp(r'([MLHVQZ])([^MLHVQZ]*)').allMatches(text)) {
      final n = [for (final m in RegExp(r'[\d.]+').allMatches(part[2]!)) double.parse(m[0]!)];
      switch (part[1]) {
        case 'M' || 'L':
          for (var i = 0; i + 1 < n.length; i += 2) {
            x = n[i];
            y = n[i + 1];
            part[1] == 'M' && i == 0 ? path.moveTo(x, y) : path.lineTo(x, y);
          }
        case 'H':
          path.lineTo(x = n[0], y);
        case 'V':
          path.lineTo(x, y = n[0]);
        case 'Q':
          path.quadraticBezierTo(n[0], n[1], x = n[2], y = n[3]);
        case 'Z':
          path.close();
      }
    }
    return path;
  }

  @override
  bool shouldRepaint(_Shape old) => old.shown != shown || old.moved != moved;
}
