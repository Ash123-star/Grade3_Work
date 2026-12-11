import 'dart:convert';
import 'dart:async';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/foundation.dart';
import 'package:dio/dio.dart';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:pandora_mobile/core/config.dart';
import 'package:pandora_mobile/core/errors/api_failure.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/local/calendar_command_store.dart';
import 'package:pandora_mobile/shared/pickers/premium_pickers.dart';
import 'package:pandora_mobile/shared/pickers/organization_directory.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/models/task_display.dart'
    show taskCompletionLabel;
import 'package:pandora_mobile/data/models/attachments.dart';
import 'package:pandora_mobile/shared/widgets/attachment_widgets.dart';
import 'package:pandora_mobile/shared/widgets/floating_feedback.dart';

import 'crm_components.dart';
import 'crm_live_api.dart';

part 'crm_live_customer.dart';
part 'crm_live_access.dart';
part 'crm_live_forms.dart';
part 'crm_live_sharing.dart';
part 'crm_live_transfer.dart';

const _kinds = {
  'PERFORMANCE': '赛演',
  'PRIVATE_BANQUET': '私宴',
  'COMPANY_VISIT': '企业参访',
  'SALON': '沙龙',
};
const _actions = {
  'EDIT': '修改资料',
  'END_ACTIVITY': '结束活动',
  'CONFIRM_DELIVERY': '确认交付',
};

class LiveCrmWorkspace extends ConsumerWidget {
  const LiveCrmWorkspace({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final session = ref.watch(sessionProvider);
    final epoch = ref.watch(sessionEpochProvider);
    if (!session.canReadBusiness || ref.watch(liveCrmDeniedProvider(epoch))) {
      return const _AccessDenied(directory: true);
    }
    return _Directory(
      key: ValueKey(epoch),
      scope: _Scope(
        ref.watch(liveCrmApiProvider),
        epoch,
        founder: session.role == UserRole.founder,
        administrator: session.administrator,
      ),
    );
  }
}

class MyOfflineActivitiesPage extends ConsumerWidget {
  const MyOfflineActivitiesPage({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final session = ref.watch(sessionProvider);
    final epoch = ref.watch(sessionEpochProvider);
    if (AppConfig.mock) {
      return CrmFrame(
        title: '线下活动',
        subtitle: '我负责与参与的赛演、私宴、参访与沙龙',
        backLabel: '返回我的',
        back: () => context.canPop() ? context.pop() : context.go('/me'),
        body: crmEmpty('暂无已关联的线下活动', '正式连接企业后端后，这里将展示你作为负责人或参与员工的线下业务与交付进度。'),
      );
    }
    if (!session.canReadBusiness || ref.watch(liveCrmDeniedProvider(epoch))) {
      return const _AccessDenied();
    }
    return _Records(
      _Scope(
        ref.watch(liveCrmApiProvider),
        epoch,
        founder: session.role == UserRole.founder,
        administrator: session.administrator,
      ),
      {'id': session.id, 'name': session.name, 'status': 'ACTIVE'},
      employee: true,
      backLabel: '返回我的',
      onBack: () => context.canPop() ? context.pop() : context.go('/me'),
    );
  }
}

class _Scope {
  const _Scope(
    this.api,
    this.epoch, {
    this.founder = false,
    this.administrator = false,
  });
  final LiveCrmApi api;
  final int epoch;
  final bool founder, administrator;
  bool get managesDelivery => founder || administrator;

  Future<T?> open<T>(BuildContext context, Widget page) {
    final reduceMotion = MediaQuery.disableAnimationsOf(context);
    final duration = reduceMotion
        ? Duration.zero
        : const Duration(milliseconds: 220);
    return Navigator.of(context).push<T>(
      PageRouteBuilder<T>(
        transitionDuration: duration,
        reverseTransitionDuration: duration,
        pageBuilder: (context, _, _) => Consumer(
          builder: (_, ref, _) {
            final session = ref.watch(sessionProvider);
            return ref.watch(sessionEpochProvider) == epoch &&
                    session.canReadBusiness &&
                    !ref.watch(liveCrmDeniedProvider(epoch))
                ? page
                : const _AccessDenied();
          },
        ),
        transitionsBuilder: (context, animation, _, child) {
          if (reduceMotion) return child;
          final curved = CurvedAnimation(
            parent: animation,
            curve: Curves.easeOutCubic,
          );
          return FadeTransition(
            opacity: curved,
            child: SlideTransition(
              position: Tween<Offset>(
                begin: const Offset(0.05, 0),
                end: Offset.zero,
              ).animate(curved),
              child: child,
            ),
          );
        },
      ),
    );
  }
}

class _AccessDenied extends StatelessWidget {
  const _AccessDenied({this.directory = false});
  final bool directory;

  @override
  Widget build(BuildContext context) => CrmFrame(
    title: '客户手帐',
    subtitle: '',
    backLabel: directory ? '返回公司' : '返回',
    back: () => context.canPop() ? context.pop() : context.go('/view'),
    body: crmEmpty('无权访问客户目录', '请确认账号有效，或联系创始人分享需要查看的客户资料。'),
  );
}

String _error(Object? error) => error is ApiFailure
    ? switch (error.code) {
        'DELIVERY_REVIEW_PENDING' => '已有待审申请，请刷新记录。',
        'INVALID_DELIVERY_TRANSITION' => '活动或交付状态已改变，请刷新记录。',
        'VERSION_CONFLICT' => '这条记录已更新，请返回详情查看最新版本。',
        'INVALID_EMPLOYEE' => '负责人或参与员工已不可用，请重新选择。',
        'CUSTOMER_ARCHIVED' => '客户已归档，不能修改此记录。',
        'CUSTOMER_EXTERNAL_CONFLICT' => '商城外部 ID 已被其他客户使用。',
        'MALL_MEMBER_CONFLICT' => '该商城会员已绑定其他客户。',
        'BENEFIT_EXPIRED' => '权益不在有效期内，无法核销。',
        'BENEFIT_EXHAUSTED' => '权益可用次数已用完。',
        'BENEFIT_DISABLED' => '这项权益已停用。',
        'INVALID_DATE_RANGE' => '结束日期不能早于开始日期。',
        'NO_CHANGE' => '资料没有变化。',
        _ => error.message,
      }
    : '暂时无法读取数据，请重试。';

Widget _failure(Object? error, VoidCallback retry) => Column(
  crossAxisAlignment: CrossAxisAlignment.stretch,
  children: [
    crmHint(_error(error), error: true),
    if (error is! ApiFailure ||
        ![FailureKind.forbidden, FailureKind.unauthorized].contains(error.kind))
      CrmButton('重试', retry),
  ],
);

Widget _tile(String title, String subtitle, VoidCallback onTap) => Padding(
  padding: const EdgeInsets.symmetric(vertical: 4),
  child: CrmSurface(
    Row(
      children: [
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [crmText(title, 16, bold: true), crmSmall(subtitle)],
          ),
        ),
        const Icon(Icons.chevron_right, color: CrmTone.muted),
      ],
    ),
    onTap: onTap,
    padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
  ),
);

class _Paged extends StatefulWidget {
  const _Paged({
    super.key,
    required this.load,
    required this.row,
    this.empty = '暂无记录',
    this.emptyWidget,
    this.revision = 0,
    this.query,
  });
  final Future<CrmPage> Function(int cursor) load;
  final Widget Function(CrmRow row) row;
  final String empty;
  final Widget? emptyWidget;
  final int revision;
  final Object? query;

  @override
  State<_Paged> createState() => _PagedState();
}

class _PagedState extends State<_Paged> {
  final cursors = [0];
  late Future<CrmPage> page = widget.load(0);
  List<CrmRow>? visibleRows;

  @override
  void didUpdateWidget(covariant _Paged oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.query != widget.query) {
      cursors
        ..clear()
        ..add(0);
      page = widget.load(0);
    } else if (oldWidget.revision != widget.revision) {
      page = widget.load(cursors.last);
    }
  }

  void reload() => setState(() {
    page = widget.load(cursors.last);
  });

  Future<void> refresh() async {
    cursors
      ..clear()
      ..add(0);
    reload();
    await page.then<void>((_) {}, onError: (Object _) {});
  }

  @override
  Widget build(BuildContext context) => FutureBuilder(
    key: ObjectKey(page),
    future: page,
    builder: (context, snapshot) {
      visibleRows = snapshot.data?.rows;
      if (snapshot.hasError) return _failure(snapshot.error, reload);
      if (!snapshot.hasData) return const LinearProgressIndicator();
      final data = snapshot.requireData;
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (data.rows.isEmpty) widget.emptyWidget ?? crmHint(widget.empty),
          ...data.rows.map(widget.row),
          if (cursors.length > 1 || data.next != null)
            Padding(
              padding: const EdgeInsets.only(top: 6),
              child: Row(
                children: [
                  Expanded(
                    child: CrmButton(
                      '上一页',
                      cursors.length == 1
                          ? null
                          : () {
                              cursors.removeLast();
                              reload();
                            },
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: CrmButton(
                      '下一页',
                      data.next == null
                          ? null
                          : () {
                              cursors.add(data.next!);
                              reload();
                            },
                    ),
                  ),
                ],
              ),
            ),
        ],
      );
    },
  );
}

class _Search extends StatefulWidget {
  const _Search(this.label, this.onChanged);
  final String label;
  final ValueChanged<String> onChanged;

  @override
  State<_Search> createState() => _SearchState();
}

class _SearchState extends State<_Search> {
  final controller = TextEditingController();

