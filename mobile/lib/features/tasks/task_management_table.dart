import 'dart:async';
import 'task_management_source.dart';
import 'package:pandora_mobile/shared/paper/paper.dart';
import 'dart:math' as math;
import 'package:pandora_mobile/theme/sunshine_palette.dart';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:pandora_mobile/core/errors/api_failure.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/models/task_display.dart';
import 'package:pandora_mobile/shared/pickers/premium_pickers.dart';
import 'package:pandora_mobile/shared/widgets.dart';
import 'package:pandora_mobile/shared/assets/curated_assets.dart';
import 'package:pandora_mobile/theme/app_theme.dart';
import 'package:pandora_mobile/shared/assets/generated_assets.dart';

class _TaskColumn {
  const _TaskColumn(
    this.label,
    this.width,
    this.value, {
    this.options,
    this.dateValue,
  });
  final String label;
  final double width;
  final String Function(Record record) value;
  final Iterable<String> Function(Record record)? options;
  final DateTime? Function(Record record)? dateValue;
}

final _taskColumns = <_TaskColumn>[
  _TaskColumn('任务名称', 168, (record) => record.title),
  _TaskColumn(
    '标签',
    112,
    (record) => taskTagNames(record.fields).join('、'),
    options: (record) => taskTagNames(record.fields),
  ),
  _TaskColumn(
    '参与人',
    144,
    (record) => taskParticipantNames(record.fields).join('、'),
    options: (record) => taskParticipantNames(record.fields),
  ),
  _TaskColumn('完成情况', 108, (record) => taskCompletionLabel(record.fields)),
  _TaskColumn(
    '开始时间',
    120,
    (record) =>
        _taskDateText(record.fields['startAt'] ?? record.fields['start_at']),
    dateValue: (record) => businessEventTime(
      record.fields['startAt'] ?? record.fields['start_at'],
    ),
  ),
  _TaskColumn(
    '截止时间',
    120,
    (record) => _taskDateText(record.fields['deadline']),
    dateValue: (record) => businessEventTime(record.fields['deadline']),
  ),
  _TaskColumn(
    '派发时间',
    120,
    (record) => _taskDateText(
      record.fields['dispatchAt'] ?? record.fields['dispatched_at'],
    ),
    dateValue: (record) => businessEventTime(
      record.fields['dispatchAt'] ?? record.fields['dispatched_at'],
    ),
  ),
];

const _emptyFilterValue = '\u0000';

String _filterOptionLabel(String value) =>
    value == _emptyFilterValue ? '未设置' : value;

String _taskDateText(Object? value) {
  final date = businessEventTime(value);
  if (date == null) return '';
  return '${date.year}-${date.month.toString().padLeft(2, '0')}-'
      '${date.day.toString().padLeft(2, '0')} '
      '${date.hour.toString().padLeft(2, '0')}:'
      '${date.minute.toString().padLeft(2, '0')}';
}

Color _taskTagColor(Map<String, dynamic> fields, [String? name]) {
  final labels = fields['labels'];
  final label = labels is List
      ? labels
            .whereType<Map>()
            .where((label) => label['name'] == name)
            .firstOrNull
      : null;
  final raw = label?['color'] ?? fields['tagColor'] ?? fields['tag_color'];
  final text = '$raw'.trim();
  if (text.isNotEmpty && text != 'null') {
    final hex = text.replaceFirst('#', '').replaceFirst('0x', '');
    final parsed = int.tryParse(hex, radix: 16);
    if (parsed != null) {
      return Color(hex.length == 6 ? 0xFF000000 | parsed : parsed);
    }
  }
  return const Color(0xFFDDF1FA);
}

class TaskManagementPage extends ConsumerStatefulWidget {
  const TaskManagementPage({super.key});

  @override
  ConsumerState<TaskManagementPage> createState() => _TaskManagementPageState();
}

class _TaskManagementPageState extends ConsumerState<TaskManagementPage> {
  final _searchController = TextEditingController();
  final _searchFocus = FocusNode();
  final _horizontalController = ScrollController();
  final Map<String, Set<String>> _filters = {};
  final Map<String, DateTime> _dateFilters = {};
  final Set<String> _pinBusy = {};

