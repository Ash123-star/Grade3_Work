part of 'paper.dart';

/// Keep Flutter's editable text, IME, autofill and error semantics intact.
class PaperInput extends InputDecoration {
  const PaperInput({
    super.label,
    super.labelText,
    super.hintText,
    super.hintStyle,
    super.suffixText,
    super.errorText,
    super.errorMaxLines = 3,
    super.counterText,
    super.isDense,
    super.constraints,
    super.floatingLabelBehavior,
    super.contentPadding,
    super.prefixIcon,
    super.suffixIcon,
  });

  static const _idle = _InkBorder(BorderSide.none);
  static const _focus = _InkBorder(
    BorderSide(color: Color(0xffe2a12b), width: 4),
  );
  static const _error = _InkBorder(
    BorderSide(color: PaperTokens.red, width: 4),
  );
  static final theme = InputDecorationThemeData(
    filled: true,
    fillColor: WidgetStateColor.resolveWith((s) {
      if (s.contains(WidgetState.disabled)) return const Color(0xffeeeae4);
      if (s.contains(WidgetState.error)) return const Color(0xffffede6);
      return s.contains(WidgetState.focused)
          ? PaperTokens.focusPaper
          : PaperTokens.soft;
    }),
    hoverColor: const Color(0x0fa87112),
    prefixIconColor: WidgetStateColor.resolveWith(
      (s) => s.contains(WidgetState.error)
          ? PaperTokens.red
          : s.contains(WidgetState.focused)
          ? const Color(0xff955900)
          : PaperTokens.muted,
    ),
    border: _idle,
    enabledBorder: _idle,
    disabledBorder: _idle,
    focusedBorder: _focus,
    errorBorder: _error,
    focusedErrorBorder: _error,
    contentPadding: const EdgeInsets.symmetric(horizontal: 14, vertical: 14),
    labelStyle: const TextStyle(fontSize: 14, color: PaperTokens.muted),
    hintStyle: const TextStyle(fontSize: 15, color: PaperTokens.muted),
    floatingLabelStyle: const TextStyle(
      fontWeight: FontWeight.w600,
      color: PaperTokens.ink,
    ),
    errorStyle: const TextStyle(color: PaperTokens.red),
  );
}

/// InputDecorator interpolates the stroke on focus. The fill path never changes.
class _InkBorder extends UnderlineInputBorder {
  const _InkBorder(BorderSide side)
    : super(
        borderSide: side,
        borderRadius: const BorderRadius.all(Radius.circular(18)),
      );
  @override
  EdgeInsets get dimensions => EdgeInsets.zero;
  @override
  _InkBorder copyWith({BorderSide? borderSide, BorderRadius? borderRadius}) =>
      _InkBorder(borderSide ?? this.borderSide);
  @override
  ShapeBorder? lerpFrom(ShapeBorder? a, double t) => a is _InkBorder
      ? _InkBorder(BorderSide.lerp(a.borderSide, borderSide, t))
      : super.lerpFrom(a, t);
  @override
  ShapeBorder? lerpTo(ShapeBorder? b, double t) => b is _InkBorder
      ? _InkBorder(BorderSide.lerp(borderSide, b.borderSide, t))
      : super.lerpTo(b, t);
  @override
  void paint(
    Canvas canvas,
    Rect rect, {
    double? gapStart,
    double gapExtent = 0,
    double gapPercentage = 0,
    TextDirection? textDirection,
  }) {
    if (borderSide.width == 0 && rect.width > 1 && rect.height > 1) {
      canvas.drawRRect(
        borderRadius.toRRect(rect).deflate(.5),
        Paint()
          ..style = PaintingStyle.stroke
          ..color = const Color(0xfff4e8cf),
      );
      return;
    }
    final w = (rect.width - 30) * borderSide.width / 4;
    if (w <= 0) return;
    final x = rect.left + 15, y = rect.bottom - 5;
    canvas.drawPath(
      Path()
        ..moveTo(x, y + 1)
        ..quadraticBezierTo(x + w * .24, y - .4, x + w * .7, y + 1)
        ..lineTo(x + w, y)
        ..lineTo(x + w - 1, y + 2.5)
        ..quadraticBezierTo(x + w * .7, y + 4, x + w * .25, y + 2.8)
        ..lineTo(x + 1, y + 4)
        ..close(),
      Paint()..color = borderSide.color,
    );
  }
}

class PaperPencil extends StatelessWidget {
  const PaperPencil({super.key});
  @override
  Widget build(BuildContext context) {
    final focused = IconTheme.of(context).color == const Color(0xff955900);
    return AnimatedRotation(
      turns: focused ? -.033 : 0,
      duration: PaperTokens.motion(context),
      child: const Icon(Icons.edit_outlined, size: 19),
    );
  }
}