  @override
  void dispose() {
    controller.dispose();
    super.dispose();
  }

  void submit() {
    FocusScope.of(context).unfocus();
    widget.onChanged(controller.text.trim());
  }

  @override
  Widget build(BuildContext context) => TextField(
    controller: controller,
    maxLength: 100,
    textInputAction: TextInputAction.search,
    onSubmitted: (_) => submit(),
    decoration: InputDecoration(
      labelText: widget.label,
      counterText: '',
      suffixIcon: IconButton(
        tooltip: '搜索',
        onPressed: submit,
        icon: const Icon(Icons.search),
      ),
      border: const OutlineInputBorder(),
    ),
  );
}

class _Directory extends StatefulWidget {
  const _Directory({super.key, required this.scope});
  final _Scope scope;

  @override
  State<_Directory> createState() => _DirectoryState();
}

class _DirectoryState extends State<_Directory> {
  Map<String, String> filters = {};
  final pageKey = GlobalKey<_PagedState>();
  Future<void> filter() async {
    final selected = await crmSheet<Map<String, String>>(context, (context) {
      final values = {...filters};
      final fields = [
        ..._profileFields.where(
          (f) => {'tier', 'source', 'lifecycleStage'}.contains(f.key),
        ),
        _ValueField(
          'tag',
          '标签',
          30,
          choices: {
            for (final tag in {..._commonCustomerTags, ...?knownTags}) tag: tag,
          },
        ),
        const _ValueField(
          'status',
          '客户状态',
          16,
          choices: {'ACTIVE': '有效', 'ARCHIVED': '归档'},
        ),
        const _ValueField(
          'sort',
          '排序',
          32,
          choices: {'updatedAt': '最近更新', 'lastFollowUpAt': '最近跟进'},
        ),
      ];
      return StatefulBuilder(
        builder: (context, update) => CrmSheetBody(
          '筛选客户',
          Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              for (final field in fields) ...[
                PremiumDropdownField<String>(
                  initialValue: values[field.key] ?? '',
                  sheetTitle: field.label,
                  decoration: InputDecoration(labelText: field.label),
                  items: [
                    const DropdownMenuItem(value: '', child: Text('全部')),
                    for (final entry in field.choices.entries)
                      DropdownMenuItem(
                        value: entry.key,
                        child: Text(entry.value),
                      ),
                  ],
                  onChanged: (value) =>
                      update(() => values[field.key] = value ?? ''),
                ),
                crmGap,
              ],
              crmSmall('未跟进天数'),
              Wrap(
                spacing: 6,
                children: [
                  for (final days in ['', '7', '15', '30', '60'])
                    ChoiceChip(
                      label: Text(days.isEmpty ? '全部' : '$days天'),
                      selected: (values['silentDays'] ?? '') == days,
                      onSelected: (_) =>
                          update(() => values['silentDays'] = days),
                    ),
                ],
              ),
            ],
          ),
          actions: crmActions(
            CrmButton(
              '重置',
              values.values.every((v) => v.isEmpty)
                  ? null
                  : () => update(() => values.clear()),
            ),
            CrmButton(
              '应用筛选',
              () => Navigator.pop(context, values),
              primary: true,
            ),
            primaryFlex: 2,
          ),
        ),
      );
    });
    if (mounted && selected != null) {
      setState(
        () =>
            filters = Map.of(selected)
              ..removeWhere((_, value) => value.isEmpty),
      );
    }
  }

  Set<String>? get knownTags {
    final rows = pageKey.currentState?.visibleRows;
    if (rows == null) return null;
    return {
      ?filters['tag'],
      for (final row in rows)
        if (row['tags'] is List)
          for (final tag in (row['tags'] as List).whereType<String>()) tag,
    };
  }

  int view = 0, type = 0;
  String search = '';
  int revision = 0;

  Future<void> openCustomer(CrmRow row) => widget.scope.open<void>(
    context,
    _Customer(widget.scope, crmValue(row, 'id'), () {
      if (mounted) setState(() => revision++);
    }),
  );

  Future<void> addCustomer() async {
    final row = await widget.scope.open<CrmRow>(
      context,
      _ProfileForm(widget.scope),
    );
    if (!mounted || row == null) return;
    setState(() => revision++);
    await openCustomer(row);
  }

  Future<void> openTransfer() async {
    await widget.scope.open<bool>(
      context,
      _TransferPage(
        widget.scope,
        search,
        ['', 'INDIVIDUAL', 'ENTERPRISE'][type],
        filters,
      ),
    );
    if (mounted) setState(() => revision++);
  }

  @override
  Widget build(BuildContext context) {
    final employee = view == 1;
    final scope = widget.scope;
    final hasActiveSearchOrFilter =
        search.isNotEmpty || filters.isNotEmpty || (!employee && type != 0);
    return CrmFrame(
      title: '客户手帐',
      subtitle: '客户档案、会员与服务交付',
      backLabel: '返回公司',
      back: () => context.canPop() ? context.pop() : context.go('/view'),
      onRefresh: () async {
        await pageKey.currentState?.refresh();
      },
      dock: employee
          ? null
          : _DirectoryDock(
              founder: scope.founder,
              onTransfer: openTransfer,
              onPrimary: scope.founder
                  ? addCustomer
                  : () => scope.open<void>(context, _Discovery(scope)),
            ),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _DirectoryDeck(
            showViewSwitch: scope.administrator || scope.founder,
            view: view,
            onViewChanged: (value) {
              if (view != value) {
                setState(() {
                  view = value;
                  search = '';
                });
              }
            },
            employee: employee,
            search: search,
            onSearchChanged: (s) => setState(() => search = s),
            filterCount: filters.length,
            onFilter: filter,
          ),
          if (!employee) ...[
            const SizedBox(height: 10),
            _DirectoryTypeBar(
              selected: type,
              onSelected: (value) => setState(() => type = value),
              sortLabel: filters['sort'] == 'lastFollowUpAt'
                  ? '按最近跟进'
                  : '按最近更新',
            ),
            if (filters.isNotEmpty) ...[
              const SizedBox(height: 8),
              _DirectoryActiveFilters(
                filters: filters,
                onRemove: (key) => setState(() {
                  filters = Map.of(filters)..remove(key);
                }),
                onClearAll: () => setState(() => filters = {}),
              ),
            ],
          ],
          const SizedBox(height: 10),
          _Paged(
            key: pageKey,
            query: (view, type, search, jsonEncode(filters)),
            revision: revision,
            load: (cursor) => employee
                ? scope.api.employees(cursor, search, activeOnly: false)
                : scope.api.customersFiltered(
                    cursor,
                    search,
                    ['', 'INDIVIDUAL', 'ENTERPRISE'][type],
                    filters,
                  ),
            empty: employee
                ? '暂无匹配员工'
                : scope.founder
                ? '暂无匹配客户'
                : '暂无已分享的客户资料，可联系创始人分享',
            emptyWidget: _DirectoryEmpty(
              employee: employee,
              founder: scope.founder,
              hasCriteria: hasActiveSearchOrFilter,
              onClear: () => setState(() {
                search = '';
                filters = {};
                type = 0;
              }),
            ),
            row: (row) => employee
                ? _DirectoryEmployeeCard(
                    row: row,
                    onTap: () => scope.open<void>(
                      context,
                      _Records(scope, row, employee: true),
                    ),
                  )
                : _DirectoryCustomerCard(
                    row: row,
                    onTap: () => openCustomer(row),
                  ),
          ),
        ],
      ),
    );
  }
}

class _DirectoryDeck extends StatefulWidget {
  const _DirectoryDeck({
    required this.showViewSwitch,
    required this.view,
    required this.onViewChanged,
    required this.employee,
    required this.search,
    required this.onSearchChanged,
    required this.filterCount,
    required this.onFilter,
  });
  final bool showViewSwitch, employee;
  final int view, filterCount;
  final String search;
  final ValueChanged<int> onViewChanged;
  final ValueChanged<String> onSearchChanged;
  final VoidCallback onFilter;

  @override
  State<_DirectoryDeck> createState() => _DirectoryDeckState();
}

class _DirectoryDeckState extends State<_DirectoryDeck> {
  late final TextEditingController controller = TextEditingController(
    text: widget.search,
  );

