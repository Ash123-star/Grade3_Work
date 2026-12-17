import 'package:pandora_mobile/shared/assets/generated_assets.dart'
    show SunshineMascot;
import 'package:pandora_mobile/shared/paper/paper.dart';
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
        actorId: session.id,
        founder: session.role == UserRole.founder,
        administrator: session.administrator,
      ),
    );
  }
}

class MyOfflineActivitiesPage extends ConsumerStatefulWidget {
  const MyOfflineActivitiesPage({super.key});

  @override
  ConsumerState<MyOfflineActivitiesPage> createState() =>
      _LegacyActivityState();
}

class _LegacyActivityState extends ConsumerState<MyOfflineActivitiesPage> {
  late final int initialEpoch = ref.read(sessionEpochProvider);
  @override
  Widget build(BuildContext context) {
    final session = ref.watch(sessionProvider);
    final epoch = ref.watch(sessionEpochProvider);
    if (epoch != initialEpoch) return const _AccessDenied();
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
        actorId: session.id,
        founder: session.role == UserRole.founder,
        administrator: session.administrator,
      ),
      {'id': session.id, 'name': session.name, 'status': 'ACTIVE'},
      backLabel: '返回我的',
      onBack: () => context.canPop() ? context.pop() : context.go('/me'),
    );
  }
}

