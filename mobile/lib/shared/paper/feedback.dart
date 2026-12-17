part of 'paper.dart';

class PaperCard extends StatelessWidget {
  const PaperCard({
    required this.child,
    super.key,
    this.note = false,
    this.padding = const EdgeInsets.all(16),
  });
  final Widget child;
  final bool note;
  final EdgeInsets padding;
  @override
  Widget build(BuildContext context) => Stack(
    clipBehavior: Clip.none,
    children: [
      Container(
        width: double.infinity,
        padding: padding,
        decoration: BoxDecoration(
          color: note ? const Color(0xfffff6cc) : Colors.white,
          borderRadius: BorderRadius.circular(PaperTokens.cardRadius),
          border: Border.all(
            color: note ? const Color(0xffebd583) : PaperTokens.edge,
          ),
          boxShadow: note
              ? const [
                  BoxShadow(color: Color(0xffefe4c5), offset: Offset(0, 3)),
                ]
              : null,
        ),
        child: child,
      ),
      if (note)
        Positioned(
          top: -7,
          left: 18,
          child: Transform.rotate(
            angle: -.087,
            child: const CustomPaint(
              size: Size(54, 15),
              painter: _Stripes(true),
            ),
          ),
        ),
    ],
  );
}

class _Stripes extends CustomPainter {
  const _Stripes(this.tape);
  final bool tape;
  @override
  void paint(Canvas c, Size s) {
    c.save();
    c.clipRect(Offset.zero & s);
    c.drawColor(
      tape ? const Color(0x99eeb968) : PaperTokens.gold,
      BlendMode.srcOver,
    );
    final p = Paint()
      ..color = tape ? const Color(0x99f4d28f) : const Color(0xffffea79)
      ..strokeWidth = tape ? 4 : 6;
    for (double i = -20; i < s.width + 20; i += tape ? 10 : 16) {
      c.drawLine(Offset(i, 0), Offset(i + (tape ? 10 : -10), s.height), p);
    }
    c.restore();
  }

  @override
  bool shouldRepaint(_Stripes old) => old.tape != tape;
}

class PaperProgress extends StatelessWidget {
  const PaperProgress(this.value, {super.key});
  final double value;
  @override
  Widget build(BuildContext context) => Semantics(
    value: '${(value.clamp(0, 1) * 100).round()}%',
    child: ClipRRect(
      borderRadius: BorderRadius.circular(7),
      child: Container(
        height: 10,
        color: const Color(0xffede8d9),
        alignment: Alignment.centerLeft,
        child: FractionallySizedBox(
          widthFactor: value.clamp(0, 1),
          child: const CustomPaint(
            size: Size.infinite,
            painter: _Stripes(false),
          ),
        ),
      ),
    ),
  );
}

class PaperSpinner extends StatelessWidget {
  const PaperSpinner({super.key});
  @override
  Widget build(BuildContext context) => SizedBox.square(
    dimension: 18,
    child: CircularProgressIndicator(
      value: MediaQuery.disableAnimationsOf(context) ? 0.75 : null,
      strokeWidth: 2,
      color: PaperTokens.ink,
    ),
  );
}

class PaperBadge extends StatelessWidget {
  const PaperBadge(
    this.text, {
    super.key,
    this.fill = PaperTokens.lemon,
    this.color = const Color(0xff714909),
    this.icon,
  });
  final String text;
  final Color fill, color;
  final PaperGlyph? icon;
  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 3),
    decoration: BoxDecoration(
      color: fill,
      borderRadius: BorderRadius.circular(8),
    ),
    child: Wrap(
      spacing: 4,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        if (icon != null) PaperIcon(icon!, size: 15),
        Text(text, style: PaperTokens.text(12, true, color)),
      ],
    ),
  );
}

class PaperItem extends StatelessWidget {
  const PaperItem(
    this.title,
    this.subtitle,
    this.tap, {
    super.key,
    this.leading,
    this.trailing,
    this.badge,
  });
  final String title, subtitle;
  final Widget? leading, trailing, badge;
  final VoidCallback? tap;
  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, b) {
      final stacked =
          MediaQuery.textScalerOf(context).scale(16) > 20 || b.maxWidth < 258;
      return PaperTap(
        onTap: tap,
        padding: const EdgeInsets.symmetric(vertical: 14, horizontal: 4),
        child: Row(
          spacing: 12,
          children: [
            ?leading,
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                spacing: 4,
                children: [
                  Wrap(
                    spacing: 6,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [
                      Text(title, style: PaperTokens.text(16, true)),
                      ?badge,
                    ],
                  ),
                  if (subtitle.isNotEmpty)
                    Text(
                      subtitle,
                      style: PaperTokens.text(13, false, PaperTokens.muted),
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                    ),
                  if (stacked && trailing != null) trailing!,
                ],
              ),
            ),
            if (!stacked && trailing != null)
              ConstrainedBox(
                constraints: BoxConstraints(maxWidth: b.maxWidth * .31),
                child: trailing!,
              ),
          ],
        ),
      );
    },
  );
}