  @override
  void didUpdateWidget(covariant _DirectoryDeck oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.view != widget.view ||
        (oldWidget.search != widget.search &&
            controller.text.trim() != widget.search)) {
      controller.value = TextEditingValue(
        text: widget.search,
        selection: TextSelection.collapsed(offset: widget.search.length),
      );
    }
  }

  @override
  void dispose() {
    controller.dispose();
    super.dispose();
  }

  void submit() {
    FocusScope.of(context).unfocus();
    widget.onSearchChanged(controller.text.trim());
  }

  void clear() {
    controller.clear();
    FocusScope.of(context).unfocus();
    widget.onSearchChanged('');
  }

  Widget _filterButton({bool expanded = false}) {
    final active = widget.filterCount > 0;
    final button = TextButton(
      onPressed: widget.onFilter,
      style: TextButton.styleFrom(
        foregroundColor: CrmTone.accent,
        backgroundColor: active ? const Color(0xFFFFF0AC) : Colors.transparent,
        minimumSize: const Size(48, 44),
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 6),
        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
      ),
      child: Row(
        mainAxisSize: expanded ? MainAxisSize.max : MainAxisSize.min,
        mainAxisAlignment: MainAxisAlignment.center,
        children: [
          const Icon(Icons.tune_rounded, size: 16),
          const SizedBox(width: 4),
          Flexible(
            child: Text(
              '筛选客户',
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: crmStyle(12.5, color: CrmTone.accent, bold: true),
            ),
          ),
          if (active) ...[
            const SizedBox(width: 5),
            Container(
              constraints: const BoxConstraints(minWidth: 18, minHeight: 18),
              padding: const EdgeInsets.symmetric(horizontal: 5),
              alignment: Alignment.center,
              decoration: BoxDecoration(
                color: CrmTone.accent,
                borderRadius: BorderRadius.circular(99),
              ),
              child: Text(
                '${widget.filterCount}',
                style: crmStyle(
                  10.5,
                  color: CrmTone.surface,
                  bold: true,
                  height: 1.2,
                ),
              ),
            ),
          ],
        ],
      ),
    );
    return expanded ? SizedBox(width: double.infinity, child: button) : button;
  }

  @override
  Widget build(BuildContext context) {
    final reduceMotion = MediaQuery.disableAnimationsOf(context);
    final textScale = MediaQuery.textScalerOf(context).scale(1);
    return Container(
      padding: const EdgeInsets.all(10),
      decoration: BoxDecoration(
        gradient: const LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: [Color(0xFFFBF4DE), Color(0xFFF7EFDA)],
        ),
        border: Border.all(color: const Color(0xFFEADCB8)),
        borderRadius: BorderRadius.circular(20),
      ),
      child: LayoutBuilder(
        builder: (context, constraints) {
          final stackFilter =
              !widget.employee && constraints.maxWidth < 310 && textScale > 1.2;
          return Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (widget.showViewSwitch) ...[
                Container(
                  padding: const EdgeInsets.all(3),
                  decoration: BoxDecoration(
                    color: const Color(0x103D352B),
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: Row(
                    children: [
                      for (final (index, label) in const [
                        '客户目录',
                        '员工视角',
                      ].indexed) ...[
                        if (index > 0) const SizedBox(width: 4),
                        Expanded(
                          child: Semantics(
                            selected: widget.view == index,
                            child: AnimatedContainer(
                              duration: reduceMotion
                                  ? Duration.zero
                                  : const Duration(milliseconds: 180),
                              curve: Curves.easeOutCubic,
                              decoration: BoxDecoration(
                                color: widget.view == index
                                    ? CrmTone.surface
                                    : Colors.transparent,
                                borderRadius: BorderRadius.circular(9),
                                boxShadow: widget.view == index
                                    ? const [
                                        BoxShadow(
                                          color: Color(0x1A5F471B),
                                          blurRadius: 8,
                                          offset: Offset(0, 2),
                                        ),
                                      ]
                                    : null,
                              ),
                              child: TextButton(
                                onPressed: () => widget.onViewChanged(index),
                                style: TextButton.styleFrom(
                                  minimumSize: const Size(0, 44),
                                  padding: const EdgeInsets.symmetric(
                                    horizontal: 6,
                                    vertical: 4,
                                  ),
                                  foregroundColor: widget.view == index
                                      ? CrmTone.ink
                                      : CrmTone.muted,
                                  backgroundColor: Colors.transparent,
                                  tapTargetSize:
                                      MaterialTapTargetSize.shrinkWrap,
                                  shape: RoundedRectangleBorder(
                                    borderRadius: BorderRadius.circular(9),
                                  ),
                                ),
                                child: crmText(
                                  label,
                                  13.5,
                                  color: widget.view == index
                                      ? CrmTone.ink
                                      : CrmTone.muted,
                                  bold: widget.view == index,
                                  align: TextAlign.center,
                                ),
                              ),
                            ),
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
                const SizedBox(height: 9),
              ],
              Container(
                decoration: BoxDecoration(
                  color: CrmTone.surface,
                  border: Border.all(color: const Color(0xFFE6DAB9)),
                  borderRadius: BorderRadius.circular(14),
                ),
                padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 2),
                child: Row(
                  children: [
                    IconButton(
                      tooltip: '搜索',
                      onPressed: submit,
                      constraints: const BoxConstraints(
                        minWidth: 40,
                        minHeight: 44,
                      ),
                      padding: EdgeInsets.zero,
                      icon: const Icon(
                        Icons.search_rounded,
                        size: 20,
                        color: CrmTone.muted,
                      ),
                    ),
                    Expanded(
                      child: TextField(
                        controller: controller,
                        maxLength: 100,
                        textInputAction: TextInputAction.search,
                        onSubmitted: (_) => submit(),
                        style: crmStyle(14),
                        decoration: InputDecoration(
                          hintText: widget.employee ? '搜索员工' : '搜索客户',
                          hintStyle: crmStyle(14, color: CrmTone.muted),
                          counterText: '',
                          filled: false,
                          isDense: true,
                          contentPadding: const EdgeInsets.symmetric(
                            vertical: 11,
                          ),
                          border: InputBorder.none,
                          enabledBorder: InputBorder.none,
                          focusedBorder: InputBorder.none,
                        ),
                      ),
                    ),
                    ValueListenableBuilder<TextEditingValue>(
                      valueListenable: controller,
                      builder: (_, value, _) => value.text.isEmpty
                          ? const SizedBox.shrink()
                          : IconButton(
                              tooltip: '清空搜索',
                              onPressed: clear,
                              constraints: const BoxConstraints(
                                minWidth: 36,
                                minHeight: 44,
                              ),
                              padding: EdgeInsets.zero,
                              icon: const Icon(
                                Icons.cancel_rounded,
                                size: 18,
                                color: CrmTone.muted,
                              ),
                            ),
                    ),
                    if (!widget.employee && !stackFilter) ...[
                      Container(width: 1, height: 22, color: CrmTone.line),
                      const SizedBox(width: 2),
                      _filterButton(),
                    ],
                  ],
                ),
              ),
              if (stackFilter) ...[
                const SizedBox(height: 8),
                DecoratedBox(
                  decoration: BoxDecoration(
                    color: CrmTone.surface,
                    border: Border.all(color: const Color(0xFFE6DAB9)),
                    borderRadius: BorderRadius.circular(12),
                  ),
                  child: _filterButton(expanded: true),
                ),
              ],
            ],
          );
        },
      ),
    );
  }
}

class _DirectoryTypeBar extends StatelessWidget {
  const _DirectoryTypeBar({
    required this.selected,
    required this.onSelected,
    required this.sortLabel,
  });
  final int selected;
  final ValueChanged<int> onSelected;
  final String sortLabel;

  @override
  Widget build(BuildContext context) => Wrap(
    alignment: WrapAlignment.spaceBetween,
    crossAxisAlignment: WrapCrossAlignment.center,
    spacing: 8,
    runSpacing: 6,
    children: [
      Wrap(
        spacing: 6,
        runSpacing: 6,
        children: [
          for (final (index, label) in const ['全部', '个人', '企业'].indexed)
            Semantics(
              selected: index == selected,
              child: Material(
                color: index == selected
                    ? const Color(0xFFFFF0AC)
                    : CrmTone.chips,
                shape: RoundedRectangleBorder(
                  borderRadius: BorderRadius.circular(999),
                  side: BorderSide(
                    color: index == selected
                        ? const Color(0xFFE5CA68)
                        : Colors.transparent,
                  ),
                ),
                clipBehavior: Clip.antiAlias,
                child: InkWell(
                  onTap: () => onSelected(index),
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(
                      minWidth: 52,
                      minHeight: 38,
                    ),
                    child: Padding(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 14,
                        vertical: 7,
                      ),
                      child: Center(
                        widthFactor: 1,
                        child: crmText(
                          label,
                          13,
                          color: index == selected
                              ? CrmTone.ink
                              : CrmTone.muted,
                          bold: index == selected,
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
      Padding(
        padding: const EdgeInsets.only(right: 2),
        child: crmText(sortLabel, 11.5, color: CrmTone.muted),
      ),
    ],
  );
}

class _DirectoryActiveFilters extends StatelessWidget {
  const _DirectoryActiveFilters({
    required this.filters,
    required this.onRemove,
    required this.onClearAll,
  });
  final Map<String, String> filters;
  final ValueChanged<String> onRemove;
  final VoidCallback onClearAll;

  String _labelFor(String key, String value) {
    final choices = {
      for (final f in _profileFields)
        if (f.choices.isNotEmpty) f.key: f.choices,
      'status': const {'ACTIVE': '有效', 'ARCHIVED': '归档'},
      'sort': const {'updatedAt': '最近更新', 'lastFollowUpAt': '最近跟进'},
    };
    return switch (key) {
      'tier' => '等级: ${choices[key]?[value] ?? value}',
      'source' => '来源: ${choices[key]?[value] ?? value}',
      'lifecycleStage' => '阶段: ${choices[key]?[value] ?? value}',
      'tag' => '标签: #$value',
      'status' => '状态: ${choices[key]?[value] ?? value}',
      'sort' => '排序: ${choices[key]?[value] ?? value}',
      'silentDays' => '未跟进 ≥ $value天',
      _ => '$key: $value',
    };
  }

  @override
  Widget build(BuildContext context) => Wrap(
    spacing: 6,
    runSpacing: 6,
    crossAxisAlignment: WrapCrossAlignment.center,
    children: [
      for (final entry in filters.entries)
        InputChip(
          label: Text(
            _labelFor(entry.key, entry.value),
            style: crmStyle(11.5, color: CrmTone.accent, bold: true),
          ),
          backgroundColor: const Color(0xFFFFF3C2),
          side: const BorderSide(color: Color(0xFFEAD486)),
          deleteIcon: const Icon(
            Icons.close_rounded,
            size: 14,
            color: CrmTone.accent,
          ),
          onDeleted: () => onRemove(entry.key),
          visualDensity: VisualDensity.compact,
          materialTapTargetSize: MaterialTapTargetSize.shrinkWrap,
        ),
      CrmButton('清除筛选', onClearAll, plain: true, height: 36, size: 12.5),
    ],
  );
}

class _DirectoryCustomerCard extends StatelessWidget {
  const _DirectoryCustomerCard({required this.row, required this.onTap});
  final CrmRow row;
  final VoidCallback onTap;

  static const _tierLabels = {
    'STANDARD': '标准',
    'SILVER': '银卡',
    'GOLD': '金卡',
    'BLACK_VIP': '黑卡',
    'STRATEGIC': '战略',
  };
  static const _stageLabels = {
    'LEAD': '线索',
    'PROSPECT': '潜客',
    'ACTIVE_CUSTOMER': '活跃客户',
    'AT_RISK': '流失风险',
    'ARCHIVED': '归档',
  };

  (String, bool)? _followUpHint() {
    final raw = crmValue(row, 'lastFollowUpAt');
    if (raw.isEmpty) return null;
    final parsed = DateTime.tryParse(raw);
    if (parsed == null) return null;
    final days = DateTime.now().toUtc().difference(parsed.toUtc()).inDays;
    if (days <= 0) return ('今天跟进', false);
    if (days >= 30) return ('$days天未跟进', true);
    return ('$days天前跟进', false);
  }

  Color _ribbonColor(bool partial, bool enterprise) {
    if (partial || row['status'] == 'ARCHIVED') return const Color(0xFFD6CCB6);
    if (row['lifecycleStage'] == 'AT_RISK') return const Color(0xFFD6766C);
    final tier = crmValue(row, 'tier');
    if (tier == 'BLACK_VIP' || tier == 'STRATEGIC') return CrmTone.yellow;
    return enterprise ? const Color(0xFF7F9DB8) : const Color(0xFF75A887);
  }

  Widget _tierPill(String code) {
    final label = _tierLabels[code];
    if (label == null) return const SizedBox.shrink();
    final (bg, fg) = switch (code) {
      'BLACK_VIP' => (CrmTone.ink, CrmTone.yellow),
      'STRATEGIC' => (const Color(0xFFF8ECD0), const Color(0xFF7A4F0B)),
      'GOLD' => (const Color(0xFFFFF0B4), CrmTone.accent),
      'SILVER' => (const Color(0xFFEDF2F7), const Color(0xFF415A70)),
      _ => (CrmTone.chips, CrmTone.muted),
    };
    return _ledgerPill(label, bg, fg);
  }

  Widget? _stagePill() {
    final stage = crmValue(row, 'lifecycleStage');
    final label = _stageLabels[stage];
    if (label != null) {
      final (bg, fg) = switch (stage) {
        'ACTIVE_CUSTOMER' => (const Color(0xFFEAF4ED), CrmTone.green),
        'AT_RISK' => (const Color(0xFFFBECE7), CrmTone.red),
        'PROSPECT' => (const Color(0xFFEDF2F7), const Color(0xFF415A70)),
        _ => (CrmTone.chips, CrmTone.muted),
      };
      return _ledgerPill(label, bg, fg);
    }
    if (row['status'] == 'ARCHIVED') {
      return _ledgerPill('归档', CrmTone.chips, CrmTone.muted);
    }
    return null;
  }

  @override
  Widget build(BuildContext context) {
    final partial = !row.containsKey('kind');
    final enterprise = row['kind'] == 'ENTERPRISE';
    final name = crmValue(row, 'name').isEmpty
        ? '已分享客户资料'
        : crmValue(row, 'name');
    final industry = crmValue(row, 'industry');
    final phone = crmValue(row, 'phone');
    final owner = crmValue(row, 'ownerName');
    final tier = crmValue(row, 'tier');
    final tags = row['tags'] is List
        ? (row['tags'] as List).whereType<String>().where((t) => t.isNotEmpty).toList()
        : const <String>[];
    final followUp = _followUpHint();
    final subtitle = partial
        ? '仅显示已分享的内容'
        : enterprise
        ? (industry.isEmpty ? '企业客户' : '企业客户 · $industry')
        : (phone.isEmpty ? '个人客户' : '个人客户 · $phone');
    final stageBadge = partial
        ? _ledgerPill('部分授权', CrmTone.chips, CrmTone.muted)
        : _stagePill();

    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: CrmSurface(
        IntrinsicHeight(
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Container(width: 5, color: _ribbonColor(partial, enterprise)),
              Expanded(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(12, 11, 12, 10),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Wrap(
                                  spacing: 6,
                                  runSpacing: 4,
                                  crossAxisAlignment: WrapCrossAlignment.center,
                                  children: [
                                    crmText(name, 15.5, bold: true, height: 1.35),
                                    if (!partial && tier.isNotEmpty)
                                      _tierPill(tier),
                                  ],
                                ),
                                const SizedBox(height: 3),
                                crmText(
                                  subtitle,
                                  12,
                                  color: CrmTone.muted,
                                  height: 1.45,
                                ),
                              ],
                            ),
                          ),
                          if (stageBadge != null) ...[
                            const SizedBox(width: 8),
                            stageBadge,
                          ],
                        ],
                      ),
                      const SizedBox(height: 9),
                      const Divider(height: 1, color: Color(0xFFEDE3CA)),
                      const SizedBox(height: 8),
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.center,
                        children: [
                          Expanded(
                            child: Wrap(
                              spacing: 6,
                              runSpacing: 4,
                              crossAxisAlignment: WrapCrossAlignment.center,
                              children: [
                                if (partial)
                                  crmText(
                                    '按条目授权可见',
                                    11.5,
                                    color: CrmTone.muted,
                                  )
                                else ...[
                                  if (owner.isNotEmpty)
                                    crmText(
                                      '负责: $owner',
                                      11.5,
                                      color: CrmTone.muted,
                                    ),
                                  if (followUp != null)
                                    crmText(
                                      owner.isNotEmpty
                                          ? '· ${followUp.$1}'
                                          : followUp.$1,
                                      11.5,
                                      color: followUp.$2
                                          ? CrmTone.red
                                          : CrmTone.muted,
                                      bold: followUp.$2,
                                    ),
                                  if (tags.isNotEmpty)
                                    Container(
                                      padding: const EdgeInsets.symmetric(
                                        horizontal: 6,
                                        vertical: 2,
                                      ),
                                      decoration: BoxDecoration(
                                        color: const Color(0xFFF6F1E4),
                                        borderRadius: BorderRadius.circular(6),
                                      ),
                                      child: crmText(
                                        '#${tags.first}',
                                        10.5,
                                        color: CrmTone.muted,
                                      ),
                                    ),
                                  if (owner.isEmpty &&
                                      followUp == null &&
                                      tags.isEmpty)
                                    crmText(
                                      '点击查看档案与交付',
                                      11.5,
                                      color: CrmTone.muted,
                                    ),
                                ],
                              ],
                            ),
                          ),
                          const SizedBox(width: 6),
                          crmText(
                            '手帐 ›',
                            11.5,
                            color: CrmTone.accent,
                            bold: true,
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
        onTap: onTap,
        radius: 16,
        padding: EdgeInsets.zero,
      ),
    );
  }
}

class _DirectoryEmployeeCard extends StatelessWidget {
  const _DirectoryEmployeeCard({required this.row, required this.onTap});
  final CrmRow row;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final disabled = row['status'] == 'DISABLED';
    final name = crmValue(row, 'name').isEmpty
        ? '未命名员工'
        : crmValue(row, 'name');
    return Padding(
      padding: const EdgeInsets.only(bottom: 10),
      child: CrmSurface(
        IntrinsicHeight(
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Container(
                width: 5,
                color: disabled
                    ? const Color(0xFFD6CCB6)
                    : const Color(0xFF75A887),
              ),
              Expanded(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(12, 11, 12, 10),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Row(
                        children: [
                          Expanded(
                            child: crmText(name, 15.5, bold: true, height: 1.35),
                          ),
                          const SizedBox(width: 8),
                          _ledgerPill(
                            disabled ? '已停用' : '在职',
                            disabled ? CrmTone.chips : const Color(0xFFEAF4ED),
                            disabled ? CrmTone.muted : CrmTone.green,
                          ),
                        ],
                      ),
                      const SizedBox(height: 9),
                      const Divider(height: 1, color: Color(0xFFEDE3CA)),
                      const SizedBox(height: 8),
                      Row(
                        children: [
                          Expanded(
                            child: crmText(
                              '负责与参与的线下业务',
                              11.5,
                              color: CrmTone.muted,
                            ),
                          ),
                          crmText(
                            '查看记录 ›',
                            11.5,
                            color: CrmTone.accent,
                            bold: true,
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
        onTap: onTap,
        radius: 16,
        padding: EdgeInsets.zero,
      ),
    );
  }
}

Widget _ledgerPill(String label, Color bg, Color fg) => Container(
  padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 2.5),
  decoration: BoxDecoration(
    color: bg,
    borderRadius: BorderRadius.circular(7),
  ),
  child: Text(
    label,
    style: TextStyle(
      fontSize: 11,
      fontWeight: FontWeight.w700,
      color: fg,
      height: 1.3,
    ),
  ),
);

class _DirectoryEmpty extends StatelessWidget {
  const _DirectoryEmpty({
    required this.employee,
    required this.founder,
    required this.hasCriteria,
    required this.onClear,
  });
  final bool employee, founder, hasCriteria;
  final VoidCallback onClear;

  @override
  Widget build(BuildContext context) {
    final String title;
    final String message;
    String? dockGuide;
    if (employee) {
      title = '暂无匹配员工';
      message = hasCriteria ? '试试更换姓名关键词，或清空搜索条件。' : '当前暂无可查看的员工记录。';
    } else if (hasCriteria) {
      title = '没有找到匹配客户';
      message = '当前搜索或筛选条件没有命中客户，可清除筛选后查看全部。';
    } else if (founder) {
      title = '暂无匹配客户';
      message = '可以先新增第一位客户档案，或批量导入现有客户表。';
      dockGuide = '点击底部「新增客户」快速建档';
    } else {
      title = '暂无已分享的客户资料';
      message = '暂无已分享的客户资料，可联系创始人分享';
      dockGuide = '点击底部「申请访问客户」即可发起读取申请';
    }

    return Container(
      margin: const EdgeInsets.only(top: 6),
      padding: const EdgeInsets.fromLTRB(20, 26, 20, 22),
      decoration: BoxDecoration(
        color: CrmTone.surface,
        border: Border.all(color: const Color(0xFFDFD2B2)),
        borderRadius: BorderRadius.circular(20),
      ),
      child: Column(
        children: [
          Container(
            width: 64,
            height: 64,
            decoration: BoxDecoration(
              color: const Color(0xFFFFF8DC),
              borderRadius: BorderRadius.circular(20),
            ),
            child: const Icon(
              Icons.menu_book_rounded,
              size: 32,
              color: CrmTone.accent,
            ),
          ),
          const SizedBox(height: 12),
          crmText(title, 16, bold: true, align: TextAlign.center),
          const SizedBox(height: 6),
          crmText(
            message,
            13,
            color: CrmTone.muted,
            height: 1.6,
            align: TextAlign.center,
          ),
          if (hasCriteria) ...[
            const SizedBox(height: 16),
            SizedBox(
              width: 168,
              child: CrmButton(
                employee ? '清空搜索' : '清除筛选',
                onClear,
                primary: true,
                height: 44,
                size: 13.5,
              ),
            ),
          ] else if (dockGuide != null) ...[
            const SizedBox(height: 14),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 7),
              decoration: BoxDecoration(
                color: const Color(0xFFFFF8DC),
                borderRadius: BorderRadius.circular(10),
              ),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Icon(
                    Icons.arrow_downward_rounded,
                    size: 14,
                    color: CrmTone.accent,
                  ),
                  const SizedBox(width: 5),
                  Flexible(
                    child: crmText(
                      dockGuide,
                      12,
                      color: CrmTone.accent,
                      bold: true,
                      align: TextAlign.center,
                    ),
                  ),
                ],
              ),
            ),
          ],
        ],
      ),
    );
  }
}

class _DirectoryDock extends StatelessWidget {
  const _DirectoryDock({
    required this.founder,
    required this.onTransfer,
    required this.onPrimary,
  });
  final bool founder;
  final VoidCallback onTransfer, onPrimary;

  @override
  Widget build(BuildContext context) {
    final textScale = MediaQuery.textScalerOf(context).scale(1);
    return LayoutBuilder(
      builder: (context, constraints) {
        final hideIcons = constraints.maxWidth < 330 && textScale > 1.2;
        final secondary = TextButton(
          onPressed: onTransfer,
          style: TextButton.styleFrom(
            foregroundColor: CrmTone.ink,
            backgroundColor: CrmTone.surface,
            minimumSize: const Size(0, 48),
            padding: EdgeInsets.symmetric(
              horizontal: hideIcons ? 8 : 10,
              vertical: 8,
            ),
            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
            side: const BorderSide(color: CrmTone.outline),
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(14),
            ),
          ),
          child: Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              if (!hideIcons) ...[
                Icon(
                  founder
                      ? Icons.swap_horiz_rounded
                      : Icons.ios_share_rounded,
                  size: 16,
                  color: CrmTone.ink,
                ),
                const SizedBox(width: 5),
              ],
              Flexible(
                child: Text(
                  founder ? '导入 / 导出客户' : '导出可见客户',
                  textAlign: TextAlign.center,
                  maxLines: 2,
                  style: crmStyle(13, bold: true, height: 1.25),
                ),
              ),
            ],
          ),
        );
        final primary = DecoratedBox(
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(14),
            boxShadow: const [
              BoxShadow(
                color: Color(0x24C79A00),
                blurRadius: 8,
                offset: Offset(0, 2),
              ),
            ],
          ),
          child: TextButton(
            onPressed: onPrimary,
            style: TextButton.styleFrom(
              foregroundColor: CrmTone.ink,
              backgroundColor: CrmTone.yellow,
              minimumSize: const Size(0, 48),
              padding: EdgeInsets.symmetric(
                horizontal: hideIcons ? 8 : 12,
                vertical: 8,
              ),
              tapTargetSize: MaterialTapTargetSize.shrinkWrap,
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(14),
              ),
            ),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                if (!hideIcons) ...[
                  Icon(
                    founder ? Icons.add_rounded : Icons.vpn_key_outlined,
                    size: 17,
                    color: CrmTone.ink,
                  ),
                  const SizedBox(width: 5),
                ],
                Flexible(
                  child: Text(
                    founder ? '新增客户' : '申请访问客户',
                    textAlign: TextAlign.center,
                    maxLines: 2,
                    style: crmStyle(13.5, bold: true, height: 1.25),
                  ),
                ),
              ],
            ),
          ),
        );
        return Row(
          children: [
            Expanded(flex: 100, child: secondary),
            const SizedBox(width: 9),
            Expanded(flex: 112, child: primary),
          ],
        );
      },
    );
  }
}