class _Scope {
  const _Scope(
    this.api,
    this.epoch, {
    this.actorId = '',
    this.founder = false,
    this.administrator = false,
  });
  final LiveCrmApi api;
  final int epoch;
  final String actorId;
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
    this.group,
    this.revision = 0,
    this.query,
  });
  final Future<CrmPage> Function(int cursor) load;
  final Widget Function(CrmRow row) row;
  final String empty;
  final Widget? emptyWidget;
  final Widget Function(List<Widget>)? group;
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
      if (!snapshot.hasData) {
        return const PaperFeedback(PaperState.loading, '正在加载…');
      }
      final data = snapshot.requireData;
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (data.rows.isEmpty) widget.emptyWidget ?? crmHint(widget.empty),
          if (widget.group != null && data.rows.isNotEmpty)
            widget.group!(data.rows.map(widget.row).toList())
          else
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
  const _Search(this.label, this.onChanged, {this.live = false});
  final bool live;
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
    onChanged: widget.live ? widget.onChanged : null,
    decoration: PaperInput(
      labelText: widget.label,
      counterText: '',
      suffixIcon: IconButton(
        tooltip: '搜索',
        onPressed: submit,
        icon: const Icon(Icons.search),
      ),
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
  String ownerLabel = '';
  final pageKey = GlobalKey<_PagedState>();
  Future<void> filter() async {
    var owner = ownerLabel;
    final values = {...filters};
    final selected = await crmSheet<Map<String, String>>(context, (context) {
      final fields = [
        ..._profileFields.where(
          (f) => {'source', 'lifecycleStage'}.contains(f.key),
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
                _CrmChoices(
                  field,
                  values[field.key] ?? '',
                  (v) => update(() => values[field.key] = v),
                  empty: '全部',
                ),
                crmGap,
              ],
              if (widget.scope.founder) ...[
                CrmButton(
                  values.containsKey('ownerId') ? '负责人：$owner' : '选择跟进负责人',
                  () async {
                    final person = await widget.scope.open<CrmRow>(
                      context,
                      _EmployeePicker(
                        widget.scope,
                        const {},
                        organization: true,
                      ),
                    );
                    if (context.mounted && person != null) {
                      update(() {
                        owner = crmValue(person, 'name');
                        values['ownerId'] = crmValue(person, 'id');
                      });
                    }
                  },
                ),
                if (values.containsKey('ownerId'))
                  CrmButton(
                    '清除负责人',
                    () => update(() => values.remove('ownerId')),
                    plain: true,
                  ),
                crmGap,
              ],
              crmSmall('未跟进天数'),
              Wrap(
                spacing: 6,
                children: [
                  for (final days in ['', '7', '15', '30', '60'])
                    PaperChip(
                      days.isEmpty ? '全部' : '$days天',
                      (values['silentDays'] ?? '') == days,
                      () => update(() => values['silentDays'] = days),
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
      ownerLabel = owner;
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

  final quick = <int>{};
  void toggle(int i) => setState(() {
    if (!quick.remove(i)) {
      if (i < 2) quick.remove(1 - i);
      quick.add(i);
    }
  });
  int queryEpoch = 0;
  (int, int)? counts;
  Future<CrmPage> directory(int cursor) async {
    final ticket = ++queryEpoch;
    final scope = widget.scope,
        flags = {...quick},
        args = {...filters},
        q = search,
        kind = ['', 'INDIVIDUAL', 'ENTERPRISE'][type];
    Map<String, CrmRow> plans;
    bool plansUnavailable = false;
    try {
      plans = await scope.api.myPlans();
    } on ApiFailure catch (e) {
      if (flags.any((i) => i == 0 || i == 1) ||
          e.kind == FailureKind.unauthorized ||
          e.kind == FailureKind.forbidden) {
        rethrow;
      }
      plans = {};
      plansUnavailable = true;
    }
    final today = _businessDay(DateTime.now());
    if (mounted && ticket == queryEpoch) {
      final updated = plansUnavailable
          ? null
          : (
              plans.values
                  .where((p) => _businessDay(p['nextFollowUpAt']) == today)
                  .length,
              plans.values.where((p) => p['overdue'] == true).length,
            );
      if (counts != updated) {
        setState(() => counts = updated);
      }
    }
    // Quick filters only inspect fields granted by the server. Keep the server
    // cursor and skip empty slices, never mistake page one for the full list.
    while (mounted && ticket == queryEpoch) {
      final part = await scope.api.customersFiltered(cursor, q, kind, args);
      final rows = <CrmRow>[];
      for (final raw in part.rows) {
        final plan = plans[crmValue(raw, 'id')],
            next = DateTime.tryParse('${plan?['nextFollowUpAt']}');
        final due = next == null ? '' : _businessDay(next),
            late = plan?['overdue'] == true;
        if (flags.contains(0) && due != today ||
            flags.contains(1) && !late ||
            flags.contains(2) && raw['member'] != true ||
            flags.contains(3) &&
                scope.founder &&
                raw['createdBy'] != scope.actorId) {
          continue;
        }
        if (flags.contains(3) && !scope.founder) {
          // A plan is not an assignment. Read the server capability only when
          // the directory projection omits the current list of owners.
          final owners = raw['ownerIds'];
          if (owners is List) {
            if (!owners.contains(scope.actorId)) continue;
          } else {
            if (!mounted || ticket != queryEpoch) break;
            final detail = await scope.api.customer(crmValue(raw, 'id'));
            if (detail['canAppendProgress'] != true) continue;
          }
        }
        rows.add({
          ...raw,
          if (next != null)
            'dueLabel': late
                ? '已逾期'
                : due == today
                ? '今日跟进'
                : '${due.substring(5)} 跟进',
          'late': late,
          if (plansUnavailable) 'plansUnavailable': true,
        });
      }
      if (rows.isNotEmpty || part.next == null) {
        return (rows: rows, next: part.next);
      }
      cursor = part.next!;
    }
    return (rows: <CrmRow>[], next: null);
  }

  Future<void> sortBy() async {
    final result = await paperSheet<String>(
      context,
      '排序方式',
      (c) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final (key, label) in [
            ('updatedAt', '最近更新'),
            ('lastFollowUpAt', '最近跟进'),
          ])
            PaperButton(
              label,
              () => Navigator.pop(c, key),
              action: (filters['sort'] ?? 'updatedAt') == key
                  ? PaperAction.primary
                  : PaperAction.secondary,
            ),
        ],
      ),
    );
    if (mounted && result != null) {
      setState(() {
        if (result == 'updatedAt') {
          filters.remove('sort');
        } else {
          filters['sort'] = result;
        }
      });
    }
  }

  int type = 0;
  String search = '';
  int revision = 0;

  Future<void> openCustomer(CrmRow row) => widget.scope.open<void>(
    context,
    _Customer(widget.scope, crmValue(row, 'id'), () {
      if (mounted) setState(() => revision++);
    }),
  );

  final createDraft = <String, dynamic>{};
  Future<void> addCustomer() async {
    final row = await widget.scope.open<CrmRow>(
      context,
      _ProfileForm(widget.scope, draft: createDraft, onTransfer: openTransfer),
    );
    if (!mounted || row == null) return;
    setState(() => revision++);
    await openCustomer(row);
  }

  Future<void> openTransfer() async {
    if (quick.isNotEmpty && !widget.scope.founder) {
      paperNotice(context, '导出不支持快捷筛选，请先取消快捷筛选。');
      return;
    }
    await widget.scope.open<bool>(
      context,
      _TransferPage(
        widget.scope,
        search,
        ['', 'INDIVIDUAL', 'ENTERPRISE'][type],
        filters,
        allowExport: quick.isEmpty,
      ),
    );
    if (mounted) setState(() => revision++);
  }

  @override
  Widget build(BuildContext context) {
    final scope = widget.scope;
    final hasActiveSearchOrFilter =
        search.isNotEmpty ||
        quick.isNotEmpty ||
        filters.isNotEmpty ||
        type != 0;
    return CrmFrame(
      title: '客户目录',
      subtitle: '',
      trailing: const SunshineMascot(size: 48),
      backLabel: '返回公司',
      back: () => context.canPop() ? context.pop() : context.go('/view'),
      onRefresh: () async {
        await pageKey.currentState?.refresh();
      },
      dock: _DirectoryDock(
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
            search: search,
            onSearchChanged: (s) => setState(() => search = s),
            filterCount: filters.length,
            onFilter: filter,
          ),
          ...[
            Row(
              children: [
                Expanded(
                  child: PaperTabs(
                    const ['全部', '个人', '企业'],
                    type,
                    (i) => setState(() => type = i),
                  ),
                ),
                PaperTap(
                  onTap: sortBy,
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      crmText(
                        filters['sort'] == 'lastFollowUpAt' ? '最近跟进' : '最近更新',
                        12,
                        color: CrmTone.muted,
                      ),
                      const Icon(Icons.expand_more, size: 17),
                    ],
                  ),
                ),
              ],
            ),
            PaperRail([
              for (final (i, label) in [
                '今日跟进',
                '已逾期',
                if (scope.founder) '会员',
                if (scope.founder) '我创建的' else '我负责的',
              ].indexed)
                PaperFilter(
                  multiple: true,
                  label: Wrap(
                    spacing: 4,
                    children: [
                      Text(label),
                      if (counts != null && i < 2)
                        Text('${i == 0 ? counts!.$1 : counts!.$2}'),
                    ],
                  ),
                  selected: quick.contains(!scope.founder && i == 2 ? 3 : i),
                  onSelected: (_) => toggle(!scope.founder && i == 2 ? 3 : i),
                ),
            ]),
            if (filters.isNotEmpty) ...[
              const SizedBox(height: 8),
              _DirectoryActiveFilters(
                filters: filters,
                ownerLabel: ownerLabel,
                onRemove: (key) => setState(() {
                  filters = Map.of(filters)..remove(key);
                }),
                onClearAll: () => setState(() {
                  filters = {};
                  quick.clear();
                }),
              ),
            ],
          ],
          const SizedBox(height: 10),
          _Paged(
            key: pageKey,
            query: (type, search, jsonEncode(filters), quick.join(',')),
            group: (children) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (pageKey
                        .currentState
                        ?.visibleRows
                        ?.firstOrNull?['plansUnavailable'] ==
                    true)
                  crmHint('跟进计划未加载，下拉可重试。'),
                Padding(
                  padding: const EdgeInsets.only(bottom: 10),
                  child: Row(
                    children: [
                      Expanded(
                        child: crmSmall(
                          '${scope.founder ? '可见' : '已授权'} · 本页 ${children.length} 位客户',
                        ),
                      ),
                      crmSmall('更新 / 跟进'),
                    ],
                  ),
                ),
                PaperCard(
                  padding: const EdgeInsets.symmetric(horizontal: 12),
                  child: Column(
                    children: [
                      for (final (i, child) in children.indexed) ...[
                        if (i > 0)
                          const Divider(color: PaperTokens.edge, height: 1),
                        child,
                      ],
                    ],
                  ),
                ),
              ],
            ),
            revision: revision,
            load: directory,
            empty: scope.founder ? '暂无匹配客户' : '暂无已分享的客户资料，可联系创始人分享',
            emptyWidget: _DirectoryEmpty(
              founder: scope.founder,
              hasCriteria: hasActiveSearchOrFilter,
              onClear: () => setState(() {
                search = '';
                filters = {};
                quick.clear();
                type = 0;
              }),
            ),
            row: (row) => _DirectoryCustomerCard(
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
    required this.search,
    required this.onSearchChanged,
    required this.filterCount,
    required this.onFilter,
  });
  final int filterCount;
  final String search;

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
    if (oldWidget.search != widget.search) {
      debounce?.cancel();
    }
    super.didUpdateWidget(oldWidget);
    if ((oldWidget.search != widget.search &&
        controller.text.trim() != widget.search)) {
      controller.value = TextEditingValue(
        text: widget.search,
        selection: TextSelection.collapsed(offset: widget.search.length),
      );
    }
  }

  @override
  void dispose() {
    debounce?.cancel();
    controller.dispose();
    super.dispose();
  }

  void submit() {
    FocusScope.of(context).unfocus();
    widget.onSearchChanged(controller.text.trim());
  }

  void clear() {
    debounce?.cancel();
    setState(controller.clear);
    FocusScope.of(context).unfocus();
    widget.onSearchChanged('');
  }

  Timer? debounce;
  @override
  Widget build(BuildContext context) => Row(
    children: [
      Expanded(
        child: PaperField(
          '',
          controller,
          hint: '搜索客户名称',
          search: true,
          onSubmitted: (_) => submit(),
          onChanged: (v) {
            setState(() {});
            debounce?.cancel();
            debounce = Timer(const Duration(milliseconds: 280), () {
              if (mounted) widget.onSearchChanged(controller.text.trim());
            });
          },
          suffix: controller.text.isEmpty
              ? null
              : PaperTap(
                  onTap: clear,
                  label: '清空搜索',
                  child: const Center(
                    widthFactor: 1,
                    child: PaperIcon(PaperGlyph.close, size: 18),
                  ),
                ),
        ),
      ),
      ...[
        const SizedBox(width: 10),
        PaperButton(
          widget.filterCount == 0 ? '筛选' : '筛选 · ${widget.filterCount}',
          widget.onFilter,
          action: PaperAction.secondary,
          height: 48,
          size: 14,
        ),
      ],
    ],
  );
}

class _DirectoryActiveFilters extends StatelessWidget {
  const _DirectoryActiveFilters({
    required this.ownerLabel,
    required this.filters,
    required this.onRemove,
    required this.onClearAll,
  });
  final Map<String, String> filters;
  final String ownerLabel;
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
      'source' => '来源: ${choices[key]?[value] ?? value}',
      'lifecycleStage' => '阶段: ${choices[key]?[value] ?? value}',
      'tag' => '标签: #$value',
      'status' => '状态: ${choices[key]?[value] ?? value}',
      'sort' => '排序: ${choices[key]?[value] ?? value}',
      'silentDays' => '未跟进 ≥ $value天',
      'ownerId' => '负责人: $ownerLabel',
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
        Semantics(
          label: '移除筛选',
          child: PaperChip(
            _labelFor(entry.key, entry.value),
            true,
            () => onRemove(entry.key),
          ),
        ),
      CrmButton('清除筛选', onClearAll, plain: true, height: 36, size: 12.5),
    ],
  );
}

