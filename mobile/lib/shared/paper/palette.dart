part of 'paper.dart';

/// Opaque sRGB palette. Invalid manual input disables the caller's save action.
class PaperPalette extends StatefulWidget {
  const PaperPalette({
    super.key,
    required this.onChanged,
    this.initial = defaultColor,
  });
  final ValueChanged<Color?> onChanged;
  final Color initial;
  static const defaultColor = Color(0xffcfe5ff);
  static const presets = {
    '樱粉': Color(0xfff8d1cd),
    '杏橙': Color(0xfff9dbbc),
    '麦黄': Color(0xfff9e8a9),
    '嫩芽': Color(0xffdfebb5),
    '薄荷': Color(0xffc4e6ce),
    '青瓷': Color(0xffbae5dc),
    '晴空': Color(0xffbce3ee),
    '浅蓝': defaultColor,
    '雾蓝': Color(0xffd9d8fa),
    '丁香': Color(0xffe7d5f3),
    '藕粉': Color(0xfff2d0e2),
    '燕麦': Color(0xffddd9d1),
  };
  static String hex(Color color) =>
      '#${color.toARGB32().toRadixString(16).substring(2).toUpperCase()}';
  static Color ink(Color color) =>
      color.computeLuminance() > .179 ? Colors.black : Colors.white;
  @override
  State<PaperPalette> createState() => _PaperPaletteState();
}

class _PaperPaletteState extends State<PaperPalette> {
  late Color color = widget.initial;
  late HSVColor hsv = HSVColor.fromColor(color);
  late final hex = TextEditingController(text: PaperPalette.hex(color));
  bool expanded = false, invalid = false;
  @override
  void dispose() {
    hex.dispose();
    super.dispose();
  }

  void select(HSVColor next, {bool typing = false}) {
    setState(() {
      hsv = next;
      color = next.toColor();
      invalid = false;
    });
    if (!typing) hex.text = PaperPalette.hex(color);
    widget.onChanged(color);
  }

  void parse(String text) {
    if (!RegExp(r'^#?[0-9a-fA-F]{6}$').hasMatch(text)) {
      setState(() => invalid = true);
      widget.onChanged(null);
      return;
    }
    final next = HSVColor.fromColor(
      Color(0xff000000 | int.parse(text.replaceFirst('#', ''), radix: 16)),
    );
    select(next.saturation == 0 ? next.withHue(hsv.hue) : next, typing: true);
  }

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          Text('推荐色', style: PaperTokens.text(14, true)),
          PaperButton(
            expanded ? '收起色盘 −' : '自定义颜色 ＋',
            () {
              FocusScope.of(context).unfocus();
              if (expanded && invalid) select(hsv);
              setState(() => expanded = !expanded);
            },
            action: PaperAction.ghost,
            size: 14,
          ),
        ],
      ),
      LayoutBuilder(
        builder: (context, b) {
          final columns = (b.maxWidth / 48).floor().clamp(1, 6);
          return Wrap(
            children: [
              for (final entry in PaperPalette.presets.entries)
                SizedBox(
                  width: b.maxWidth / columns,
                  height: 52,
                  child: PaperTap(
                    key: ValueKey('palette:${entry.key}'),
                    label: entry.key,
                    selected: !invalid && color == entry.value,
                    onTap: () {
                      FocusScope.of(context).unfocus();
                      select(HSVColor.fromColor(entry.value));
                    },
                    child: Center(
                      child: Container(
                        width: 36,
                        height: 36,
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          color: entry.value,
                          border: Border.all(
                            color: !invalid && color == entry.value
                                ? PaperTokens.ink
                                : const Color(0x16463526),
                            width: !invalid && color == entry.value ? 2 : 1,
                          ),
                        ),
                        child: !invalid && color == entry.value
                            ? const Center(
                                child: PaperIcon(PaperGlyph.tick, size: 19),
                              )
                            : null,
                      ),
                    ),
                  ),
                ),
            ],
          );
        },
      ),
      if (expanded) ...[
        const SizedBox(height: 12),
        _ColorTrack(
          label: '饱和度和明度',
          x: hsv.saturation,
          y: 1 - hsv.value,
          hue: hsv.hue,
          onChange: (x, y) => select(hsv.withSaturation(x).withValue(1 - y)),
        ),
        const SizedBox(height: 6),
        _ColorTrack(
          label: '色相',
          x: hsv.hue / 360,
          onChange: (x, _) => select(hsv.withHue(x * 360)),
        ),
        Row(
          children: [
            Container(
              width: 36,
              height: 36,
              decoration: BoxDecoration(
                color: color,
                borderRadius: BorderRadius.circular(12),
                border: Border.all(color: PaperTokens.edge),
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: TextField(
                key: const ValueKey('palette-hex'),
                controller: hex,
                onChanged: parse,
                autocorrect: false,
                enableSuggestions: false,
                textCapitalization: TextCapitalization.characters,
                decoration: PaperInput(
                  labelText: '色值',
                  hintText: '#CFE5FF',
                  errorText: invalid ? '请输入六位色值，如 #CFE5FF' : null,
                ),
              ),
            ),
          ],
        ),
      ],
    ],
  );
}