enum PaperMarkKind { highlight, date, tick }

class PaperMark extends StatelessWidget {
  const PaperMark({
    super.key,
    required this.active,
    required this.child,
    this.kind = PaperMarkKind.highlight,
  });
  final bool active;
  final PaperMarkKind kind;
  final Widget child;
  @override
  Widget build(BuildContext context) => TweenAnimationBuilder<double>(
    tween: Tween(end: active ? 1.0 : 0.0),
    curve: Curves.easeOut,
    duration: !active || MediaQuery.disableAnimationsOf(context)
        ? Duration.zero
        : const Duration(milliseconds: 260),
    builder: (_, progress, child) => CustomPaint(
      painter: kind == PaperMarkKind.highlight ? _Brush(progress) : null,
      foregroundPainter: kind == PaperMarkKind.highlight
          ? null
          : _MarkPainter(progress, kind == PaperMarkKind.tick),
      child: child,
    ),
    child: child,
  );
}

class _MarkPainter extends CustomPainter {
  const _MarkPainter(this.progress, this.tick);
  final double progress;
  final bool tick;
  @override
  void paint(Canvas c, Size size) {
    if (progress == 0 || size.isEmpty) return;
    final w = size.width, h = size.height;
    final path = tick
        ? (Path()
            ..moveTo(w * .13, h * .5)
            ..quadraticBezierTo(w * .27, h * .57, w * .39, h * .81)
            ..quadraticBezierTo(w * .68, h * .31, w * 1.08, -h * .04))
        : (Path()
            ..moveTo(w * .78, h * .1)
            ..cubicTo(w * .38, -h * .09, 0, h * .18, 1, h * .55)
            ..cubicTo(2, h * 1.13, w * .96, h * 1.05, w - 1, h * .47)
            ..cubicTo(w, h * .07, w * .62, h * .01, w * .39, h * .13));
    final paint = Paint()
      ..style = PaintingStyle.stroke
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round
      ..strokeWidth = tick ? 2.6 : 2.1
      ..color = tick ? PaperTokens.ink : const Color(0xffdd9016);
    for (final m in path.computeMetrics()) {
      c.drawPath(m.extractPath(0, m.length * progress), paint);
    }
  }

  @override
  bool shouldRepaint(_MarkPainter old) =>
      old.progress != progress || old.tick != tick;
}

class PaperFilterGrid extends StatelessWidget {
  const PaperFilterGrid({super.key, required this.children});
  final List<Widget> children;
  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, b) {
      final width = b.maxWidth < MediaQuery.textScalerOf(context).scale(232)
          ? b.maxWidth
          : (b.maxWidth - 10) / 2;
      return Wrap(
        spacing: 10,
        runSpacing: 10,
        children: [
          for (final item in children) SizedBox(width: width, child: item),
        ],
      );
    },
  );
}

class PaperFilter extends StatelessWidget {
  const PaperFilter({
    super.key,
    required this.label,
    required this.selected,
    required this.onSelected,
    this.tint,
    this.foreground = PaperTokens.ink,
    this.multiple = false,
  });
  final Widget label;
  final bool selected, multiple;
  final ValueChanged<bool>? onSelected;
  final Color? tint;
  final Color foreground;
  @override
  Widget build(BuildContext context) => PaperTap(
    selected: selected,
    onTap: onSelected == null ? null : () => onSelected!(!selected),
    fill:
        tint ??
        (multiple && selected ? PaperTokens.lemon : const Color(0xfffff6e2)),
    radius: 17,
    height: 50,
    padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 7),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        if (multiple || tint != null) ...[
          PaperCheckMark(selected),
          const SizedBox(width: 9),
        ],
        Flexible(
          child: PaperMark(
            active: !multiple && selected && tint == null,
            child: Padding(
              padding: EdgeInsets.symmetric(
                horizontal: multiple ? 0 : 7,
                vertical: 4,
              ),
              child: DefaultTextStyle(
                style: PaperTokens.text(14, false, foreground),
                child: label,
              ),
            ),
          ),
        ),
      ],
    ),
  );
}

class PaperCheckMark extends StatelessWidget {
  const PaperCheckMark(this.checked, {super.key});
  final bool checked;
  @override
  Widget build(BuildContext context) => PaperMark(
    active: checked,
    kind: PaperMarkKind.tick,
    child: AnimatedContainer(
      duration: PaperTokens.motion(context),
      width: 19,
      height: 19,
      decoration: BoxDecoration(
        color: checked ? PaperTokens.gold : Colors.white,
        borderRadius: BorderRadius.circular(7),
        border: Border.all(
          color: checked ? const Color(0xffac7b19) : const Color(0xffaa9c85),
          width: 1.4,
        ),
      ),
    ),
  );
}
