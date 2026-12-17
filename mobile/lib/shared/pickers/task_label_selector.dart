import 'package:pandora_mobile/data/repositories/repository.dart';
import 'package:pandora_mobile/shared/paper/paper.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/core/errors/api_failure.dart';
import 'package:pandora_mobile/data/models/models.dart';

/// Existing task-form label surface with optional, zero-or-more selection.
/// IDs are kept in the controller as a comma-separated transport value; names
/// and colours always come from the server catalogue.
class TaskLabelSelector extends ConsumerWidget {
  const TaskLabelSelector({
    super.key,
    required this.controller,
    this.enabled = true,
    this.historicalName,
    this.onChanged,
  });

  final TextEditingController controller;
  final bool enabled;
  final String? historicalName;
  final VoidCallback? onChanged;

  Set<String> _ids(String value) => value
      .split(',')
      .map((id) => id.trim())
      .where((id) => id.isNotEmpty)
      .toSet();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final founder = ref.watch(
      sessionProvider.select((s) => s.role == UserRole.founder),
    );
    final catalog = ref.watch(recordsProvider('task-labels'));
    final labels = catalog.isLoading || catalog.hasError
        ? <Record>[]
        : (catalog.valueOrNull?.items ?? <Record>[])
              .where((label) => label.fields['status'] == 'ACTIVE')
              .toList();
    return ValueListenableBuilder<TextEditingValue>(
      valueListenable: controller,
      builder: (context, value, _) {
        final selectedIds = _ids(value.text);
        final selected = labels
            .where((label) => selectedIds.contains(label.id))
            .toList();
        final unavailable = selectedIds.difference(
          labels.map((e) => e.id).toSet(),
        );
        return FormField<String>(
          initialValue: value.text,
          validator: (_) {
            // 标签本身是可选项；没有选择任何标签时，目录加载/刷新不应阻止派发。
            if (selectedIds.isEmpty) return null;
            if (catalog.isLoading) return '标签正在加载，请稍后提交';
            if (catalog.hasError) return '请重新加载标签后再提交';
            if (unavailable.isNotEmpty) return '原标签已停用或不可选，请重新选择';
            return null;
          },
          builder: (state) {
            final actor = ref.read(sessionProvider);
            final epoch = ref.read(sessionEpochProvider);
            bool authorized() =>
                state.mounted &&
                context.mounted &&
                ref.read(sessionEpochProvider) == epoch &&
                ref.read(sessionProvider).id == actor.id &&
                ref.read(sessionProvider).token == actor.token &&
                ref.read(sessionProvider).role == UserRole.founder &&
                ref.read(sessionProvider).canReadBusiness;
            Future<void> disable(Record label) async {
              if (!enabled || !authorized()) {
                throw const ApiFailure(FailureKind.forbidden, '账号权限已变化，请重新进入');
              }
              try {
                await ref
                    .read(repositoryProvider)
                    .disableTaskLabel(label, actor);
              } on ApiFailure catch (e) {
                if (authorized() &&
                    [
                      FailureKind.conflict,
                      FailureKind.notFound,
                      FailureKind.forbidden,
                    ].contains(e.kind)) {
                  ref.invalidate(recordsProvider('task-labels'));
                }
                rethrow;
              }
              if (!authorized()) {
                throw const ApiFailure(FailureKind.forbidden, '账号已切换，请重新进入');
              }
              ref.invalidate(recordsProvider('task-labels'));
              final ids = _ids(controller.text);
              if (ids.remove(label.id)) {
                controller.text = ids.join(',');
                state.didChange(controller.text);
                onChanged?.call();
              }
            }

            Future<bool> create(Set<String> ids) async {
              final session = ref.read(sessionProvider);
              if (!enabled || session.role != UserRole.founder) return false;
              bool sameSession() {
                if (!context.mounted || !state.mounted) return false;
                final current = ref.read(sessionProvider);
                return current.token == session.token &&
                    current.id == session.id &&
                    current.role == UserRole.founder;
              }

              final created = await showModalBottomSheet<Record>(
                context: context,
                isScrollControlled: true,
                useSafeArea: true,
                enableDrag: false,
                isDismissible: false,
                backgroundColor: Colors.transparent,
                builder: (_) => _CreateLabelSheet(
                  save: (name, color) {
                    if (!sameSession()) throw StateError('会话已切换');
                    return ref
                        .read(repositoryProvider)
                        .execute(
                          'task-labels',
                          Command('create', {
                            'name': name,
                            'category': '自定义',
                            'color': color,
                          }),
                        );
                  },
                ),
              );
              if (created == null || !sameSession()) return false;
              ref.invalidate(recordsProvider('task-labels'));
              controller.text = {...ids, created.id}.join(',');
              state.didChange(controller.text);
              onChanged?.call();
              return true;
            }

            return Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                if (catalog.isLoading)
                  const Padding(
                    padding: EdgeInsets.symmetric(vertical: 8),
                    child: Text('正在加载标签…'),
                  )
                else if (catalog.hasError) ...[
                  const Text('标签加载失败，请重试'),
                  TextButton(
                    onPressed: enabled
                        ? () => ref.invalidate(recordsProvider('task-labels'))
                        : null,
                    child: const Text('重新加载标签'),
                  ),
                ] else ...[
                  Row(
                    children: [
                      Expanded(
                        child: PaperTap(
                          key: const ValueKey('task-label-select'),
                          fill: PaperTokens.soft,
                          height: 50,
                          radius: 16,
                          padding: const EdgeInsets.symmetric(horizontal: 10),
                          onTap: !enabled
                              ? null
                              : () async {
                                  final session = ref.read(sessionProvider);
                                  final choice = await _showLabelSheet(
                                    context,
                                    labels,
                                    selectedIds,
                                    founder ? create : null,
                                    founder ? disable : null,
                                  );
                                  if (choice == null || !context.mounted) {
                                    return;
                                  }
                                  final currentSession = ref.read(
                                    sessionProvider,
                                  );
                                  if (currentSession.id != session.id ||
                                      currentSession.token != session.token) {
                                    return;
                                  }
                                  final current = ref.read(
                                    recordsProvider('task-labels'),
                                  );
                                  final active =
                                      current.valueOrNull?.items
                                          .where(
                                            (label) =>
                                                label.fields['status'] ==
                                                'ACTIVE',
                                          )
                                          .map((label) => label.id)
                                          .toSet() ??
                                      <String>{};
                                  if (current.isLoading ||
                                      current.hasError ||
                                      !active.containsAll(choice)) {
                                    state.validate();
                                    return;
                                  }
                                  final ordered = choice.toList()..sort();
                                  controller.text = ordered.join(',');
                                  state.didChange(controller.text);
                                  state.validate();
                                  onChanged?.call();
                                },
                          child: Row(
                            children: [
                              Expanded(
                                child: Text(
                                  selected.isEmpty
                                      ? '选择标签'
                                      : '已选 ${selected.length} 个',
                                  style: PaperTokens.text(
                                    14,
                                    false,
                                    PaperTokens.muted,
                                  ),
                                ),
                              ),
                              const Icon(Icons.expand_more_rounded, size: 20),
                            ],
                          ),
                        ),
                      ),
                      if (founder) ...[
                        const SizedBox(width: 8),
                        Tooltip(
                          message: '新建任务标签',
                          child: PaperTap(
                            key: const ValueKey('task-label-add'),
                            fill: PaperTokens.lemon,
                            height: 50,
                            onTap: enabled ? () => create(selectedIds) : null,
                            child: const SizedBox(
                              width: 46,
                              child: Center(
                                child: PaperIcon(PaperGlyph.plus, size: 18),
                              ),
                            ),
                          ),
                        ),
                      ],
                    ],
                  ),
                  if (selected.isNotEmpty)
                    Wrap(
                      key: const ValueKey('task-label-selected'),
                      spacing: 6,
                      runSpacing: 4,
                      children: [
                        for (final label in selected)
                          PaperTap(
                            label: '移除标签 ${label.title}',
                            onTap: !enabled
                                ? null
                                : () {
                                    controller.text = (_ids(
                                      controller.text,
                                    )..remove(label.id)).join(',');
                                    state.didChange(controller.text);
                                    state.validate();
                                    onChanged?.call();
                                  },
                            child: Center(
                              widthFactor: 1,
                              heightFactor: 1,
                              child: _LabelPreview(
                                label.title,
                                _color(label.fields['color']),
                                removable: true,
                              ),
                            ),
                          ),
                      ],
                    ),
                  if (labels.isEmpty)
                    TextButton(
                      onPressed: enabled
                          ? () => ref.invalidate(recordsProvider('task-labels'))
                          : null,
                      child: const Text('刷新标签'),
                    ),
                  if (unavailable.isNotEmpty)
                    Text(
                      '原标签：${historicalName?.trim().isNotEmpty == true ? historicalName : '名称未提供'}（已停用或不可选，请重新选择）',
                    ),
                ],
                if (state.hasError)
                  Text(
                    state.errorText!,
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.error,
                    ),
                  ),
              ],
            );
          },
        );
      },
    );
  }

  Future<Set<String>?> _showLabelSheet(
    BuildContext context,
    List<Record> labels,
    Set<String> selected,
    Future<bool> Function(Set<String>)? create,
    Future<void> Function(Record)? disable,
  ) => showModalBottomSheet<Set<String>>(
    context: context,
    isScrollControlled: true,
    builder: (context) => _TaskLabelSheet(
      labels: labels,
      selected: selected,
      create: create,
      disable: disable,
    ),
  );

  static Color _color(dynamic raw) {
    final hex = '$raw'.trim().replaceFirst('#', '');
    final value = RegExp(r'^[0-9a-fA-F]{6}$').hasMatch(hex)
        ? int.tryParse(hex, radix: 16)
        : null;
    return value == null ? Colors.grey.shade200 : Color(0xFF000000 | value);
  }

  static Color _foreground(dynamic raw) => PaperPalette.ink(_color(raw));
}