class _DirectoryCustomerCard extends StatelessWidget {
  const _DirectoryCustomerCard({required this.row, required this.onTap});
  final CrmRow row;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final name = _shown(row, 'name', '已分享客户资料'),
        org = row['kind'] == 'ENTERPRISE',
        partial = !row.containsKey('kind'),
        industry = crmValue(row, 'industry'),
        due = crmValue(row, 'dueLabel');
    final stamp = DateTime.tryParse('${row['updatedAt']}');
    final day = stamp == null ? '' : _businessDay(stamp);
    final personal = [
      for (final k in ['employer', 'jobTitle'])
        if (crmValue(row, k).isNotEmpty) crmValue(row, k),
    ];
    final subtitle = partial
        ? '仅显示已分享的内容'
        : org
        ? '企业客户${industry.isEmpty ? '' : ' · $industry'}'
        : personal.isNotEmpty
        ? personal.join(' · ')
        : [
            '个人客户',
            if (crmValue(row, 'ownerName').isNotEmpty)
              crmValue(row, 'ownerName'),
          ].join(' · ');
    return PaperItem(
      name,
      subtitle,
      onTap,
      leading: PaperAvatar(
        name,
        organization: org,
        tint: org
            ? PaperTokens.mint
            : PaperTokens.tints[crmValue(row, 'id').hashCode % 5],
      ),
      badge: row['member'] == true
          ? const PaperBadge('会员')
          : partial
          ? const PaperBadge('部分授权')
          : null,
      trailing: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          if (stamp != null)
            crmText(
              day == _businessDay(DateTime.now()) ? '今天' : day.substring(5),
              12,
              color: CrmTone.muted,
            ),
          if (due.isNotEmpty && row['status'] != 'ARCHIVED')
            crmText(
              due,
              12,
              color: row['late'] == true ? CrmTone.red : CrmTone.green,
            )
          else if (row['status'] == 'ARCHIVED')
            crmSmall('已归档')
          else
            const PaperIcon(PaperGlyph.arrow, size: 16),
        ],
      ),
    );
  }
}

