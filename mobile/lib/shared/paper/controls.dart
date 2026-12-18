part of 'paper.dart';

class PaperField extends StatelessWidget {
  const PaperField(
    this.label,
    this.controller, {
    super.key,
    this.requiredField = false,
    this.hint,
    this.validator,
    this.onChanged,
    this.onSubmitted,
    this.maxLength,
    this.enabled = true,
    this.readOnly = false,
    this.multiline = false,
    this.search = false,
    this.suffix,
    this.focusNode,
  });
  final String label;
  final TextEditingController controller;
  final bool requiredField, enabled, readOnly, multiline, search;
  final String? hint;
  final int? maxLength;
  final FormFieldValidator<String>? validator;
  final ValueChanged<String>? onChanged, onSubmitted;
  final Widget? suffix;
  final FocusNode? focusNode;
  @override
  Widget build(BuildContext context) => PaperScope(
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (label.isNotEmpty) PaperLabel(label, requiredField: requiredField),
        Semantics(
          label: label,
          isRequired: requiredField,
          child: TextFormField(
            controller: controller,
            focusNode: focusNode,
            enabled: enabled,
            readOnly: readOnly,
            onChanged: onChanged,
            onFieldSubmitted: onSubmitted,
            maxLines: multiline ? 4 : 1,
            maxLength: maxLength,
            style: PaperTokens.text(15),
            textInputAction: search ? TextInputAction.search : null,
            autovalidateMode: AutovalidateMode.onUserInteraction,
            validator: (v) => requiredField && (v ?? '').trim().isEmpty
                ? '请填写$label'
                : validator?.call(v),
            decoration: PaperInput(
              hintText: hint,
              errorMaxLines: 3,
              prefixIcon: search
                  ? const Center(
                      widthFactor: 1,
                      heightFactor: 1,
                      child: PaperIcon(PaperGlyph.search, size: 20),
                    )
                  : readOnly
                  ? null
                  : const PaperPencil(),
              suffixIcon: suffix,
            ),
          ),
        ),
      ],
    ),
  );
}

class PaperLabel extends StatelessWidget {
  const PaperLabel(this.label, {super.key, this.requiredField = false});
  final String label;
  final bool requiredField;
  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 6),
    child: Wrap(
      children: [
        Text(label, style: PaperTokens.text(14, true)),
        if (requiredField)
          Text(
            ' *',
            semanticsLabel: '必填',
            style: PaperTokens.text(14, true, PaperTokens.red),
          ),
      ],
    ),
  );
}

enum PaperChoiceKind { check, radio, toggle }

class PaperChoice extends StatelessWidget {
  const PaperChoice(
    this.label,
    this.value,
    this.change, {
    super.key,
    this.kind = PaperChoiceKind.check,
  });
  final String label;
  final bool? value;
  final ValueChanged<bool>? change;
  final PaperChoiceKind kind;
  @override
  Widget build(BuildContext context) {
    final toggle = kind == PaperChoiceKind.toggle,
        radio = kind == PaperChoiceKind.radio,
        on = value == true;
    return Semantics(
      checked: toggle ? null : on,
      mixed: toggle ? null : value == null,
      toggled: toggle ? on : null,
      inMutuallyExclusiveGroup: radio,
      child: PaperTap(
        onTap: change == null ? null : () => change!(radio || !on),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            if (!toggle && !radio && value != null)
              PaperCheckMark(on)
            else
              AnimatedContainer(
                duration: PaperTokens.motion(context),
                width: toggle ? 46 : 22,
                height: toggle ? 27 : 22,
                padding: toggle ? const EdgeInsets.all(3) : EdgeInsets.zero,
                decoration: BoxDecoration(
                  borderRadius: BorderRadius.circular(radio || toggle ? 20 : 7),
                  border: Border.all(color: PaperTokens.ink, width: 1.5),
                  color: value == false ? Colors.white : PaperTokens.gold,
                ),
                child: toggle || radio
                    ? AnimatedAlign(
                        duration: PaperTokens.motion(context),
                        alignment: radio
                            ? Alignment.center
                            : on
                            ? Alignment.centerRight
                            : Alignment.centerLeft,
                        child: Container(
                          width: radio ? 9 : 18,
                          height: radio ? 9 : 18,
                          decoration: BoxDecoration(
                            shape: BoxShape.circle,
                            color: radio && !on
                                ? Colors.transparent
                                : PaperTokens.ink,
                          ),
                        ),
                      )
                    : on
                    ? const PaperIcon(PaperGlyph.tick, size: 18)
                    : value == null
                    ? const Icon(Icons.remove, size: 17, color: PaperTokens.ink)
                    : null,
              ),
            if (label.isNotEmpty) ...[
              const SizedBox(width: 8),
              Flexible(child: Text(label, style: PaperTokens.text(14))),
            ],
          ],
        ),
      ),
    );
  }
}

