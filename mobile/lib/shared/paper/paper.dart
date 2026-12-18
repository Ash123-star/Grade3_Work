/// Native port of Style/卡通风格/v02-手绘贴纸 r8 (paper.js + forms.js + motion.js).
/// No ambient button/text theme, asset URL or filesystem dependency.
library;

import 'dart:math' as math;
import 'package:flutter/gestures.dart' show PointerDeviceKind;
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
part 'art.dart';
part 'controls.dart';
part 'motion.dart';
part 'palette.dart';
part 'feedback.dart';

@immutable
class PaperTokens extends ThemeExtension<PaperTokens> {
  const PaperTokens();
  static const soft = Color(0xfffff9eb),
      marker = Color(0xffffe46a),
      focusPaper = Color(0xfffff5ce),
      ink = Color(0xff392e25),
      paper = Color(0xfffffcf3),
      white = Color(0xfffffefa),
      edge = Color(0xffe5dac5),
      gold = Color(0xffffda35),
      muted = Color(0xff746655),
      red = Color(0xffa43b2c),
      green = Color(0xff28604a),
      mint = Color(0xffccebdc),
      peach = Color(0xffffded2),
      blue = Color(0xffd8e6ff),
      lemon = Color(0xfffff0ad),
      lilac = Color(0xffe9ddfa);
  static const tints = [lemon, mint, peach, blue, lilac];
  static const hit = 48.0, radius = 14.0, cardRadius = 17.0, gap = 12.0;
  static Duration motion(BuildContext c) => MediaQuery.disableAnimationsOf(c)
      ? Duration.zero
      : const Duration(milliseconds: 130);
  static TextStyle text([
    double size = 16,
    bool bold = false,
    Color color = ink,
  ]) => TextStyle(
    inherit: false,
    fontFamily: 'Roboto',
    fontSize: size,
    height: 1.5,
    color: color,
    fontWeight: bold ? FontWeight.w700 : FontWeight.w400,
    letterSpacing: 0,
    decoration: TextDecoration.none,
    textBaseline: TextBaseline.alphabetic,
  );
  @override
  PaperTokens copyWith() => this;
  @override
  PaperTokens lerp(PaperTokens? other, double t) => this;
}

/// Local to a route or overlay. MediaQuery, locale and user text scale survive.
class PaperScope extends StatelessWidget {
  const PaperScope({super.key, required this.child});
  final Widget child;
  static final _theme = ThemeData(
    useMaterial3: true,
    extensions: const [PaperTokens()],
    scaffoldBackgroundColor: PaperTokens.paper,
    visualDensity: VisualDensity.standard,
    materialTapTargetSize: MaterialTapTargetSize.padded,
    colorScheme: ColorScheme.fromSeed(seedColor: PaperTokens.gold).copyWith(
      primary: PaperTokens.ink,
      onPrimary: PaperTokens.white,
      surface: PaperTokens.white,
      onSurface: PaperTokens.ink,
      error: PaperTokens.red,
    ),
    splashFactory: NoSplash.splashFactory,
    inputDecorationTheme: PaperInput.theme,
  );
  @override
  Widget build(BuildContext context) => Theme(
    data: _theme,
    child: DefaultTextStyle(
      style: PaperTokens.text(),
      child: IconTheme(
        data: const IconThemeData(color: PaperTokens.ink, size: 22),
        child: child,
      ),
    ),
  );
}

class PaperBrush extends StatelessWidget {
  const PaperBrush(
    this.label, {
    super.key,
    this.selected = true,
    this.size = 16,
  });
  final String label;
  final bool selected;
  final double size;
  @override
  Widget build(BuildContext context) => CustomPaint(
    painter: selected ? const _Brush() : null,
    child: Text(
      label,
      textAlign: TextAlign.center,
      style: PaperTokens.text(
        size,
        selected,
        selected ? PaperTokens.ink : PaperTokens.muted,
      ),
    ),
  );
}