class _DirectoryEmpty extends StatelessWidget {
  const _DirectoryEmpty({
    required this.founder,
    required this.hasCriteria,
    required this.onClear,
  });
  final bool founder, hasCriteria;
  final VoidCallback onClear;

  @override
  Widget build(BuildContext context) {
    final String title;
    final String message;
    String? dockGuide;
    if (hasCriteria) {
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
                '清除筛选',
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
  Widget build(BuildContext context) => Row(
    spacing: 8,
    children: [
      Expanded(
        child: PaperButton(
          founder ? '待审核' : '申请进度',
          () => context.push('/me/reviews'),
          action: PaperAction.secondary,
          size: 14,
        ),
      ),
      Expanded(
        flex: 2,
        child: PaperButton(founder ? '新增客户' : '申请访问客户', onPrimary),
      ),
      if (!founder)
        PaperTap(
          label: '导出可见客户',
          onTap: onTransfer,
          child: const Center(
            widthFactor: 1,
            child: Icon(Icons.import_export_rounded, size: 22),
          ),
        ),
    ],
  );
}

class _Records extends StatefulWidget {
  const _Records(
    this.scope,
    this.identity, {
    this.backLabel = '返回',
    this.onBack,
  });
  final _Scope scope;
  final CrmRow identity;
  final String backLabel;
  final VoidCallback? onBack;

  @override
  State<_Records> createState() => _RecordsState();
}

class _RecordsState extends State<_Records> {
  bool pending = false;
  var pageKey = GlobalKey<_PagedState>();

  Future<void> open(String id) async {
    await widget.scope.open<void>(context, _Detail(widget.scope, id));
    if (mounted) pageKey.currentState?.reload();
  }

  @override
  Widget build(BuildContext context) {
    final body = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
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
                              '${crmValue(row, 'customerName')} · '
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
    return CrmFrame(
      title: crmValue(widget.identity, 'name'),
      subtitle: '负责与参与的线下业务',
      backLabel: widget.backLabel,
      back: widget.onBack ?? () => Navigator.of(context).pop(),
      onRefresh: () async => await pageKey.currentState?.refresh(),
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
      await widget.scope.open<String>(context, _Change(widget.scope, row));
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

class _Change extends StatefulWidget {
  const _Change(this.scope, this.current);
  final _Scope scope;
  final CrmRow current;

  @override
  State<_Change> createState() => _ChangeState();
}

class _ChangeState extends State<_Change> {
  final form = GlobalKey<FormState>();
  final keys = <String, String>{};
  late final title = TextEditingController(
    text: widget.current['title'] as String?,
  );
  late final date = TextEditingController(
    text: widget.current['businessDate'] as String?,
  );
  final reason = TextEditingController();
  late final location = TextEditingController(
    text: widget.current['location'] as String?,
  );
  late final outcome = TextEditingController(
    text: widget.current['outcome'] as String?,
  );
  late CrmRow owner = {
    'id': widget.current['ownerId'],
    'name': widget.current['ownerName'],
  };
  late final people = [...crmRows(widget.current['participantDetails'])];
  bool busy = false;
  String? error;
  bool refreshRequired = false;
  bool get linked => widget.current['activityId'] != null;

  @override
  void dispose() {
    title.dispose();
    date.dispose();
    reason.dispose();
    location.dispose();
    outcome.dispose();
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
          {crmValue(owner, 'id')},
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
    FocusScope.of(context).unfocus();
    if (!form.currentState!.validate()) {
      setState(() => error = '请检查表单中的必填项和日期格式。');
      return;
    }
    if (date.text.isEmpty) {
      setState(() => error = '请选择业务日期。');
      return;
    }
    if (owner['id'] == null) {
      setState(() => error = '请选择业务负责人。');
      return;
    }
    final body = <String, dynamic>{
      'action': 'EDIT',
      'kind': widget.current['kind'],
      'reason': reason.text.trim(),
      'version': widget.current['version'],
      'title': title.text.trim(),
      'businessDate': date.text.trim(),
      'location': location.text.trim(),
      'outcome': outcome.text.trim(),
      'ownerId': owner['id'],
      'participants': people.map((p) => crmValue(p, 'id')).toList()..sort(),
    };
    final key = keys.putIfAbsent(jsonEncode(body), newCalendarCommandKey);
    setState(() {
      busy = true;
      error = null;
    });
    try {
      final result = !widget.scope.managesDelivery
          ? await widget.scope.api.submitCustomerChangeRequest(
              crmValue(widget.current, 'customerId'),
              {
                'changeType': 'PARTICIPATION_UPDATE',
                'deliveryId': widget.current['id'],
                'expectedVersion': widget.current['version'],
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
              crmValue(widget.current, 'id'),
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
          decoration: PaperInput(labelText: label, counterText: ''),
          validator: (value) => (value?.trim().isEmpty ?? true) ? '必填' : null,
        ),
      );

  @override
  Widget build(BuildContext context) => PopScope(
    canPop: !busy,
    child: CrmFrame(
      title: _actions['EDIT']!,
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
            if (linked) ...[
              crmFields([('活动', title.text), ('日期', date.text)]),
            ] else ...[
              input(title, '业务标题', 120),
              CrmButton(
                date.text.isEmpty ? '选择业务日期' : '业务日期：${date.text}',
                busy ? null : pickDate,
              ),
            ],
            crmGap,
            CrmButton(
              owner['id'] == null ? '选择业务负责人' : '负责人：${owner['name']}',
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
              decoration: const PaperInput(labelText: '地点（选填）'),
            ),
            TextFormField(
              controller: outcome,
              enabled: !busy,
              maxLength: 4000,
              maxLines: 4,
              decoration: const PaperInput(labelText: '实际结果／说明（选填）'),
            ),
            input(reason, '申请理由', 500),
          ],
        ),
      ),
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

String _position(CrmRow row) {
  for (final key in ['positionLabel', 'jobTitle']) {
    final label = crmValue(row, key).trim();
    if (label.isNotEmpty) return label;
  }
  const labels = {
    'GENERAL_MANAGER': '总经理',
    'DEPUTY_GENERAL_MANAGER': '副总经理',
    'FOUNDER': '创始人',
    'ADMIN': '管理员',
    'DIRECTOR': '部门负责人',
    'LEADER': '团队负责人',
  };
  return labels[row['businessPosition']] ?? labels[row['role']] ?? '员工';
}

List<CrmRow> _staffMatches(
  List<CrmRow> all,
  String search,
  Set<String> departments,
  Set<String> teams,
) {
  final query = search.trim().toLowerCase();
  if (query.isEmpty) return all;
  return all.where((row) {
    final org = PersonOrganization(_organizationPerson(row));
    if (![
      row['name'],
      _position(row),
      org.department,
      org.team,
    ].whereType<String>().any((v) => v.toLowerCase().contains(query))) {
      return false;
    }
    departments.add(org.departmentKey);
    teams.add(org.branchKey);
    return true;
  }).toList();
}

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
  List<CrmRow> rows = [], all = [];
  final expandedDepartments = <String>{}, expandedTeams = <String>{};
  bool loading = false;
  Object? failure;
  Timer? debounce;
  late final selected = {
    for (final row in widget.initial) crmValue(row, 'id'): row,
  };

  @override
  void initState() {
    super.initState();
    load();
  }

  @override
  void dispose() {
    debounce?.cancel();
    super.dispose();
  }

  Future<void> load() async {
    setState(() {
      loading = true;
      failure = null;
    });
    try {
      final staff = widget.organization
          ? await widget.scope.api.allPeople()
          : await widget.scope.api.allEmployees();
      if (!mounted) return;
      all = staff.where((r) => r['status'] == 'ACTIVE').toList();
      rows = _staffMatches(all, search, expandedDepartments, expandedTeams);
    } catch (e) {
      failure = e;
    } finally {
      if (mounted) setState(() => loading = false);
    }
  }

  void searchChanged(String value) {
    debounce?.cancel();
    search = value;
    debounce = Timer(
      const Duration(milliseconds: 150),
      () => setState(() {
        rows = _staffMatches(all, search, expandedDepartments, expandedTeams);
      }),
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
        _Search('搜索姓名、职务、部门或团队', searchChanged, live: true),
        crmGap,
        OrganizationDirectory(
          people: rows.map(_organizationPerson).toList(),
          expandedDepartments: expandedDepartments,
          expandedTeams: expandedTeams,
          onDepartmentToggle: (id) => toggle(expandedDepartments, id),
          onTeamToggle: (id) => toggle(expandedTeams, id),
          showCounts: true,
          personBuilder: (person) {
            final row = person.fields;
            final id = crmValue(row, 'id');
            if (widget.excluded.contains(id)) {
              return ListTile(
                title: Text(crmValue(row, 'name')),
                subtitle: Text('${_position(row)} · 已选择'),
              );
            }
            final limit = widget.maximum;
            if (limit == null) {
              return _tile(
                crmValue(row, 'name'),
                _position(row),
                () => Navigator.of(context).pop(row),
              );
            }
            final checked = selected.containsKey(id);
            return PaperFilter(
              multiple: true,
              selected: checked,
              label: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(crmValue(row, 'name')),
                  Text(
                    _position(row),
                    style: PaperTokens.text(12, false, PaperTokens.muted),
                  ),
                ],
              ),
              onSelected: !checked && selected.length >= limit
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
          CrmButton('重试读取员工', load),
        ],
        if (!loading && failure == null && rows.isEmpty) crmHint('没有匹配的员工'),
      ],
    ),
  );
}