class _LabelPreview extends StatelessWidget {
  const _LabelPreview(this.name, this.tint, {this.removable = false});
  final String name;
  final Color tint;
  final bool removable;
  @override
  Widget build(BuildContext context) {
    final ink = PaperPalette.ink(tint);
    return DecoratedBox(
      decoration: BoxDecoration(
        color: tint,
        borderRadius: BorderRadius.circular(12),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 6),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Flexible(
              child: Text(
                name,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: PaperTokens.text(14, true, ink),
              ),
            ),
            if (removable) ...[
              const SizedBox(width: 5),
              Icon(Icons.close, size: 16, color: ink),
            ],
          ],
        ),
      ),
    );
  }
}

class _CreateLabelSheet extends StatefulWidget {
  const _CreateLabelSheet({required this.save});
  final Future<Record> Function(String, String) save;
  @override
  State<_CreateLabelSheet> createState() => _CreateLabelSheetState();
}

class _CreateLabelSheetState extends State<_CreateLabelSheet> {
  String name = '';
  Color tint = PaperPalette.defaultColor;
  bool validColor = true, saving = false;
  String? error;
  bool get ready =>
      !saving &&
      name.trim().isNotEmpty &&
      name.trim().length <= 100 &&
      validColor;
  Future<void> submit() async {
    if (!ready) return;
    FocusScope.of(context).unfocus();
    setState(() {
      saving = true;
      error = null;
    });
    try {
      final label = await widget.save(name.trim(), PaperPalette.hex(tint));
      if (mounted) Navigator.pop(context, label);
    } catch (e) {
      if (!mounted) return;
      setState(() {
        saving = false;
        error = e is ApiFailure ? e.message : '创建失败，请重试';
      });
    }
  }