class _Records extends StatefulWidget {
  const _Records(
    this.scope,
    this.identity, {
    required this.employee,
    this.embedded = false,
    this.allowCreate = false,
    this.backLabel = '返回',
    this.onBack,
  });
  final _Scope scope;
  final CrmRow identity;
  final bool employee, embedded, allowCreate;
  final String backLabel;
  final VoidCallback? onBack;

  @override
  State<_Records> createState() => _RecordsState();
}

class _RecordsState extends State<_Records> {
  bool pending = false;
  var pageKey = GlobalKey<_PagedState>();

  Future<void> create() async {
    final id = await widget.scope.open<String>(
      context,
      _Change(widget.scope, customerId: crmValue(widget.identity, 'id')),
    );
    if (!mounted || id == null) return;
    pageKey.currentState?.reload();
    await open(id);
  }

  Future<void> open(String id) async {
    await widget.scope.open<void>(context, _Detail(widget.scope, id));
    if (mounted) pageKey.currentState?.reload();
  }

  @override
  Widget build(BuildContext context) {
    final createButton =
        (widget.scope.managesDelivery || widget.allowCreate) &&
            !widget.employee &&
            (widget.identity['status'] == 'ACTIVE' || widget.allowCreate)
        ? SizedBox(
            width: double.infinity,
            child: CrmButton('登记线下业务', create, primary: true),
          )
        : null;
    final body = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (widget.embedded && createButton != null) ...[createButton, crmGap],
        CrmSegments(['全部记录', '待交付'], pending ? 1 : 0, (selected) {
          if (pending != (selected == 1)) {
            setState(() {
              pending = selected == 1;
              pageKey = GlobalKey<_PagedState>();
            });
          }
        }),
        crmGap,
        KeyedSubtree(
          key: ValueKey(pending),
          child: _Paged(
            key: pageKey,
            load: (cursor) => widget.scope.api.records(
              cursor,
              id: crmValue(widget.identity, 'id'),
              byEmployee: widget.employee,
              pendingOnly: pending,
            ),
            row: (row) {
              final delivered = row['deliveryStatus'] == 'DELIVERED';
              final kindLabel = _kinds[row['kind']] ?? '线下业务';
              return Padding(
                padding: const EdgeInsets.symmetric(vertical: 4),
                child: CrmSurface(
                  Row(
                    children: [
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Wrap(
                              spacing: 6,
                              runSpacing: 4,
                              crossAxisAlignment: WrapCrossAlignment.center,
                              children: [
                                crmStatusPill(kindLabel, accent: true),
                                crmStatusPill(
                                  delivered ? '服务已交付' : '服务待交付',
                                  positive: delivered,
                                ),
                              ],
                            ),
                            const SizedBox(height: 6),
                            crmText(crmValue(row, 'title'), 16, bold: true),
                            crmSmall(
                              '${widget.employee ? '${crmValue(row, 'customerName')} · ' : ''}'
                              '${crmValue(row, 'businessDate')} · '
                              '${row['activityStatus'] == 'ENDED' ? '活动已结束' : '活动待结束'}',
                            ),
                          ],
                        ),
                      ),
                      const Icon(Icons.chevron_right, color: CrmTone.muted),
                    ],
                  ),
                  onTap: () => open(crmValue(row, 'id')),
                  padding: const EdgeInsets.symmetric(
                    horizontal: 14,
                    vertical: 12,
                  ),
                ),
              );
            },
          ),
        ),
      ],
    );
    if (widget.embedded) return body;
    return CrmFrame(
      title: crmValue(widget.identity, 'name'),
      subtitle: widget.employee ? '负责与参与的线下业务' : '客户线下业务',
      backLabel: widget.backLabel,
      back: widget.onBack ?? () => Navigator.of(context).pop(),
      onRefresh: () async => await pageKey.currentState?.refresh(),
      dock: createButton,
      body: body,
    );
  }
}