class PaperTimeline extends StatelessWidget {
  const PaperTimeline(this.children, {super.key});
  final List<Widget> children;
  @override
  Widget build(BuildContext context) => Column(
    children: [
      for (final child in children)
        Stack(
          children: [
            Container(
              margin: const EdgeInsets.only(left: 6),
              padding: const EdgeInsets.only(left: 14, bottom: 12),
              decoration: const BoxDecoration(
                border: Border(
                  left: BorderSide(color: PaperTokens.edge, width: 2),
                ),
              ),
              child: child,
            ),
            Positioned(
              top: 6,
              child: Container(
                width: 13,
                height: 13,
                decoration: BoxDecoration(
                  color: PaperTokens.gold,
                  shape: BoxShape.circle,
                  border: Border.all(color: PaperTokens.ink),
                ),
              ),
            ),
          ],
        ),
    ],
  );
}

enum PaperState { loading, empty, error, offline, denied, conflict, success }

class PaperFeedback extends StatelessWidget {
  const PaperFeedback(
    this.state,
    this.message, {
    super.key,
    this.action,
    this.onTap,
  });
  final PaperState state;
  final String message;
  final String? action;
  final VoidCallback? onTap;
  @override
  Widget build(BuildContext context) {
    final success = state == PaperState.success,
        loading = state == PaperState.loading,
        empty = state == PaperState.empty;
    return Semantics(
      liveRegion: true,
      child: Container(
        padding: const EdgeInsets.all(13),
        decoration: BoxDecoration(
          color: success
              ? const Color(0xffe0f3e9)
              : loading || empty
              ? PaperTokens.paper
              : const Color(0xffffebe3),
          borderRadius: BorderRadius.circular(14),
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          spacing: 9,
          children: [
            Row(
              spacing: 10,
              children: [
                if (loading)
                  const PaperSpinner()
                else
                  PaperIcon(
                    success
                        ? PaperGlyph.tick
                        : empty
                        ? PaperGlyph.folder
                        : PaperGlyph.alert,
                  ),
                Expanded(
                  child: Text(
                    message,
                    style: PaperTokens.text(
                      14,
                      false,
                      success
                          ? PaperTokens.green
                          : loading || empty
                          ? PaperTokens.ink
                          : PaperTokens.red,
                    ),
                  ),
                ),
              ],
            ),
            if (loading)
              for (final factor in [1.0, .65])
                Align(
                  alignment: Alignment.centerLeft,
                  child: FractionallySizedBox(
                    widthFactor: factor,
                    child: Container(
                      height: 14,
                      decoration: BoxDecoration(
                        color: PaperTokens.edge,
                        borderRadius: BorderRadius.circular(8),
                      ),
                    ),
                  ),
                ),
            if (action != null) PaperButton(action!, onTap),
          ],
        ),
      ),
    );
  }
}

class PaperAttachment extends StatelessWidget {
  const PaperAttachment(
    this.name, {
    super.key,
    this.preview,
    this.status,
    this.retry,
    this.remove,
    this.removeLabel = '移除',
    this.busy = false,
    this.open,
    this.download,
  });
  final String name;
  final String removeLabel;
  final String? status;
  final Widget? preview;
  final VoidCallback? retry, remove, open, download;
  final bool busy;
  @override
  Widget build(BuildContext context) {
    if (download != null || open != null && retry == null && remove == null) {
      final ext = name.contains('.') ? name.split('.').last.toUpperCase() : '';
      final action = download != null ? '下载' : '预览';
      return PaperTap(
        onTap: busy ? null : download ?? open,
        fill: const Color(0xfffff9e8),
        border: PaperTokens.edge,
        padding: const EdgeInsets.all(12),
        child: Row(
          spacing: 10,
          children: [
            preview ?? PaperBadge(ext.isEmpty || ext.length > 5 ? '文件' : ext),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(name, style: PaperTokens.text(14, true)),
                  if (status != null)
                    Text(
                      status!,
                      style: PaperTokens.text(13, false, PaperTokens.muted),
                    ),
                ],
              ),
            ),
            if (busy)
              const PaperSpinner()
            else
              Text(action, style: PaperTokens.text(14, true)),
          ],
        ),
      );
    }
    return PaperCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(name, style: PaperTokens.text(14, true)),
          ?preview,
          if (status != null) Text(status!, style: PaperTokens.text(13)),
          Wrap(
            spacing: 6,
            children: [
              if (busy) const PaperSpinner(),
              if (open != null)
                PaperButton('预览', open, action: PaperAction.secondary),
              if (retry != null) PaperButton('重试上传', busy ? null : retry),
              if (remove != null)
                PaperButton(
                  removeLabel,
                  busy ? null : remove,
                  action: PaperAction.danger,
                ),
            ],
          ),
        ],
      ),
    );
  }
}