  @override
  Widget build(BuildContext context) => PopScope(
    canPop: !saving,
    child: Padding(
      padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
      child: PaperScope(
        child: Material(
          color: PaperTokens.paper,
          borderRadius: const BorderRadius.vertical(top: Radius.circular(26)),
          child: SafeArea(
            top: false,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                const SizedBox(height: 10),
                Container(
                  height: 4,
                  width: 38,
                  decoration: BoxDecoration(
                    color: PaperTokens.edge,
                    borderRadius: BorderRadius.circular(4),
                  ),
                ),
                Flexible(
                  child: SingleChildScrollView(
                    padding: const EdgeInsets.fromLTRB(20, 4, 20, 12),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.stretch,
                      children: [
                        Row(
                          children: [
                            Expanded(
                              child: Wrap(
                                spacing: 12,
                                alignment: WrapAlignment.spaceBetween,
                                crossAxisAlignment: WrapCrossAlignment.center,
                                children: [
                                  Text(
                                    '新建任务标签',
                                    style: PaperTokens.text(18, true),
                                  ),
                                  Text(
                                    '全公司可见',
                                    style: PaperTokens.text(
                                      12,
                                      false,
                                      PaperTokens.muted,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                            IconButton(
                              tooltip: '关闭',
                              onPressed: saving
                                  ? null
                                  : () => Navigator.pop(context),
                              icon: const Icon(Icons.close),
                            ),
                          ],
                        ),
                        TextField(
                          key: const ValueKey('task-label-name'),
                          enabled: !saving,
                          maxLength: 100,
                          decoration: PaperInput(
                            prefixIcon: const PaperPencil(),
                            hintText: '输入标签名称',
                            counterText: '',
                            errorText: name.isNotEmpty && name.trim().isEmpty
                                ? '请输入标签名称'
                                : name.trim().length > 100
                                ? '名称过长，请缩短'
                                : null,
                          ),
                          onChanged: (v) => setState(() {
                            name = v;
                            error = null;
                          }),
                        ),
                        const SizedBox(height: 12),
                        Row(
                          mainAxisAlignment: MainAxisAlignment.spaceBetween,
                          children: [
                            Flexible(
                              child: _LabelPreview(
                                name.trim().isEmpty ? '标签预览' : name.trim(),
                                tint,
                              ),
                            ),
                            const SizedBox(width: 12),
                            Text(
                              '${name.characters.length} / 100',
                              style: PaperTokens.text(
                                13,
                                false,
                                PaperTokens.muted,
                              ),
                            ),
                          ],
                        ),
                        AbsorbPointer(
                          absorbing: saving,
                          child: PaperPalette(
                            onChanged: (v) {
                              if (saving) return;
                              setState(() {
                                validColor = v != null;
                                if (v != null) tint = v;
                                error = null;
                              });
                            },
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
                if (error != null)
                  Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 16),
                    child: Text(
                      error!,
                      style: PaperTokens.text(14, false, PaperTokens.red),
                    ),
                  ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 10, 16, 12),
                  child: Row(
                    children: [
                      Expanded(
                        child: PaperButton(
                          '取消',
                          saving ? null : () => Navigator.pop(context),
                          action: PaperAction.ghost,
                        ),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        flex: 3,
                        child: PaperButton(
                          saving ? '正在保存' : '保存并选中',
                          ready ? submit : null,
                          busy: saving,
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    ),
  );
}

class _TaskLabelSheet extends StatefulWidget {
  const _TaskLabelSheet({
    required this.labels,
    required this.selected,
    this.create,
    this.disable,
  });
  final Future<void> Function(Record)? disable;
  final Future<bool> Function(Set<String>)? create;
  final List<Record> labels;
  final Set<String> selected;
  @override
  State<_TaskLabelSheet> createState() => _TaskLabelSheetState();
}

class _TaskLabelSheetState extends State<_TaskLabelSheet> {
  late final Set<String> selected = {...widget.selected};
  bool managing = false, working = false, stale = false;
  String? error;
  final removed = <String>{};
  Future<void> confirm(Record label) async {
    if (working || stale) return;
    final ok = await showDialog<bool>(
      context: context,
      builder: (c) => AlertDialog(
        backgroundColor: PaperTokens.paper,
        title: const Text('停用标签？'),
        content: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(label.title, style: PaperTokens.text(16, true)),
              const SizedBox(height: 12),
              const Text('停用后，新任务不能再选这个标签。历史任务保留原标签，客户页的关联任务可能减少。'),
              if (selected.contains(label.id) ||
                  widget.selected.contains(label.id))
                const Padding(
                  padding: EdgeInsets.only(top: 8),
                  child: Text('本次派发也将移除该标签。'),
                ),
            ],
          ),
        ),
        actions: [
          PaperButton(
            '取消',
            () => Navigator.pop(c, false),
            action: PaperAction.ghost,
          ),
          PaperButton(
            '确认停用',
            () => Navigator.pop(c, true),
            action: PaperAction.danger,
          ),
        ],
      ),
    );
    if (!mounted || ok != true) return;
    setState(() {
      working = true;
      error = null;
    });
    try {
      await widget.disable!(label);
      if (mounted) {
        setState(() {
          removed.add(label.id);
          selected.remove(label.id);
        });
      }
    } catch (e) {
      if (!mounted) return;
      setState(() {
        stale =
            e is ApiFailure &&
            [
              FailureKind.conflict,
              FailureKind.notFound,
              FailureKind.forbidden,
              FailureKind.unauthorized,
            ].contains(e.kind);
        error = stale ? '标签或权限已变化，请关闭后重新选择。' : '停用未确认，请刷新后再试。';
      });
    } finally {
      if (mounted) setState(() => working = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final labels = widget.labels.where((e) => !removed.contains(e.id)).toList();
    return PopScope(
      canPop: !working,
      child: SafeArea(
        child: Padding(
          padding: EdgeInsets.fromLTRB(
            18,
            14,
            18,
            16 + MediaQuery.viewInsetsOf(context).bottom,
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Expanded(
                    child: Text(
                      managing ? '标签管理' : '选择标签',
                      style: PaperTokens.text(18, true),
                    ),
                  ),
                  if (widget.disable != null && !stale)
                    PaperButton(
                      managing ? '完成' : '管理',
                      working
                          ? null
                          : () => setState(() => managing = !managing),
                      action: PaperAction.ghost,
                    ),
                  IconButton(
                    tooltip: '关闭',
                    onPressed: working ? null : () => Navigator.pop(context),
                    icon: const Icon(Icons.close),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              if (error != null)
                Text(
                  error!,
                  style: PaperTokens.text(14, false, PaperTokens.red),
                ),
              if (labels.isEmpty)
                const Padding(
                  padding: EdgeInsets.symmetric(vertical: 20),
                  child: Text('暂无可用标签', textAlign: TextAlign.center),
                ),
              Flexible(
                child: SingleChildScrollView(
                  child: managing
                      ? Column(
                          children: [
                            for (final label in labels)
                              Padding(
                                padding: const EdgeInsets.symmetric(
                                  vertical: 6,
                                ),
                                child: Row(
                                  children: [
                                    Expanded(
                                      child: Column(
                                        crossAxisAlignment:
                                            CrossAxisAlignment.start,
                                        children: [
                                          _LabelPreview(
                                            label.title,
                                            TaskLabelSelector._color(
                                              label.fields['color'],
                                            ),
                                          ),
                                          Text(
                                            (label.fields['departmentId'] ??
                                                        label
                                                            .fields['department_id']) ==
                                                    null
                                                ? '全公司'
                                                : '部门标签',
                                            style: PaperTokens.text(
                                              12,
                                              false,
                                              PaperTokens.muted,
                                            ),
                                          ),
                                        ],
                                      ),
                                    ),
                                    const SizedBox(width: 12),
                                    PaperButton(
                                      '停用',
                                      working || stale
                                          ? null
                                          : () => confirm(label),
                                      action: PaperAction.danger,
                                    ),
                                  ],
                                ),
                              ),
                          ],
                        )
                      : PaperFilterGrid(
                          children: [
                            for (final label in labels)
                              PaperFilter(
                                key: ValueKey('task-label-option:${label.id}'),
                                multiple: true,
                                label: Text(label.title),
                                tint: TaskLabelSelector._color(
                                  label.fields['color'],
                                ),
                                foreground: TaskLabelSelector._foreground(
                                  label.fields['color'],
                                ),
                                selected: selected.contains(label.id),
                                onSelected: (v) => setState(() {
                                  if (v) {
                                    selected.add(label.id);
                                  } else {
                                    selected.remove(label.id);
                                  }
                                }),
                              ),
                          ],
                        ),
                ),
              ),
              if (working) const PaperFeedback(PaperState.loading, '正在停用'),
              if (!managing) ...[
                const SizedBox(height: 16),
                Row(
                  children: [
                    if (widget.create != null)
                      PaperButton('＋ 新建', () async {
                        final created = await widget.create!(selected);
                        if (created && context.mounted) Navigator.pop(context);
                      }, action: PaperAction.ghost),
                    Expanded(
                      child: PaperButton(
                        '确定',
                        () => Navigator.pop(context, selected),
                      ),
                    ),
                  ],
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}