class _Detail extends StatefulWidget {
  const _Detail(this.scope, this.id);
  final _Scope scope;
  final String id;

  @override
  State<_Detail> createState() => _DetailState();
}

class _DetailState extends State<_Detail> {
  late Future<CrmRow> record = widget.scope.api.detail(widget.id);
  bool withdrawing = false;
  String? error;

  void reload() => setState(() {
    error = null;
    record = widget.scope.api.detail(widget.id);
  });

  Future<void> change(String action, CrmRow row) async {
    if (action == 'EDIT') {
      await widget.scope.open<String>(
        context,
        _Change(widget.scope, current: row, action: action),
      );
    } else {
      await crmSheet<bool>(
        context,
        (_) => _ValueForm(
          title: _actions[action]!,
          submitLabel: '提交审核',
          inSheet: true,
          fields: const [
            _ValueField('reason', '申请理由', 500, required: true, multiline: true),
          ],
          onConflict: reload,
          submit: (body, key) => widget.scope.api.submit(widget.id, {
            ...body,
            'action': action,
            'version': row['version'],
          }, key),
        ),
        dismissible: false,
      );
    }
    if (mounted) reload();
  }

  Future<void> withdraw(String id, {bool customer = false}) async {
    if (withdrawing) return;
    setState(() {
      withdrawing = true;
      error = null;
    });
    try {
      if (customer) {
        await widget.scope.api.withdrawCustomerChangeRequest(id);
      } else {
        await widget.scope.api.withdraw(id);
      }
      if (mounted) reload();
    } catch (e) {
      if (mounted) setState(() => error = _error(e));
    } finally {
      if (mounted) setState(() => withdrawing = false);
    }
  }