Future<T?> paperSheet<T>(
  BuildContext context,
  String title,
  WidgetBuilder body,
) => showModalBottomSheet<T>(
  context: context,
  isScrollControlled: true,
  useSafeArea: true,
  backgroundColor: PaperTokens.paper,
  shape: const RoundedRectangleBorder(
    borderRadius: BorderRadius.vertical(top: Radius.circular(26)),
  ),
  builder: (c) => PaperScope(
    child: Padding(
      padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(c).bottom),
      child: SafeArea(
        child: ConstrainedBox(
          constraints: BoxConstraints(
            maxHeight: MediaQuery.sizeOf(c).height * .82,
          ),
          child: SingleChildScrollView(
            padding: const EdgeInsets.fromLTRB(18, 12, 18, 20),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              spacing: 10,
              children: [
                Center(
                  child: Container(
                    width: 42,
                    height: 4,
                    decoration: BoxDecoration(
                      color: PaperTokens.edge,
                      borderRadius: BorderRadius.circular(5),
                    ),
                  ),
                ),
                Row(
                  children: [
                    Expanded(
                      child: Text(title, style: PaperTokens.text(18, true)),
                    ),
                    PaperTap(
                      label: '关闭',
                      onTap: () => Navigator.pop(c),
                      child: const Center(child: PaperIcon(PaperGlyph.close)),
                    ),
                  ],
                ),
                Builder(builder: body),
              ],
            ),
          ),
        ),
      ),
    ),
  ),
);
Future<Set<String>?> paperMultiSelect(
  BuildContext context,
  String label,
  Map<String, String> options,
  Set<String> selected,
) {
  final draft = {...selected};
  var search = '';
  return paperSheet<Set<String>>(
    context,
    label,
    (c) => StatefulBuilder(
      builder: (c, refresh) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          TextField(
            decoration: const PaperInput(hintText: '输入关键词'),
            onChanged: (v) => refresh(() => search = v.trim()),
          ),
          if (!options.values.any((v) => v.contains(search)))
            const Text('没有匹配结果'),
          for (final e in options.entries)
            if (e.value.contains(search))
              PaperChoice(
                e.value,
                draft.contains(e.key),
                (on) => refresh(() {
                  if (on) {
                    draft.add(e.key);
                  } else {
                    draft.remove(e.key);
                  }
                }),
              ),
          PaperButton('确定（${draft.length}）', () => Navigator.pop(c, draft)),
        ],
      ),
    ),
  );
}

/// A transient, non-interactive status. Unlike an action snackbar it must
/// never intercept taps on the fixed bottom controls.
void paperNotice(BuildContext context, String message) {
  final overlay = Overlay.of(context);
  late final OverlayEntry entry;
  entry = OverlayEntry(
    builder: (c) => Positioned(
      left: 20,
      right: 20,
      bottom:
          MediaQuery.viewInsetsOf(c).bottom +
          MediaQuery.paddingOf(c).bottom +
          98,
      child: IgnorePointer(
        child: TweenAnimationBuilder<double>(
          tween: Tween(begin: 0, end: 1),
          duration: const Duration(seconds: 2),
          onEnd: () {
            if (entry.mounted) {
              entry.remove();
              entry.dispose();
            }
          },
          builder: (c, t, child) => Opacity(
            opacity: MediaQuery.disableAnimationsOf(c)
                ? 1
                : ((1 - t) * 6).clamp(0.0, 1.0),
            child: child,
          ),
          child: Center(
            child: Semantics(
              liveRegion: true,
              child: Container(
                decoration: BoxDecoration(
                  color: PaperTokens.ink,
                  borderRadius: BorderRadius.circular(16),
                ),
                padding: const EdgeInsets.symmetric(
                  horizontal: 16,
                  vertical: 13,
                ),
                child: Text(
                  message,
                  style: PaperTokens.text(14, false, Colors.white),
                ),
              ),
            ),
          ),
        ),
      ),
    ),
  );
  overlay.insert(entry);
}