/// Pointer coordinates are relative to the painted area, not the full sheet.
class _ColorTrack extends StatelessWidget {
  const _ColorTrack({
    required this.label,
    required this.x,
    required this.onChange,
    this.y = .5,
    this.hue,
  });
  final String label;
  final double x, y;
  final double? hue;
  final void Function(double, double) onChange;
  @override
  Widget build(BuildContext context) {
    final plane = hue != null;
    final height = plane ? 144.0 : 48.0;
    return LayoutBuilder(
      builder: (context, b) {
        final width = b.maxWidth;
        void setPoint(Offset p) =>
            onChange((p.dx / width).clamp(0, 1), (p.dy / height).clamp(0, 1));
        String describe(double position) => plane
            ? '饱和度 ${(position * 100).round()}%，明度 ${((1 - y) * 100).round()}%'
            : '${(position * 360).round()}°';
        final up = math.min(1.0, x + .02), down = math.max(0.0, x - .02);
        return Semantics(
          label: label,
          value: describe(x),
          increasedValue: describe(up),
          decreasedValue: describe(down),
          onIncrease: () => onChange(up, y),
          onDecrease: () => onChange(down, y),
          customSemanticsActions: plane
              ? {
                  const CustomSemanticsAction(label: '提高明度'): () =>
                      onChange(x, math.max(0, y - .02)),
                  const CustomSemanticsAction(label: '降低明度'): () =>
                      onChange(x, math.min(1, y + .02)),
                }
              : null,
          child: GestureDetector(
            key: ValueKey('palette:$label'),
            behavior: HitTestBehavior.opaque,
            onTapUp: (d) => setPoint(d.localPosition),
            onPanStart: (d) => setPoint(d.localPosition),
            onPanUpdate: (d) => setPoint(d.localPosition),
            child: SizedBox(
              height: height,
              width: width,
              child: Stack(
                clipBehavior: Clip.none,
                children: [
                  Positioned.fill(
                    top: plane ? 0 : 17,
                    bottom: plane ? 0 : 17,
                    child: ClipRRect(
                      borderRadius: BorderRadius.circular(12),
                      child: DecoratedBox(
                        decoration: BoxDecoration(
                          gradient: plane
                              ? LinearGradient(
                                  colors: [
                                    Colors.white,
                                    HSVColor.fromAHSV(1, hue!, 1, 1).toColor(),
                                  ],
                                )
                              : const LinearGradient(
                                  colors: [
                                    Color(0xffff0000),
                                    Color(0xffffff00),
                                    Color(0xff00ff00),
                                    Color(0xff00ffff),
                                    Color(0xff0000ff),
                                    Color(0xffff00ff),
                                    Color(0xffff0000),
                                  ],
                                ),
                        ),
                        child: plane
                            ? const DecoratedBox(
                                decoration: BoxDecoration(
                                  gradient: LinearGradient(
                                    begin: Alignment.topCenter,
                                    end: Alignment.bottomCenter,
                                    colors: [Colors.transparent, Colors.black],
                                  ),
                                ),
                              )
                            : null,
                      ),
                    ),
                  ),
                  Positioned(
                    left: x * width - 10,
                    top: y * height - 10,
                    child: Container(
                      width: 20,
                      height: 20,
                      decoration: BoxDecoration(
                        shape: BoxShape.circle,
                        border: Border.all(color: Colors.white, width: 3),
                        boxShadow: const [
                          BoxShadow(
                            color: Colors.black38,
                            blurRadius: 2,
                            blurStyle: BlurStyle.outer,
                          ),
                        ],
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        );
      },
    );
  }
}