  @override
  Widget build(BuildContext context) => PopScope(
    canPop: !withdrawing,
    child: CrmFrame(
      title: '线下业务详情',
      subtitle: '',
      back: () {
        if (!withdrawing) Navigator.of(context).pop();
      },
      body: FutureBuilder(
        key: ObjectKey(record),
        future: record,
        builder: (context, snapshot) {
          if (snapshot.hasError) return _failure(snapshot.error, reload);
          if (!snapshot.hasData) return const LinearProgressIndicator();
          final row = snapshot.requireData;
          final review = row['pendingReview'] as CrmRow?;
          final ended = row['activityStatus'] == 'ENDED';
          final delivered = row['deliveryStatus'] == 'DELIVERED';
          final transition = !ended
              ? 'END_ACTIVITY'
              : !delivered
              ? 'CONFIRM_DELIVERY'
              : null;
          return Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Padding(
                padding: const EdgeInsets.fromLTRB(4, 4, 4, 18),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    crmSmall(_kinds[row['kind']] ?? '线下业务'),
                    const SizedBox(height: 4),
                    crmText(crmValue(row, 'title'), 23, bold: true),
                  ],
                ),
              ),
              crmText('交付进度', 16, bold: true),
              const SizedBox(height: 8),
              _DeliveryStage(
                label: '活动',
                status: ended ? '活动已结束' : '活动待结束',
                icon: Icons.event_outlined,
                done: ended,
              ),
              _DeliveryStage(
                label: '服务交付',
                status: delivered ? '服务已交付' : '服务待交付',
                icon: Icons.inventory_2_outlined,
                done: delivered,
              ),
              const SizedBox(height: 16),
              if (error != null) _DeliveryError(error!),
              if (review != null) ...[
                crmHint('${_actions[review['action']] ?? '变更'}待审，正式记录尚未改变。'),
                const SizedBox(height: 8),
                if (review['canOpen'] == true)
                  CrmButton(
                    '查看审核申请',
                    withdrawing
                        ? null
                        : () async {
                            await context.push(
                              '/me/reviews/${Uri.encodeComponent(crmValue(review, 'id'))}',
                            );
                            if (mounted) reload();
                          },
                    primary: true,
                  ),
                if (review['canWithdraw'] == true)
                  CrmButton(
                    withdrawing ? '正在撤回' : '撤回申请',
                    withdrawing
                        ? null
                        : () => withdraw(
                            crmValue(review, 'id'),
                            customer: review['kind'] == 'CUSTOMER',
                          ),
                    plain: true,
                  ),
                crmGap,
              ],
              if (row['customerStatus'] == 'ARCHIVED')
                crmHint('客户已归档，此记录仅供查看。'),
              if ((widget.scope.managesDelivery ||
                      row['canRequestEdit'] == true) &&
                  review == null &&
                  row['customerStatus'] != 'ARCHIVED') ...[
                if (widget.scope.managesDelivery && transition != null) ...[
                  CrmButton(
                    _actions[transition]!,
                    () => change(transition, row),
                    primary: true,
                  ),
                  const SizedBox(height: 8),
                ],
                CrmButton('修改资料', () => change('EDIT', row)),
                const SizedBox(height: 16),
              ],
              crmText('业务资料', 16, bold: true),
              for (final pair in [
                ('客户', crmValue(row, 'customerName')),
                ('业务日期', crmValue(row, 'businessDate')),
                ('业务负责人', crmValue(row, 'ownerName')),
                ('地点', crmValue(row, 'location')),
                ('实际结果／说明', crmValue(row, 'outcome')),
                (
                  '参与员工',
                  crmRows(
                    row['participantDetails'],
                  ).map((p) => p['name']).join('、'),
                ),
              ])
                Padding(
                  padding: const EdgeInsets.symmetric(vertical: 8),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      crmSmall(pair.$1),
                      crmText(pair.$2.isEmpty ? '无' : pair.$2, 15),
                    ],
                  ),
                ),
              crmGap,
              for (final file in crmRows(row['attachments']))
                _FollowupFileView(file, onUnavailable: reload),
              CrmButton('刷新记录', withdrawing ? null : reload, plain: true),
            ],
          );
        },
      ),
    ),
  );
}

class _DeliveryStage extends StatelessWidget {
  const _DeliveryStage({
    required this.label,
    required this.status,
    required this.icon,
    required this.done,
  });

  final String label, status;
  final IconData icon;
  final bool done;

  @override
  Widget build(BuildContext context) => Container(
    margin: const EdgeInsets.only(bottom: 6),
    padding: const EdgeInsets.all(12),
    decoration: crmBox(radius: 8),
    child: Row(
      children: [
        SizedBox(
          width: 36,
          height: 36,
          child: DecoratedBox(
            decoration: crmBox(
              color: done ? const Color(0xffe5f1e7) : CrmTone.chips,
              border: null,
              radius: 8,
            ),
            child: Icon(
              icon,
              size: 20,
              color: done ? CrmTone.green : CrmTone.ink,
            ),
          ),
        ),
        const SizedBox(width: 12),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [crmSmall(label), crmText(status, 14, bold: true)],
          ),
        ),
        const SizedBox(width: 8),
        Icon(
          done ? Icons.check_circle_outline : Icons.schedule,
          color: done ? CrmTone.green : CrmTone.muted,
          size: 20,
        ),
      ],
    ),
  );
}

class _DeliveryError extends StatelessWidget {
  const _DeliveryError(this.message);
  final String message;

  @override
  Widget build(BuildContext context) =>
      Semantics(liveRegion: true, child: crmHint(message, error: true));
}

class _Change extends ConsumerStatefulWidget {
  const _Change(this.scope, {this.customerId, this.current, this.action});
  final _Scope scope;
  final String? customerId, action;
  final CrmRow? current;

  @override
  ConsumerState<_Change> createState() => _ChangeState();
}

class _ChangeState extends ConsumerState<_Change> {
  final form = GlobalKey<FormState>();
  final keys = <String, String>{};
  late final title = TextEditingController(
    text: widget.current?['title'] as String?,
  );
  late final date = TextEditingController(
    text: widget.current?['businessDate'] as String?,
  );
  final reason = TextEditingController();
  final debitAmount = TextEditingController();
  final debitReason = TextEditingController();
  final debitQuantity = TextEditingController(text: '1');
  late final location = TextEditingController(
    text: widget.current?['location'] as String?,
  );
  late final outcome = TextEditingController(
    text: widget.current?['outcome'] as String?,
  );
  final participationFiles = <_FollowupUpload>[];
  bool useMemberValue = false;
  bool canDebit = false;

  @override
  void initState() {
    super.initState();
    if (widget.action == null && widget.customerId != null) {
      widget.scope.api
          .customer(widget.customerId!)
          .then((data) {
            if (mounted) {
              setState(
                () => canDebit =
                    (data['memberValue'] as CrmRow?)?['canDebit'] == true,
              );
            }
          })
          .catchError((Object _) {
            // Submission rechecks current authorization on the server.
          });
    }
  }

  CrmRow? activity;
  String? kind;
  late CrmRow? owner = widget.current == null
      ? null
      : {
          'id': widget.current!['ownerId'],
          'name': widget.current!['ownerName'],
        };
  late final people = [...crmRows(widget.current?['participantDetails'])];
  bool busy = false;
  String? error;
  bool refreshRequired = false;
  bool get editFields => widget.action == null || widget.action == 'EDIT';
  bool get creating => widget.action == null;
  bool get linked => widget.current?['activityId'] != null;

  @override
  void dispose() {
    title.dispose();
    date.dispose();
    reason.dispose();
    debitAmount.dispose();
    debitReason.dispose();
    debitQuantity.dispose();
    location.dispose();
    outcome.dispose();
    for (final file in participationFiles) {
      file.token?.cancel();
    }
    super.dispose();
  }