  /// 个人置顶只影响本人列表；成功后刷新列表由服务端重新排序，失败保留原状态并提示。
  Future<void> _togglePin(Record record) async {
    if (_pinBusy.contains(record.id)) return;
    final pinned = record.fields['pinned'] == true;
    setState(() => _pinBusy.add(record.id));
    try {
      await ref
          .read(repositoryProvider)
          .execute(
            'tasks/pin',
            Command(pinned ? 'unpin' : 'pin', {'id': record.id}),
          );
      ref.invalidate(recordsProvider('tasks'));
      await _load(_cursor);
      if (mounted) notice(context, pinned ? '已取消置顶' : '已置顶', success: true);
    } catch (error) {
      if (mounted) {
        notice(
          context,
          error is ApiFailure ? error.message : '置顶失败，请稍后重试',
          tone: NoticeTone.warning,
        );
      }
    } finally {
      if (mounted) setState(() => _pinBusy.remove(record.id));
    }
  }

  @override
  void dispose() {
    _searchTimer?.cancel();
    ++_generation;
    _jumpController.dispose();
    _searchController.dispose();
    _searchFocus.dispose();
    _horizontalController.dispose();
    super.dispose();
  }

  PageResult? _page;
  Object? _pageError;
  bool _loading = true;
  int _cursor = 0, _pendingCursor = 0, _generation = 0;
  Timer? _searchTimer;
  final _jumpController = TextEditingController(text: '1');

  @override
  void initState() {
    super.initState();
    Future.microtask(() => _load(0));
  }

  Future<void> _load(int cursor, {bool reset = false}) async {
    final generation = ++_generation;
    final epoch = ref.read(sessionEpochProvider);
    final loader = ref.read(taskManagementLoaderProvider);
    final query = Query(
      cursor: '$cursor',
      limit: 50,
      search: _searchController.text.trim(),
      filters: {
        for (final e in _filters.entries)
          e.key: [for (final v in e.value) v == _emptyFilterValue ? '' : v],
      },
      dates: {
        for (final e in _dateFilters.entries)
          e.key:
              '${e.value.year.toString().padLeft(4, '0')}-${e.value.month.toString().padLeft(2, '0')}-${e.value.day.toString().padLeft(2, '0')}',
      },
    );
    setState(() {
      _pendingCursor = cursor;
      _loading = true;
      _pageError = null;
      if (reset) _page = null;
    });
    try {
      final page = await loader(query);
      if (!mounted ||
          generation != _generation ||
          epoch != ref.read(sessionEpochProvider)) {
        return;
      }
      if (cursor > 0 && page.items.isEmpty) {
        await _load(math.max(0, ((page.total - 1) ~/ 50) * 50));
        return;
      }
      setState(() {
        _page = page;
        _cursor = cursor;
        _loading = false;
        _jumpController.text = '${cursor ~/ 50 + 1}';
      });
    } catch (error) {
      if (!mounted ||
          generation != _generation ||
          epoch != ref.read(sessionEpochProvider)) {
        return;
      }
      setState(() {
        _pageError = error;
        _loading = false;
        if (error is ApiFailure &&
            [
              FailureKind.forbidden,
              FailureKind.unauthorized,
              FailureKind.notFound,
            ].contains(error.kind)) {
          _page = null;
        }
      });
    }
  }

  bool get _hasQuery =>
      _searchController.text.trim().isNotEmpty ||
      _filters.values.any((values) => values.isNotEmpty) ||
      _dateFilters.isNotEmpty;

  void _queryChanged({bool debounce = false}) {
    _searchTimer?.cancel();
    ++_generation;
    setState(() {
      _page = null;
      _loading = true;
      _pageError = null;
    });
    if (debounce) {
      _searchTimer = Timer(
        const Duration(milliseconds: 300),
        () => _load(0, reset: true),
      );
    } else {
      _load(0, reset: true);
    }
  }