class PaperOptions extends StatelessWidget {
  const PaperOptions(
    this.labels,
    this.selected,
    this.change, {
    super.key,
    this.hints,
  });
  final List<String> labels;
  final int selected;
  final ValueChanged<int>? change;
  final List<String>? hints;
  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (c, b) {
      final full =
          b.maxWidth < 255 || MediaQuery.textScalerOf(c).scale(14) > 21;
      return Wrap(
        spacing: 8,
        runSpacing: 8,
        children: [
          for (final (i, name) in labels.indexed)
            SizedBox(
              width: full ? b.maxWidth : (b.maxWidth - 8) / 2,
              child: PaperFilter(
                label: Text(name),
                selected: i == selected,
                onSelected: change == null ? null : (_) => change!(i),
              ),
            ),
          if (hints != null && selected >= 0)
            Text(
              hints![selected],
              style: PaperTokens.text(13, false, PaperTokens.muted),
            ),
        ],
      );
    },
  );
}

class PaperNode {
  const PaperNode(
    this.id,
    this.label, {
    this.children = const [],
    this.note = '',
    this.disabled = false,
  });
  final String id, label, note;
  final bool disabled;
  final List<PaperNode> children;
  Iterable<String> get available sync* {
    if (disabled) return;
    if (children.isEmpty) {
      yield id;
    } else {
      for (final n in children) {
        yield* n.available;
      }
    }
  }
}