  Future<void> pick({required bool responsible}) async {
    if (responsible) {
      final result = await widget.scope.open<CrmRow>(
        context,
        _EmployeePicker(
          widget.scope,
          const {},
          organization: !widget.scope.managesDelivery,
        ),
      );
      if (!mounted || result == null) return;
      setState(() {
        owner = result;
        people.removeWhere((person) => person['id'] == result['id']);
        if (!refreshRequired) error = null;
      });
    } else {
      final result = await widget.scope.open<List<CrmRow>>(
        context,
        _EmployeePicker(
          widget.scope,
          {if (owner != null) crmValue(owner!, 'id')},
          maximum: 50,
          initial: people,
          organization: !widget.scope.managesDelivery,
        ),
      );
      if (!mounted || result == null) return;
      setState(() {
        people
          ..clear()
          ..addAll(result);
        if (!refreshRequired) error = null;
      });
    }
  }

  Future<void> pickActivity() async {
    final selected = await widget.scope.open<CrmRow>(
      context,
      _ActivityPicker(widget.scope),
    );
    if (!mounted || selected == null) return;
    setState(() {
      activity = selected;
      error = null;
    });
  }

  Future<void> pickDate() async {
    final current = DateTime.tryParse(date.text);
    final value = await showPremiumDatePicker(
      context,
      initial: current,
      firstDate: DateTime(1900),
      lastDate: DateTime(2100, 12, 31),
      title: '选择业务日期',
    );
    if (!mounted || value == null) return;
    setState(() => date.text = value.toIso8601String().split('T').first);
  }

  Future<void> save() async {
    if (busy || refreshRequired) return;
    if (participationFiles.any((file) => file.saved == null)) {
      setState(() => error = '请先完成附件上传或移除失败的附件。');
      return;
    }
    FocusScope.of(context).unfocus();
    if (!form.currentState!.validate()) {
      setState(() => error = '请检查表单中的必填项和日期格式。');
      return;
    }
    final standalone = creating && activity == null;
    if (standalone && kind == null) {
      setState(() => error = '请选择业务类型。');
      return;
    }
    if ((standalone || widget.action == 'EDIT') && date.text.isEmpty) {
      setState(() => error = '请选择业务日期。');
      return;
    }
    if (editFields && owner == null) {
      setState(() => error = '请选择业务负责人。');
      return;
    }
    final body = <String, dynamic>{
      if (widget.customerId != null) 'customerId': widget.customerId,
      if (creating && activity != null) 'activityId': activity!['id'],
      if (widget.action != null) ...{
        'action': widget.action,
        'reason': reason.text.trim(),
        'version': widget.current!['version'],
      },
      if (standalone || widget.action == 'EDIT') ...{
        'kind': standalone ? kind : widget.current!['kind'],
        'title': title.text.trim(),
        'businessDate': date.text.trim(),
      },
      if (editFields) ...{
        'location': location.text.trim(),
        'outcome': outcome.text.trim(),
        'ownerId': owner!['id'],
        'participants': people.map((p) => crmValue(p, 'id')).toList()..sort(),
      },
      if (creating)
        'attachmentIds':
            participationFiles.map((file) => file.saved!.id).toList()..sort(),
    };
    CrmRow? debit;
    if (useMemberValue) {
      final businessDate = activity?['businessDate'] ?? date.text;
      debit = {
        'amount': debitAmount.text.trim(),
        'businessAt': '${businessDate}T00:00:00+08:00',
        'type': activity == null ? 'SERVICE' : 'ACTIVITY',
        'content': activity?['title'] ?? title.text.trim(),
        'quantity': int.parse(debitQuantity.text.trim()),
        'reason': debitReason.text.trim(),
      };
    }
    final key = keys.putIfAbsent(
      jsonEncode([body, debit]),
      newCalendarCommandKey,
    );
    setState(() {
      busy = true;
      error = null;
    });
    try {
      final result = widget.action == null
          ? useMemberValue || !widget.scope.managesDelivery
                ? await widget.scope.api.registerParticipation(
                    widget.customerId!,
                    {...body}..remove('customerId'),
                    debit,
                    key,
                  )
                : await widget.scope.api.create(body, key)
          : !widget.scope.managesDelivery && widget.action == 'EDIT'
          ? await widget.scope.api.submitCustomerChangeRequest(
              crmValue(widget.current!, 'customerId'),
              {
                'changeType': 'PARTICIPATION_UPDATE',
                'deliveryId': widget.current!['id'],
                'expectedVersion': widget.current!['version'],
                'reason': reason.text.trim(),
                'changes': {...body}
                  ..removeWhere(
                    (key, _) =>
                        const {'action', 'version', 'reason'}.contains(key),
                  ),
              },
              key,
            )
          : await widget.scope.api.submit(
              crmValue(widget.current!, 'id'),
              body,
              key,
            );
      if (mounted) Navigator.of(context).pop(crmValue(result, 'id'));
    } catch (e) {
      if (mounted) {
        setState(() {
          error = _error(e);
          refreshRequired =
              e is ApiFailure &&
              const {
                'VERSION_CONFLICT',
                'INVALID_DELIVERY_TRANSITION',
              }.contains(e.code);
        });
      }
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Widget input(TextEditingController controller, String label, int max) =>
      Padding(
        padding: const EdgeInsets.only(bottom: 12),
        child: TextFormField(
          controller: controller,
          enabled: !busy,
          maxLength: max,
          decoration: InputDecoration(
            labelText: label,
            counterText: '',
            border: const OutlineInputBorder(),
          ),
          validator: (value) => (value?.trim().isEmpty ?? true) ? '必填' : null,
        ),
      );

  Future<void> pickParticipationFiles() async {
    if (busy) return;
    final selected = await ref.read(attachmentPickerProvider)(false);
    if (!mounted || selected == null) return;
    if (selected.length + participationFiles.length > 5) {
      setState(() => error = '一次最多添加5份附件');
      return;
    }
    for (final file in selected) {
      try {
        file.validate();
      } catch (e) {
        setState(() => error = _error(e));
        return;
      }
    }
    for (final file in selected) {
      if (!mounted) return;
      final upload = _FollowupUpload(file);
      setState(() => participationFiles.add(upload));
      await uploadParticipationFile(upload);
    }
  }

  Future<void> uploadParticipationFile(_FollowupUpload file) async {
    if (busy || file.sending) return;
    final token = CancelToken();
    setState(() {
      file.sending = true;
      file.error = null;
      file.token = token;
    });
    try {
      final saved = await ref
          .read(repositoryProvider)
          .uploadAttachment(file.file, cancelToken: token);
      if (mounted && !token.isCancelled && participationFiles.contains(file)) {
        setState(() => file.saved = saved);
      }
    } catch (e) {
      if (mounted && !token.isCancelled) setState(() => file.error = _error(e));
    } finally {
      if (mounted) setState(() => file.sending = false);
    }
  }

  @override
  Widget build(BuildContext context) => PopScope(
    canPop: !busy,
    child: CrmFrame(
      title: _actions[widget.action] ?? '登记线下业务',
      subtitle: '',
      back: () {
        if (!busy) Navigator.of(context).pop();
      },
      dock: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (error != null && MediaQuery.viewInsetsOf(context).bottom == 0)
            _DeliveryError(error!),
          CrmButton(
            busy
                ? '正在提交'
                : refreshRequired
                ? '返回详情并刷新'
                : widget.action == null
                ? '登记'
                : '提交审核',
            busy
                ? null
                : refreshRequired
                ? () => Navigator.of(context).pop()
                : save,
            primary: true,
          ),
        ],
      ),
      body: Form(
        key: form,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (editFields) ...[
              if (creating && widget.scope.managesDelivery) ...[
                CrmButton(
                  activity == null ? '选择活动' : '更换活动',
                  busy ? null : pickActivity,
                ),
                if (activity case final row?) ...[
                  crmFields([
                    ('活动', crmValue(row, 'title')),
                    ('类型', _kinds[row['kind']] ?? '线下业务'),
                    ('日期', crmValue(row, 'businessDate')),
                  ]),
                  TextButton(
                    onPressed: busy
                        ? null
                        : () => setState(() => activity = null),
                    child: const Text('不关联活动'),
                  ),
                ],
              ],
              if (linked) ...[
                crmFields([('活动', title.text), ('日期', date.text)]),
              ] else if (!creating || activity == null) ...[
                if (creating)
                  DropdownButtonFormField<String>(
                    decoration: const InputDecoration(labelText: '业务类型'),
                    items: [
                      for (final item in _kinds.entries)
                        DropdownMenuItem(
                          value: item.key,
                          child: Text(item.value),
                        ),
                    ],
                    onChanged: busy
                        ? null
                        : (value) => setState(() => kind = value),
                    initialValue: kind,
                  ),
                input(title, '业务标题', 120),
                CrmButton(
                  date.text.isEmpty ? '选择业务日期' : '业务日期：${date.text}',
                  busy ? null : pickDate,
                ),
              ],
              crmGap,
              CrmButton(
                owner == null ? '选择业务负责人' : '负责人：${owner!['name']}',
                busy ? null : () => pick(responsible: true),
              ),
              crmGap,
              CrmButton(
                '选择参与员工${people.isEmpty ? '' : '（${people.length}）'}',
                busy ? null : () => pick(responsible: false),
              ),
              for (final person in people)
                ListTile(
                  title: Text(crmValue(person, 'name')),
                  trailing: IconButton(
                    tooltip: '移除${crmValue(person, 'name')}',
                    onPressed: busy
                        ? null
                        : () => setState(() => people.remove(person)),
                    icon: const Icon(Icons.close),
                  ),
                ),
              crmGap,
              TextFormField(
                controller: location,
                enabled: !busy,
                maxLength: 500,
                decoration: const InputDecoration(labelText: '地点（选填）'),
              ),
              TextFormField(
                controller: outcome,
                enabled: !busy,
                maxLength: 4000,
                maxLines: 4,
                decoration: const InputDecoration(labelText: '实际结果／说明（选填）'),
              ),
              if (creating) ...[
                CrmButton(
                  '添加参与附件',
                  busy || participationFiles.length >= 5
                      ? null
                      : pickParticipationFiles,
                ),
                for (final file in participationFiles)
                  ListTile(
                    title: Text(safeAttachmentName(file.file.name)),
                    subtitle: Text(
                      file.error ?? (file.saved != null ? '已上传' : '上传中'),
                    ),
                    trailing: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        if (file.error != null)
                          IconButton(
                            tooltip: '重试上传',
                            icon: const Icon(Icons.refresh),
                            onPressed: busy
                                ? null
                                : () => uploadParticipationFile(file),
                          ),
                        IconButton(
                          tooltip: '移除附件',
                          icon: const Icon(Icons.close),
                          onPressed: busy
                              ? null
                              : () {
                                  file.token?.cancel();
                                  setState(
                                    () => participationFiles.remove(file),
                                  );
                                },
                        ),
                      ],
                    ),
                  ),
              ],
            ],
            if (creating && canDebit) ...[
              CheckboxListTile(
                title: const Text('同时登记会员消费'),
                value: useMemberValue,
                onChanged: busy
                    ? null
                    : (value) =>
                          setState(() => useMemberValue = value ?? false),
              ),
              if (useMemberValue) ...[
                TextFormField(
                  controller: debitAmount,
                  enabled: !busy,
                  decoration: const InputDecoration(labelText: '兑现价值（元）'),
                  keyboardType: const TextInputType.numberWithOptions(
                    decimal: true,
                  ),
                  validator: (value) {
                    final amount = value?.trim() ?? '';
                    return RegExp(
                              r'^[0-9]{1,14}(\.[0-9]{1,2})?$',
                            ).hasMatch(amount) &&
                            RegExp('[1-9]').hasMatch(amount)
                        ? null
                        : '请输入正数金额，最多两位小数';
                  },
                ),
                input(debitReason, '扣减原因', 500),
                TextFormField(
                  controller: debitQuantity,
                  enabled: !busy,
                  decoration: const InputDecoration(labelText: '数量'),
                  keyboardType: TextInputType.number,
                  validator: (value) {
                    final number = int.tryParse(value?.trim() ?? '');
                    return number != null && number > 0 && number <= 1000000
                        ? null
                        : '请输入1至1000000的整数';
                  },
                ),
              ],
            ],
            if (widget.action != null) input(reason, '申请理由', 500),
          ],
        ),
      ),
    ),
  );
}