class _Brush extends CustomPainter {
  const _Brush([this.progress = 1]);
  final double progress;
  @override
  void paint(Canvas c, Size s) {
    const points = [
      (0, 19),
      (19, 9),
      (16, 0),
      (98, 6),
      (94, 24),
      (100, 34),
      (95, 55),
      (99, 68),
      (87, 76),
      (90, 85),
      (39, 91),
      (22, 98),
      (6, 87),
      (9, 72),
      (0, 67),
      (4, 45),
    ];
    c.save();
    c.clipRect(Rect.fromLTWH(-5, 0, (s.width + 10) * progress, s.height));
    c.translate(s.width / 2, s.height * .64);
    c.rotate(-2.5 * math.pi / 180);
    c.drawPath(
      Path()..addPolygon([
        for (final (x, y) in points)
          Offset((x - 50) * s.width * .0112, (y - 50) * s.height * .0055),
      ], true),
      Paint()..color = PaperTokens.marker,
    );
    c.restore();
  }

  @override
  bool shouldRepaint(_Brush old) => old.progress != progress;
}

class PaperAvatar extends StatelessWidget {
  const PaperAvatar(
    this.name, {
    super.key,
    this.organization = false,
    this.size = 46,
    this.tint = PaperTokens.lemon,
  });
  final String name;
  final bool organization;
  final double size;
  final Color tint;
  @override
  Widget build(BuildContext context) {
    final angle = (organization ? 3 : -4) * math.pi / 180;
    return ExcludeSemantics(
      child: Transform.rotate(
        angle: angle,
        child: Container(
          width: size,
          height: size,
          decoration: BoxDecoration(
            color: tint,
            border: Border.all(color: const Color(0x30392e25), width: 1.3),
            borderRadius: organization
                ? BorderRadius.circular(.22 * size)
                : BorderRadius.only(
                    topLeft: Radius.circular(.31 * size),
                    topRight: Radius.circular(.36 * size),
                    bottomRight: Radius.circular(.30 * size),
                    bottomLeft: Radius.circular(.34 * size),
                  ),
            boxShadow: const [
              BoxShadow(color: Colors.white, spreadRadius: 2),
              BoxShadow(
                color: Color(0x22372722),
                spreadRadius: 1,
                offset: Offset(0, 3),
              ),
            ],
          ),
          padding: EdgeInsets.all(size * .1),
          child: Center(
            child: Transform.rotate(
              angle: -angle,
              child: FittedBox(
                fit: BoxFit.scaleDown,
                child: Text(
                  name.trim().characters.firstOrNull ?? '?',
                  style: PaperTokens.text(size * .403, true),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class PaperTap extends StatefulWidget {
  const PaperTap({
    super.key,
    required this.child,
    required this.onTap,
    this.label,
    this.selected,
    this.primary = false,
    this.fill = Colors.transparent,
    this.border,
    this.radius = 14,
    this.padding = EdgeInsets.zero,
    this.height = 48,
  });
  final Widget child;
  final VoidCallback? onTap;
  final String? label;
  final bool? selected;
  final bool primary;
  final Color fill;
  final Color? border;
  final double radius, height;
  final EdgeInsets padding;
  @override
  State<PaperTap> createState() => _Tap();
}

class _Tap extends State<PaperTap> {
  bool down = false, hot = false, focus = false;
  @override
  Widget build(BuildContext context) {
    final w = widget,
        enabled = w.onTap != null,
        duration = PaperTokens.motion(context);
    final radius = BorderRadius.circular(w.radius);
    final pressed = enabled && down;
    return Semantics(
      button: true,
      enabled: enabled,
      selected: w.selected,
      label: w.label,
      child: Opacity(
        opacity: enabled ? 1 : .5,
        child: Padding(
          padding: EdgeInsets.only(bottom: w.primary ? 3 : 0),
          child: AnimatedContainer(
            duration: duration,
            transform: Matrix4.translationValues(0, pressed ? 2 : 0, 0),
            constraints: BoxConstraints(
              minHeight: math.max(48, w.height),
              minWidth: 48,
            ),
            decoration: BoxDecoration(
              color: enabled && hot
                  ? const Color(0xfffff5ce)
                  : w.primary
                  ? PaperTokens.gold
                  : w.fill,
              borderRadius: radius,
              border: Border.all(
                width: focus
                    ? 2.5
                    : w.primary
                    ? 1.7
                    : 1,
                color: focus
                    ? const Color(0xff9a6114)
                    : w.primary
                    ? PaperTokens.ink
                    : w.border ?? Colors.transparent,
              ),
              boxShadow: w.primary
                  ? [
                      BoxShadow(
                        color: PaperTokens.ink,
                        offset: Offset(0, pressed ? 1 : 3),
                      ),
                    ]
                  : null,
            ),
            child: Material(
              type: MaterialType.transparency,
              child: InkWell(
                onTap: w.onTap,
                borderRadius: radius,
                splashFactory: NoSplash.splashFactory,
                overlayColor: const WidgetStatePropertyAll(Colors.transparent),
                onHover: (v) => setState(() => hot = v),
                onFocusChange: (v) => setState(() => focus = v),
                onHighlightChanged: (v) {
                  if (mounted) setState(() => down = v);
                },
                child: Padding(
                  padding: w.padding,
                  child: ExcludeSemantics(
                    excluding: w.label != null,
                    child: DefaultTextStyle(
                      style: PaperTokens.text(),
                      child: w.child,
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

enum PaperAction { primary, secondary, ghost, danger }

class PaperButton extends StatelessWidget {
  const PaperButton(
    this.label,
    this.onTap, {
    super.key,
    this.action = PaperAction.primary,
    this.busy = false,
    this.size = 15,
    this.height = 50,
    this.radius = 14,
    this.semanticLabel,
    this.border = PaperTokens.edge,
  });
  final String label;
  final VoidCallback? onTap;
  final PaperAction action;
  final bool busy;
  final double size, height, radius;
  final String? semanticLabel;
  final Color border;
  @override
  Widget build(BuildContext context) {
    final ghost = action == PaperAction.ghost,
        danger = action == PaperAction.danger;
    return PaperTap(
      label: semanticLabel,
      primary: action == PaperAction.primary,
      onTap: busy ? null : onTap,
      fill: ghost ? Colors.transparent : Colors.white,
      border: ghost
          ? null
          : danger
          ? PaperTokens.peach
          : border,
      height: height,
      radius: radius,
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 5),
      child: Center(
        widthFactor: 1,
        heightFactor: 1,
        child: Wrap(
          alignment: WrapAlignment.center,
          crossAxisAlignment: WrapCrossAlignment.center,
          spacing: 7,
          children: [
            if (busy) const PaperSpinner(),
            Text(
              label,
              textAlign: TextAlign.center,
              style: PaperTokens.text(
                size,
                true,
                danger ? PaperTokens.red : PaperTokens.ink,
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class PaperTabs extends StatelessWidget {
  const PaperTabs(
    this.labels,
    this.index,
    this.change, {
    super.key,
    this.icons,
    this.size = 15,
  });
  final List<String> labels;
  final int index;
  final ValueChanged<int> change;
  final List<PaperGlyph>? icons;
  final double size;
  @override
  Widget build(BuildContext context) => Row(
    children: [
      for (final (i, s) in labels.indexed)
        Expanded(
          child: PaperTap(
            selected: index == i,
            onTap: () => change(i),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                if (icons != null)
                  Transform.rotate(
                    angle: index == i ? -.105 : 0,
                    child: PaperIcon(icons![i], active: index == i),
                  ),
                PaperMark(
                  active: index == i,
                  child: Padding(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 7,
                      vertical: 4,
                    ),
                    child: Text(
                      s,
                      textAlign: TextAlign.center,
                      style: PaperTokens.text(
                        size,
                        index == i,
                        index == i ? PaperTokens.ink : PaperTokens.muted,
                      ),
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
    ],
  );
}

class PaperChip extends StatelessWidget {
  const PaperChip(
    this.label,
    this.selected,
    this.onTap, {
    super.key,
    this.count,
  });
  final int? count;
  final String label;
  final bool selected;
  final VoidCallback? onTap;
  @override
  Widget build(BuildContext context) => PaperFilter(
    label: Wrap(
      spacing: 4,
      children: [Text(label), if (count != null) Text('$count')],
    ),
    selected: selected,
    onSelected: onTap == null ? null : (_) => onTap!(),
  );
}

class PaperRail extends StatelessWidget {
  const PaperRail(this.children, {super.key});
  final List<Widget> children;
  @override
  Widget build(BuildContext context) {
    final behavior = ScrollConfiguration.of(context);
    return ScrollConfiguration(
      behavior: behavior.copyWith(
        dragDevices: {...behavior.dragDevices, PointerDeviceKind.mouse},
      ),
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: Row(spacing: 8, children: children),
      ),
    );
  }
}