/// Inputs are the visible subtree only. Hidden selections are never cleared.
class PaperTree extends StatelessWidget {
  const PaperTree(
    this.nodes,
    this.selected,
    this.expanded, {
    required this.update,
    required this.toggle,
    super.key,
  });
  final List<PaperNode> nodes;
  final Set<String> selected, expanded;
  final ValueChanged<Set<String>>? update;
  final ValueChanged<String> toggle;
  Widget node(PaperNode n, int depth) {
    final ids = n.available.toSet(),
        count = ids.where(selected.contains).length,
        open = expanded.contains(n.id),
        leaf = n.children.isEmpty;
    final checked = count == 0
        ? false
        : count == ids.length
        ? true
        : null;
    void choose(bool on) {
      final next = {...selected};
      if (on) {
        next.addAll(ids);
      } else {
        next.removeAll(ids);
      }
      update!(next);
    }

    final enabled = ids.isNotEmpty && update != null;
    return Column(
      children: [
        Container(
          padding: EdgeInsets.only(left: math.min(36, depth * 12.0), right: 8),
          decoration: BoxDecoration(
            color: depth == 0 ? const Color(0xfffff3bd) : Colors.white,
            border: const Border(top: BorderSide(color: PaperTokens.edge)),
          ),
          child: Row(
            children: [
              Semantics(
                label: leaf ? n.label : '全选${n.label}',
                child: PaperChoice('', checked, enabled ? choose : null),
              ),
              Expanded(
                child: Semantics(
                  expanded: leaf ? null : open,
                  child: PaperTap(
                    onTap: leaf
                        ? enabled
                              ? () => choose(checked != true)
                              : null
                        : () => toggle(n.id),
                    child: Row(
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Text(n.label, style: PaperTokens.text(14, !leaf)),
                              if (n.note.isNotEmpty)
                                Text(
                                  n.note,
                                  style: PaperTokens.text(
                                    12,
                                    false,
                                    PaperTokens.muted,
                                  ),
                                ),
                            ],
                          ),
                        ),
                        if (!leaf) ...[
                          Text(
                            '$count / ${ids.length}',
                            style: PaperTokens.text(12),
                          ),
                          RotatedBox(
                            quarterTurns: open ? 3 : 1,
                            child: const PaperIcon(PaperGlyph.arrow, size: 16),
                          ),
                        ],
                      ],
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
        if (open)
          for (final child in n.children) node(child, depth + 1),
      ],
    );
  }

  @override
  Widget build(BuildContext context) => ClipRRect(
    borderRadius: BorderRadius.circular(17),
    child: Column(children: [for (final n in nodes) node(n, 0)]),
  );
}

class PaperFold extends StatefulWidget {
  const PaperFold(
    this.title,
    this.child, {
    super.key,
    this.open = false,
    this.count,
  });
  final String title;
  final Widget child;
  final bool open;
  final int? count;
  @override
  State<PaperFold> createState() => _Fold();
}

class _Fold extends State<PaperFold> {
  late bool open = widget.open;
  @override
  Widget build(BuildContext context) => PaperCard(
    padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 4),
    child: _PinnedSection(
      position: Scrollable.maybeOf(context, axis: Axis.vertical)?.position,
      body: open ? widget.child : const SizedBox.shrink(),
      header: ColoredBox(
        color: Colors.white,
        child: Semantics(
          expanded: open,
          child: PaperTap(
            onTap: () {
              if (open) {
                Scrollable.ensureVisible(
                  context,
                  alignmentPolicy:
                      ScrollPositionAlignmentPolicy.keepVisibleAtStart,
                );
              }
              setState(() => open = !open);
            },
            child: Row(
              children: [
                Expanded(
                  child: Align(
                    alignment: Alignment.centerLeft,
                    child: PaperBrush(widget.title, selected: open, size: 15),
                  ),
                ),
                if (widget.count != null)
                  Text(
                    '${widget.count} 项',
                    style: PaperTokens.text(13, false, PaperTokens.muted),
                  ),
                RotatedBox(
                  quarterTurns: open ? 3 : 1,
                  child: const PaperIcon(PaperGlyph.arrow, size: 17),
                ),
              ],
            ),
          ),
        ),
      ),
    ),
  );
}

// Place the header last in paint and hit-test order, but first on screen.
// Adjusting the offset inside this section keeps the next card unobstructed.
class _PinnedSection extends MultiChildRenderObjectWidget {
  _PinnedSection({
    required this.position,
    required Widget header,
    required Widget body,
  }) : super(children: [body, header]);
  final ScrollPosition? position;
  @override
  _PinnedRender createRenderObject(BuildContext context) =>
      _PinnedRender(position);
  @override
  void updateRenderObject(BuildContext context, _PinnedRender renderObject) {
    renderObject.position = position;
  }
}

class _PinnedRender extends RenderFlex {
  _PinnedRender(this._position)
    : super(
        direction: Axis.vertical,
        verticalDirection: VerticalDirection.up,
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
      );
  ScrollPosition? _position;
  set position(ScrollPosition? value) {
    if (identical(value, _position)) return;
    if (attached) _position?.removeListener(markNeedsPaint);
    _position = value;
    if (attached) _position?.addListener(markNeedsPaint);
    markNeedsPaint();
  }

  @override
  void attach(PipelineOwner owner) {
    super.attach(owner);
    _position?.addListener(markNeedsPaint);
  }

  @override
  void detach() {
    _position?.removeListener(markNeedsPaint);
    super.detach();
  }

  @override
  void paint(PaintingContext context, Offset offset) {
    final viewport = RenderAbstractViewport.maybeOf(this);
    final header = lastChild!;
    final y = viewport == null
        ? 0.0
        : -localToGlobal(Offset.zero, ancestor: viewport).dy;
    final data = header.parentData! as FlexParentData;
    final next = Offset(
      0,
      y.clamp(0.0, math.max(0.0, size.height - header.size.height)),
    );
    if (data.offset != next) {
      data.offset = next;
      markNeedsSemanticsUpdate();
    }
    super.paint(context, offset);
  }
}

class PaperWeek extends StatelessWidget {
  const PaperWeek(this.start, this.selected, this.change, {super.key});
  final DateTime start, selected;
  final ValueChanged<DateTime> change;
  @override
  Widget build(BuildContext context) => PaperRail([
    for (int i = 0; i < 7; i++)
      day(DateTime(start.year, start.month, start.day + i)),
  ]);
  Widget day(DateTime d) {
    final active = DateUtils.isSameDay(d, selected);
    return Transform.rotate(
      angle: active ? -.07 : 0,
      child: PaperTap(
        onTap: () => change(d),
        selected: active,

        radius: 24,
        child: PaperMark(
          kind: PaperMarkKind.date,
          active: active,
          child: SizedBox(
            width: 44,
            child: Column(
              children: [
                Text('一二三四五六日'[d.weekday - 1], style: PaperTokens.text(12)),
                Text('${d.day}', style: PaperTokens.text(14, active)),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// Date-only range. The caller supplies the local calendar, so this control
/// never converts a calendar day through the device's UTC offset.
class PaperDateRange extends StatelessWidget {
  const PaperDateRange({
    super.key,
    required this.start,
    required this.end,
    required this.pick,
    required this.changed,
  });
  final DateTime? start, end;
  final Future<DateTime?> Function(BuildContext, DateTime?, String) pick;
  final void Function(DateTime?, DateTime?) changed;
  static bool valid(DateTime? a, DateTime? b) =>
      a == null ||
      b == null ||
      !DateUtils.dateOnly(b).isBefore(DateUtils.dateOnly(a));
  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      for (final (index, day) in [start, end].indexed)
        PaperButton(
          '${index == 0 ? '开始日期' : '结束日期'}：${day?.toIso8601String().split('T').first ?? '不限'}',
          () async {
            final result = await pick(
              context,
              day,
              index == 0 ? '开始日期' : '结束日期',
            );
            if (context.mounted && result != null) {
              changed(index == 0 ? result : start, index == 1 ? result : end);
            }
          },
          action: PaperAction.secondary,
        ),
      if (!valid(start, end))
        Text(
          '结束日期不能早于开始日期',
          style: PaperTokens.text(13, false, PaperTokens.red),
        ),
      if (start != null || end != null)
        PaperButton(
          '清除日期',
          () => changed(null, null),
          action: PaperAction.ghost,
        ),
    ],
  );
}

/// Align a multiline editor's pencil with the first line, even with errors.
class PaperWritingField extends StatefulWidget {
  const PaperWritingField({
    super.key,
    required this.controller,
    required this.hint,
    this.lines = 1,
    this.validator,
    this.onChanged,
  });
  final TextEditingController controller;
  final String hint;
  final int lines;
  final FormFieldValidator<String>? validator;
  final ValueChanged<String>? onChanged;
  @override
  State<PaperWritingField> createState() => _PaperWritingFieldState();
}

class _PaperWritingFieldState extends State<PaperWritingField> {
  bool focused = false;
  @override
  Widget build(BuildContext context) {
    final line = MediaQuery.textScalerOf(context).scale(15) * 1.5;
    return Focus(
      canRequestFocus: false,
      onFocusChange: (v) => setState(() => focused = v),
      child: Stack(
        children: [
          TextFormField(
            controller: widget.controller,
            maxLines: widget.lines,
            style: PaperTokens.text(15),
            textAlignVertical: TextAlignVertical.top,
            decoration: PaperInput(
              hintText: widget.hint,
              hintStyle: PaperTokens.text(15, false, PaperTokens.muted),
              isDense: true,
              contentPadding: const EdgeInsets.fromLTRB(40, 14, 12, 14),
            ),
            validator: widget.validator,
            onChanged: widget.onChanged,
          ),
          Positioned(
            left: 12,
            top: 14 + (line - 19) / 2,
            child: IgnorePointer(
              child: IconTheme(
                data: IconThemeData(
                  color: focused ? const Color(0xff955900) : PaperTokens.muted,
                ),
                child: const PaperPencil(),
              ),
            ),
          ),
        ],
      ),
    );
  }
}