  Widget _pagination() {
    final page = _page;
    if (page == null) return const SizedBox.shrink();
    final pages = math.max(1, (page.total / 50).ceil());
    return Padding(
      padding: const EdgeInsets.fromLTRB(12, 8, 12, 0),
      child: Column(
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Flexible(
                child: Text(
                  '显示 ${page.items.isEmpty ? 0 : _cursor + 1}–${_cursor + page.items.length} 条 / 共 ${page.total} 条',
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ),
              const Text('每页 50 条', style: TextStyle(fontSize: 11)),
            ],
          ),
          Row(
            children: [
              PaperButton(
                '上一页',
                _loading || _cursor == 0
                    ? null
                    : () => _load(math.max(0, _cursor - 50)),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: TextField(
                  key: const ValueKey('task-page-number'),
                  controller: _jumpController,
                  enabled: !_loading,
                  keyboardType: TextInputType.number,
                  textInputAction: TextInputAction.go,
                  onSubmitted: (_) => _jump(pages),
                  decoration: PaperInput(
                    labelText: '跳转页码',
                    suffixText: '/ $pages 页',
                    isDense: true,
                  ),
                ),
              ),
              PaperButton('跳转', _loading ? null : () => _jump(pages)),
              const SizedBox(width: 8),
              PaperButton(
                '下一页',
                _loading || page.nextCursor == null
                    ? null
                    : () => _load(int.parse(page.nextCursor!)),
                action: PaperAction.primary,
              ),
            ],
          ),
        ],
      ),
    );
  }

  void _jump(int pages) {
    final page = int.tryParse(_jumpController.text);
    if (page == null || page < 1 || page > pages) {
      notice(context, '请输入1到$pages之间的页码');
      return;
    }
    FocusScope.of(context).unfocus();
    _load((page - 1) * 50);
  }

  Future<void> _editFilter(_TaskColumn column, List<Record> records) async {
    final epoch = ref.read(sessionEpochProvider);
    if (column.dateValue != null) {
      final choice = await showTuantuanBottomSheet<_TaskDateFilterResult>(
        context: context,
        isScrollControlled: true,
        useSafeArea: true,
        builder: (_) => _TaskDateFilterSheet(
          column: column,
          initialDate: _dateFilters[column.label],
        ),
      );
      if (choice == null || !mounted) return;
      setState(() {
        if (choice.clear) {
          _dateFilters.remove(column.label);
        } else if (choice.date != null) {
          _dateFilters[column.label] = choice.date!;
        }
      });
      _queryChanged();
      return;
    }
    List<String> options;
    try {
      options = (await ref.read(taskManagementOptionsProvider)(
        column.label,
      )).map((v) => v.isEmpty ? _emptyFilterValue : v).toList();
    } catch (error) {
      if (mounted) {
        notice(context, error is ApiFailure ? error.message : '筛选项读取失败，请重试');
      }
      return;
    }
    if (!mounted || epoch != ref.read(sessionEpochProvider)) return;
    final value = await showTuantuanBottomSheet<Set<String>>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      builder: (_) => _TaskFilterSheet(
        column: column,
        options: options,
        initialValues: _filters[column.label] ?? const {},
      ),
    );
    if (value == null || !mounted || epoch != ref.read(sessionEpochProvider)) return;
    setState(() {
      if (value.isEmpty) {
        _filters.remove(column.label);
      } else {
        _filters[column.label] = value;
      }
    });
    _queryChanged();
  }

  @override
  Widget build(BuildContext context) {
    ref.listen<int>(sessionEpochProvider, (before, after) {
      if (before == after) return;
      _searchTimer?.cancel();
      _filters.clear();
      _dateFilters.clear();
      _pinBusy.clear();
      _searchController.clear();
      _cursor = 0;
      _load(0, reset: true);
    });
    ref.listen(
      taskManagementLoaderProvider,
      (_, _) => _load(_cursor, reset: true),
    );
    final state = _page != null
        ? AsyncData<PageResult>(_page!)
        : _pageError != null
        ? AsyncError<PageResult>(_pageError!, StackTrace.current)
        : const AsyncLoading<PageResult>();
    final colors = Theme.of(context).colorScheme;
    final tableWidth = _taskColumns.fold<double>(
      0,
      (sum, column) => sum + column.width,
    );
    return Scaffold(
      body: TuantuanPaperBackdrop(
        child: SafeArea(
          child: Column(
            children: [
              SizedBox(
                height: 48,
                child: Stack(
                  alignment: Alignment.center,
                  children: [
                    Align(
                      alignment: Alignment.centerLeft,
                      child: _TaskIconAction(
                        tooltip: '返回',
                        icon: Icons.chevron_left_rounded,
                        onPressed: () => context.pop(),
                      ),
                    ),
                    Text(
                      '任务管理',
                      style: Theme.of(context).textTheme.titleMedium?.copyWith(
                        fontSize: 19,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ],
                ),
              ),
              Padding(
                padding: const EdgeInsets.fromLTRB(12, 12, 12, 14),
                child: TextField(
                  controller: _searchController,
                  focusNode: _searchFocus,
                  onChanged: (_) => _queryChanged(debounce: true),
                  decoration: PaperInput(
                    hintText: '搜索任务名称、标签、参与人或日期',
                    prefixIcon: const Icon(Icons.search_rounded),
                    suffixIcon: _searchController.text.isEmpty
                        ? null
                        : _TaskIconAction(
                            tooltip: '清空搜索',
                            icon: Icons.close_rounded,
                            onPressed: () {
                              _searchController.clear();
                              _queryChanged();
                            },
                          ),
                  ),
                ),
              ),
              if (_loading && _page != null)
                const LinearProgressIndicator(minHeight: 2),
              if (_pageError != null && _page != null)
                RecordFailure(_pageError!, retry: () => _load(_pendingCursor)),
              Expanded(
                child: state.when(
                  loading: () => const LoadingSkeleton(),
                  error: (error, _) =>
                      RecordFailure(error, retry: () => _load(_pendingCursor)),
                  data: (page) {
                    final rows = page.items;
                    return Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 12),
                      child: Material(
                        color: colors.surface,
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(14),
                          side: BorderSide(color: colors.outlineVariant),
                        ),
                        clipBehavior: Clip.antiAlias,
                        child: LayoutBuilder(
                          builder: (context, constraints) => Scrollbar(
                            controller: _horizontalController,
                            thumbVisibility: true,
                            trackVisibility: true,
                            thickness: 5,
                            radius: const Radius.circular(4),
                            child: SingleChildScrollView(
                              key: const ValueKey(
                                'task-table-horizontal-scroll',
                              ),
                              controller: _horizontalController,
                              scrollDirection: Axis.horizontal,
                              child: SizedBox(
                                width: tableWidth,
                                height: constraints.maxHeight,
                                child: CustomScrollView(
                                  slivers: [
                                    SliverPersistentHeader(
                                      pinned: true,
                                      delegate: _TaskHeaderDelegate(
                                        height: 48,
                                        child: Row(
                                          children: [
                                            for (final column in _taskColumns)
                                              _TaskHeaderCell(
                                                column: column,
                                                selectedCount:
                                                    _filters[column.label]
                                                        ?.length ??
                                                    (_dateFilters.containsKey(
                                                          column.label,
                                                        )
                                                        ? 1
                                                        : 0),
                                                onTap: () => _editFilter(
                                                  column,
                                                  page.items,
                                                ),
                                              ),
                                          ],
                                        ),
                                      ),
                                    ),
                                    if (rows.isEmpty)
                                      SliverFillRemaining(
                                        hasScrollBody: false,
                                        child: Center(
                                          child: Text(
                                            page.items.isEmpty && !_hasQuery
                                                ? '暂无任务记录'
                                                : '没有符合条件的任务',
                                            style: Theme.of(context)
                                                .textTheme
                                                .bodyMedium
                                                ?.copyWith(
                                                  color:
                                                      colors.onSurfaceVariant,
                                                ),
                                          ),
                                        ),
                                      )
                                    else
                                      SliverList.builder(
                                        itemCount: rows.length,
                                        itemBuilder: (context, index) => _TaskRow(
                                          record: rows[index],
                                          alternate: index.isOdd,
                                          pinBusy: _pinBusy.contains(
                                            rows[index].id,
                                          ),
                                          onPin: () => _togglePin(rows[index]),
                                          onTap: () async {
                                            await context.push(
                                              '/item/tasks/${rows[index].id}',
                                            );
                                            if (mounted) _load(_cursor);
                                          },
                                        ),
                                      ),
                                  ],
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
                    );
                  },
                ),
              ),
              _pagination(),
              Padding(
                padding: const EdgeInsets.fromLTRB(14, 10, 14, 16),
                child: Align(
                  alignment: Alignment.centerLeft,
                  child: Text(
                    '横向滑动查看全部字段 · 点击表头筛选 · 长按任务置顶',
                    style: Theme.of(context).textTheme.bodySmall?.copyWith(
                      fontSize: 11,
                      color: SunshinePalette.muted,
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _TaskFilterSheet extends StatefulWidget {
  const _TaskFilterSheet({
    required this.column,
    required this.options,
    required this.initialValues,
  });
  final _TaskColumn column;
  final List<String> options;
  final Set<String> initialValues;

  @override
  State<_TaskFilterSheet> createState() => _TaskFilterSheetState();
}

class _TaskFilterSheetState extends State<_TaskFilterSheet> {
  late final TextEditingController _controller = TextEditingController();
  late final Set<String> _selected = {...widget.initialValues};

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  void _close(Set<String> value) {
    FocusScope.of(context).unfocus(disposition: UnfocusDisposition.scope);
    Navigator.of(context).pop(value);
  }

  @override
  Widget build(BuildContext context) {
    final query = _controller.text.trim().toLowerCase();
    final visible = widget.options
        .where(
          (option) => _filterOptionLabel(option).toLowerCase().contains(query),
        )
        .toList();
    final colors = Theme.of(context).colorScheme;
    final availableHeight =
        MediaQuery.sizeOf(context).height -
        MediaQuery.viewInsetsOf(context).bottom;
    final sheetHeight = math.min(
      560.0,
      math.max(180.0, (availableHeight - 24) * .84),
    );
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 16),
      child: SizedBox(
        height: sheetHeight,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    '筛选${widget.column.label}',
                    style: Theme.of(context).textTheme.titleMedium?.copyWith(
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                ),
                TextButton(
                  onPressed: () => setState(_selected.clear),
                  child: const Text('清除'),
                ),
              ],
            ),
            const SizedBox(height: 6),
            TextField(
              controller: _controller,
              onChanged: (_) => setState(() {}),
              decoration: PaperInput(
                hintText: '搜索候选值',
                prefixIcon: const Icon(Icons.search_rounded),
                suffixIcon: _controller.text.isEmpty
                    ? null
                    : IconButton(
                        tooltip: '清空搜索',
                        onPressed: () {
                          _controller.clear();
                          setState(() {});
                        },
                        icon: const Icon(Icons.close_rounded),
                      ),
              ),
            ),
            const SizedBox(height: 8),
            Expanded(
              child: visible.isEmpty
                  ? Center(
                      child: Text(
                        '没有匹配的候选值',
                        style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                          color: colors.onSurfaceVariant,
                        ),
                      ),
                    )
                  : ListView.separated(
                      keyboardDismissBehavior:
                          ScrollViewKeyboardDismissBehavior.onDrag,
                      itemCount: visible.length,
                      separatorBuilder: (_, _) => Divider(
                        height: 1,
                        color: colors.outlineVariant.withValues(alpha: .55),
                      ),
                      itemBuilder: (context, index) {
                        final option = visible[index];
                        final selected = _selected.contains(option);
                        return InkWell(
                          key: ValueKey(
                            'task-filter-option:${_filterOptionLabel(option)}',
                          ),
                          onTap: () => setState(() {
                            if (selected) {
                              _selected.remove(option);
                            } else {
                              _selected.add(option);
                            }
                          }),
                          child: ConstrainedBox(
                            constraints: const BoxConstraints(minHeight: 48),
                            child: Padding(
                              padding: const EdgeInsets.symmetric(vertical: 4),
                              child: Row(
                                children: [
                                  Icon(
                                    selected
                                        ? Icons.check_circle_rounded
                                        : Icons.radio_button_unchecked_rounded,
                                    color: selected
                                        ? colors.primary
                                        : colors.outline,
                                  ),
                                  const SizedBox(width: 12),
                                  Expanded(
                                    child: Text(
                                      _filterOptionLabel(option),
                                      maxLines: 2,
                                      overflow: TextOverflow.ellipsis,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ),
                        );
                      },
                    ),
            ),
            const SizedBox(height: 8),
            Row(
              children: [
                Expanded(
                  child: _TaskFilterAction(
                    label: '取消',
                    onPressed: () {
                      FocusScope.of(
                        context,
                      ).unfocus(disposition: UnfocusDisposition.scope);
                      Navigator.of(context).pop();
                    },
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: _TaskFilterAction(
                    key: const ValueKey('task-filter-apply'),
                    label: _selected.isEmpty ? '应用' : '应用（${_selected.length}）',
                    emphasized: true,
                    onPressed: () => _close({..._selected}),
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _TaskDateFilterResult {
  const _TaskDateFilterResult({this.date, this.clear = false});

  final DateTime? date;
  final bool clear;
}

class _TaskDateFilterSheet extends StatefulWidget {
  const _TaskDateFilterSheet({required this.column, this.initialDate});

  final _TaskColumn column;
  final DateTime? initialDate;

  @override
  State<_TaskDateFilterSheet> createState() => _TaskDateFilterSheetState();
}

class _TaskDateFilterSheetState extends State<_TaskDateFilterSheet> {
  DateTime? _selected;

  @override
  void initState() {
    super.initState();
    _selected = widget.initialDate;
  }

  Future<void> _selectDate() async {
    final value = await showPremiumDatePicker(
      context,
      initial: _selected ?? DateTime.now(),
      title: '选择${widget.column.label}日期',
    );
    if (value != null && mounted) setState(() => _selected = value);
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.fromLTRB(20, 12, 20, 20),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            '筛选${widget.column.label}',
            style: Theme.of(
              context,
            ).textTheme.titleMedium?.copyWith(fontWeight: FontWeight.w800),
          ),
          const SizedBox(height: 16),
          Material(
            color: colors.surfaceContainerHighest.withValues(alpha: .48),
            borderRadius: BorderRadius.circular(12),
            child: InkWell(
              key: const ValueKey('task-date-filter-picker'),
              borderRadius: BorderRadius.circular(12),
              onTap: _selectDate,
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 14,
                ),
                child: Row(
                  children: [
                    Icon(Icons.calendar_month_rounded, color: colors.primary),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        _selected == null
                            ? '选择日期'
                            : '${_selected!.year}年${_selected!.month}月${_selected!.day}日',
                      ),
                    ),
                    Icon(
                      Icons.chevron_right_rounded,
                      color: colors.onSurfaceVariant,
                    ),
                  ],
                ),
              ),
            ),
          ),
          const SizedBox(height: 16),
          Row(
            children: [
              Expanded(
                child: _TaskFilterAction(
                  label: '清除此筛选',
                  onPressed: () => Navigator.of(
                    context,
                  ).pop(const _TaskDateFilterResult(clear: true)),
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: _TaskFilterAction(
                  key: const ValueKey('task-date-filter-apply'),
                  label: '应用',
                  emphasized: true,
                  onPressed: _selected == null
                      ? null
                      : () => Navigator.of(
                          context,
                        ).pop(_TaskDateFilterResult(date: _selected)),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _TaskFilterAction extends StatelessWidget {
  const _TaskFilterAction({
    super.key,
    required this.label,
    required this.onPressed,
    this.emphasized = false,
  });
  final String label;
  final VoidCallback? onPressed;
  final bool emphasized;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Material(
      color: emphasized ? colors.primaryContainer : colors.surface,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: BorderSide(color: colors.outlineVariant),
      ),
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onPressed,
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48),
          child: Center(
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
              child: Text(
                label,
                style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                  color: emphasized
                      ? colors.onPrimaryContainer
                      : colors.onSurface,
                  fontWeight: FontWeight.w600,
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _TaskIconAction extends StatelessWidget {
  const _TaskIconAction({
    required this.tooltip,
    required this.icon,
    required this.onPressed,
  });
  final String tooltip;
  final IconData icon;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Semantics(
      button: true,
      label: tooltip,
      child: Tooltip(
        message: tooltip,
        child: Material(
          color: Colors.transparent,
          child: InkWell(
            onTap: onPressed,
            borderRadius: BorderRadius.circular(14),
            child: SizedBox(
              width: 48,
              height: 48,
              child: Icon(icon, color: colors.onSurfaceVariant),
            ),
          ),
        ),
      ),
    );
  }
}

class _TaskHeaderDelegate extends SliverPersistentHeaderDelegate {
  const _TaskHeaderDelegate({required this.height, required this.child});
  final double height;
  final Widget child;

  @override
  double get minExtent => height;
  @override
  double get maxExtent => height;
  @override
  Widget build(
    BuildContext context,
    double shrinkOffset,
    bool overlapsContent,
  ) => child;
  @override
  bool shouldRebuild(_TaskHeaderDelegate oldDelegate) =>
      child != oldDelegate.child;
}

class _TaskHeaderCell extends StatelessWidget {
  const _TaskHeaderCell({
    required this.column,
    required this.selectedCount,
    required this.onTap,
  });
  final _TaskColumn column;
  final int selectedCount;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => SizedBox(
    width: column.width,
    height: 48,
    child: Material(
      color: selectedCount > 0
          ? SunshinePalette.butter
          : const Color(0xFFFFF6D5),
      child: InkWell(
        key: ValueKey('task-filter-header:${column.label}'),
        onTap: onTap,
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: 12),
          decoration: const BoxDecoration(
            border: Border(
              right: BorderSide(color: SunshinePalette.line),
              bottom: BorderSide(color: SunshinePalette.line),
            ),
          ),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  column.label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.labelLarge?.copyWith(
                    color: selectedCount > 0
                        ? SunnyPalette.primaryStrong
                        : SunnyPalette.ink,
                    fontWeight: FontWeight.w500,
                  ),
                ),
              ),
              if (selectedCount > 0)
                Container(
                  constraints: const BoxConstraints(minWidth: 20),
                  height: 20,
                  alignment: Alignment.center,
                  padding: const EdgeInsets.symmetric(horizontal: 5),
                  decoration: BoxDecoration(
                    color: SunnyPalette.primaryContainer,
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: Text(
                    '$selectedCount',
                    style: Theme.of(context).textTheme.labelSmall?.copyWith(
                      color: SunnyPalette.primaryStrong,
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                )
              else
                const Icon(
                  Icons.keyboard_arrow_down_rounded,
                  size: 18,
                  color: SunnyPalette.muted,
                ),
            ],
          ),
        ),
      ),
    ),
  );
}

class _TaskRow extends StatelessWidget {
  const _TaskRow({
    required this.record,
    required this.onTap,
    required this.onPin,
    this.pinBusy = false,
    this.alternate = false,
  });
  final Record record;
  final VoidCallback onTap;
  final VoidCallback onPin;
  final bool pinBusy, alternate;

  Future<void> _showValue(BuildContext context, int index, String value) async {
    final entries = _taskColumns[index].options?.call(record).toList();
    await showTuantuanBottomSheet<void>(
      context: context,
      useSafeArea: true,
      isScrollControlled: true,
      builder: (_) => Padding(
        padding: const EdgeInsets.fromLTRB(20, 16, 20, 28),
        child: ConstrainedBox(
          constraints: BoxConstraints(
            maxHeight: MediaQuery.sizeOf(context).height * .75,
          ),
          child: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(
                  _taskColumns[index].label,
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                const SizedBox(height: 10),
                if (entries != null && entries.isNotEmpty)
                  for (final entry in entries)
                    Padding(
                      padding: const EdgeInsets.symmetric(vertical: 8),
                      child: SelectableText(entry),
                    )
                else
                  SelectableText(value.isEmpty ? '未设置' : value),
                const SizedBox(height: 12),
                TextButton(
                  onPressed: () => Navigator.of(context).pop(),
                  child: const Text('收起'),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final pinned = record.fields['pinned'] == true;
    return Material(
      color: alternate ? const Color(0xFFFFFDF7) : SunshinePalette.surface,
      child: IntrinsicHeight(
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            for (var index = 0; index < _taskColumns.length; index++)
              Container(
                width: _taskColumns[index].width,
                constraints: const BoxConstraints(minHeight: 83),
                decoration: const BoxDecoration(
                  border: Border(
                    right: BorderSide(color: SunshinePalette.line),
                    bottom: BorderSide(color: SunshinePalette.line),
                  ),
                ),
                child: InkWell(
                  key: ValueKey(
                    'task-cell:${record.id}:${_taskColumns[index].label}',
                  ),
                  onTap: index == 0
                      ? onTap
                      : () => _showValue(
                          context,
                          index,
                          _taskColumns[index].value(record),
                        ),
                  child: Padding(
                    padding: const EdgeInsets.all(10),
                    child: Align(
                      alignment: Alignment.centerLeft,
                      child: index == 0
                          ? Row(
                              children: [
                                IconButton(
                                  key: ValueKey('task-pin-${record.id}'),
                                  tooltip: pinned ? '取消置顶' : '置顶任务',
                                  onPressed: pinBusy ? null : onPin,
                                  constraints: const BoxConstraints(
                                    minWidth: 48,
                                    minHeight: 48,
                                  ),
                                  icon: Icon(
                                    pinned
                                        ? Icons.push_pin
                                        : Icons.push_pin_outlined,
                                    size: 20,
                                    color: pinned
                                        ? SunshinePalette.accentInk
                                        : SunshinePalette.muted,
                                  ),
                                ),
                                Expanded(child: _valueText(context, index)),
                              ],
                            )
                          : _valueText(context, index),
                    ),
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _valueText(BuildContext context, int index) {
    final value = _taskColumns[index].value(record);
    if (index == 1 || index == 2) {
      final values = _taskColumns[index].options!.call(record).toList();
      return Semantics(
        label: '查看全部${_taskColumns[index].label}，共${values.length}项',
        child: Wrap(
          spacing: 4,
          runSpacing: 4,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            for (final item in values.take(2))
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 2),
                child: index == 1
                    ? AppLabelBadge(
                        item,
                        color: _taskTagColor(record.fields, item),
                        compact: true,
                      )
                    : AppLabelBadge(
                        item,
                        color: const Color(0xFFF5EDDA),
                        compact: true,
                      ),
              ),
            if (values.isEmpty)
              Text('—', style: Theme.of(context).textTheme.bodySmall),
            if (values.length > 2)
              Text(
                '+${values.length - 2} 展开',
                key: ValueKey(
                  'task-expand:${record.id}:${_taskColumns[index].label}',
                ),
                style: Theme.of(context).textTheme.bodySmall?.copyWith(
                  color: Theme.of(context).colorScheme.primary,
                ),
              ),
          ],
        ),
      );
    }
    if (index == 3) {
      return AppLabelBadge(
        value,
        compact: true,
        color: value == '已验收' || value == '已归档'
            ? SunshinePalette.successSurface
            : SunshinePalette.butter,
      );
    }
    return Text(
      value.isEmpty ? '—' : value,
      maxLines: index == 0 ? 2 : 3,
      overflow: TextOverflow.ellipsis,
      style: Theme.of(context).textTheme.bodySmall?.copyWith(
        fontSize: index >= 4 ? 11 : 13,
        color: index >= 4 ? SunshinePalette.muted : SunshinePalette.ink,
        fontWeight: index == 0 ? FontWeight.w600 : FontWeight.w400,
        height: 1.35,
      ),
    );
  }
}