class _ActivityPicker extends StatefulWidget {
  const _ActivityPicker(this.scope);
  final _Scope scope;

  @override
  State<_ActivityPicker> createState() => _ActivityPickerState();
}

class _ActivityPickerState extends State<_ActivityPicker> {
  String search = '', kind = '';

  @override
  Widget build(BuildContext context) => CrmFrame(
    title: '选择活动',
    subtitle: '',
    back: () => Navigator.of(context).pop(),
    body: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _Search('活动名称或编号', (value) => setState(() => search = value)),
        crmGap,
        PremiumDropdownField<String>(
          initialValue: kind,
          sheetTitle: '活动类型',
          decoration: const InputDecoration(labelText: '活动类型'),
          items: [
            const DropdownMenuItem(value: '', child: Text('全部类型')),
            for (final entry in _kinds.entries)
              DropdownMenuItem(value: entry.key, child: Text(entry.value)),
          ],
          onChanged: (value) => setState(() => kind = value ?? ''),
        ),
        crmGap,
        _Paged(
          query: (search, kind),
          load: (cursor) => widget.scope.api.activities(cursor, search, kind),
          empty: '没有匹配的有效活动',
          row: (row) => _tile(
            crmValue(row, 'title'),
            '${_kinds[row['kind']] ?? '线下业务'} · ${crmValue(row, 'businessDate')}',
            () => Navigator.of(context).pop(row),
          ),
        ),
      ],
    ),
  );
}

Record _organizationPerson(CrmRow row) => Record(
  id: crmValue(row, 'id'),
  title: crmValue(row, 'name'),
  fields: {
    ...row,
    'departmentName':
        row['departmentName'] ?? row['department_name'] ?? row['department'],
  },
);

class _EmployeePicker extends StatefulWidget {
  const _EmployeePicker(
    this.scope,
    this.excluded, {
    this.organization = false,
    this.maximum,
    this.initial = const [],
  });
  final _Scope scope;
  final Set<String> excluded;
  final bool organization;
  final int? maximum;
  final List<CrmRow> initial;

  @override
  State<_EmployeePicker> createState() => _EmployeePickerState();
}

class _EmployeePickerState extends State<_EmployeePicker> {
  String search = '';
  final rows = <CrmRow>[];
  final expandedDepartments = <String>{}, expandedTeams = <String>{};
  int? next = 0;
  int generation = 0;
  bool loading = false;
  Object? failure;
  Timer? debounce;
  late final selected = {
    for (final row in widget.initial) crmValue(row, 'id'): row,
  };

  @override
  void initState() {
    super.initState();
    load(reset: true);
  }

  @override
  void dispose() {
    generation++;
    debounce?.cancel();
    super.dispose();
  }

  Future<void> load({bool reset = false}) async {
    if (!reset && (loading || next == null)) return;
    final ticket = reset ? ++generation : generation;
    final cursor = reset ? 0 : next!;
    setState(() {
      loading = true;
      failure = null;
      if (reset) {
        rows.clear();
        next = 0;
        expandedDepartments.clear();
        expandedTeams.clear();
      }
    });
    try {
      final page = widget.organization
          ? await widget.scope.api.people(cursor, search)
          : await widget.scope.api.employees(cursor, search, activeOnly: true);
      if (!mounted || ticket != generation) return;
      setState(() {
        final seen = rows.map((row) => row['id']).toSet();
        for (final row in page.rows) {
          if (row['status'] != 'ACTIVE' || !seen.add(row['id'])) continue;
          rows.add(row);
          if (search.isNotEmpty) {
            final org = PersonOrganization(_organizationPerson(row));
            expandedDepartments.add(org.departmentKey);
            expandedTeams.add(org.branchKey);
          }
        }
        next = page.next != null && page.next! > cursor ? page.next : null;
      });
    } catch (error) {
      if (mounted && ticket == generation) setState(() => failure = error);
    } finally {
      if (mounted && ticket == generation) setState(() => loading = false);
    }
  }

  void searchChanged(String value) {
    debounce?.cancel();
    generation++;
    setState(() {
      search = value;
      rows.clear();
      next = 0;
      failure = null;
      loading = true;
    });
    debounce = Timer(
      const Duration(milliseconds: 180),
      () => load(reset: true),
    );
  }

  void toggle(Set<String> nodes, String id) => setState(() {
    if (!nodes.remove(id)) nodes.add(id);
  });

  @override
  Widget build(BuildContext context) => CrmFrame(
    title: '选择员工',
    subtitle: '',
    back: () => Navigator.of(context).pop(),
    dock: widget.maximum == null
        ? null
        : SizedBox(
            width: double.infinity,
            child: CrmButton(
              '确定（${selected.length}）',
              () => Navigator.of(context).pop(selected.values.toList()),
              primary: true,
            ),
          ),
    body: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _Search('搜索姓名、部门或团队', searchChanged),
        crmGap,
        crmHint('按部门和团队展开选择'),
        OrganizationDirectory(
          people: rows.map(_organizationPerson).toList(),
          expandedDepartments: expandedDepartments,
          expandedTeams: expandedTeams,
          onDepartmentToggle: (id) => toggle(expandedDepartments, id),
          onTeamToggle: (id) => toggle(expandedTeams, id),
          showCounts: next == null,
          personBuilder: (person) {
            final row = person.fields;
            final id = crmValue(row, 'id');
            if (widget.excluded.contains(id)) {
              return ListTile(
                title: Text(crmValue(row, 'name')),
                subtitle: const Text('已选择'),
              );
            }
            final limit = widget.maximum;
            if (limit == null) {
              return _tile(
                crmValue(row, 'name'),
                '在职',
                () => Navigator.of(context).pop(row),
              );
            }
            final checked = selected.containsKey(id);
            return CheckboxListTile(
              value: checked,
              title: Text(crmValue(row, 'name')),
              onChanged: !checked && selected.length >= limit
                  ? null
                  : (value) => setState(() {
                      if (value == true) {
                        selected[id] = row;
                      } else {
                        selected.remove(id);
                      }
                    }),
            );
          },
        ),
        if (loading) const Center(child: CircularProgressIndicator()),
        if (failure != null) ...[
          crmHint('员工读取失败，请重试'),
          CrmButton('重试读取员工', () => load(reset: rows.isEmpty)),
        ],
        if (!loading && failure == null && rows.isEmpty) crmHint('没有匹配的在职员工'),
        if (!loading && failure == null && next != null)
          CrmButton('加载更多员工', () => load()),
      ],
    ),
  );
}
