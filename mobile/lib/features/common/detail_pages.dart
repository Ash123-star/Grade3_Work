import 'package:pandora_mobile/shared/paper/paper.dart';
import 'package:pandora_mobile/shared/widgets/diary_task_links.dart';
import 'package:pandora_mobile/shared/assets/curated_assets.dart';
import 'dart:async';
import 'package:pandora_mobile/data/models/task_display.dart';
import 'package:pandora_mobile/data/models/record_display.dart';
import 'package:pandora_mobile/data/models/review_display.dart';
import 'package:pandora_mobile/features/crm/crm_live_workspace.dart'
    show followupFileView;
import 'package:pandora_mobile/shared/widgets/public_comments.dart';
import 'package:flutter/material.dart';
import 'package:pandora_mobile/theme/sunshine_palette.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:pandora_mobile/shared/widgets/cute_components.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/core/config.dart';
import 'package:pandora_mobile/core/errors/api_failure.dart';
import 'package:pandora_mobile/shared/widgets/paper_layout.dart';
import 'package:pandora_mobile/theme/app_theme.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/models/log_edit_window.dart';
import 'package:pandora_mobile/data/models/notification_display.dart';
import 'package:pandora_mobile/shared/widgets.dart';
import 'package:pandora_mobile/shared/pickers/premium_pickers.dart';
import 'catalog.dart';
import 'form_page.dart';
import 'package:pandora_mobile/features/logs/diary_composer_sheet.dart';
import 'package:pandora_mobile/shared/widgets/notification_preview.dart';

String _reviewMetadata(Record record) => [
  '${record.fields['reviewState'] ?? '审核状态未提供'}',
  '申请人 ${displayPersonName(record.fields['applicantName'])}',
  prettyDate(record.fields['createdAt']),
].join(' · ');

class _CustomerReviewerCard extends StatelessWidget {
  const _CustomerReviewerCard({required this.fields, required this.pending});

  final Map<String, dynamic> fields;
  final bool pending;

  @override
  Widget build(BuildContext context) {
    final info = fields['customerReviewer'];
    final reviewer = info is Map ? info : const <String, Object?>{};
    final name = reviewer['name'] ?? fields['reviewerName'];
    final prior = reviewer['previous_name'];
    final role = switch (reviewer['role']) {
      'CREATOR' => '客户创建人',
      'SUCCESSOR' => '接任创始人',
      'FALLBACK' => '备用创始人',
      _ => null,
    };
    final detail = [?role, if (pending) '等待审核'].join(' · ');
    return PaperSurface(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            name == null
                ? pending
                      ? reviewUnassignedText('CUSTOMER_TEAM')
                      : '未记录审核人'
                : displayPersonName(name),
            style: Theme.of(context).textTheme.titleMedium,
          ),
          if (pending && name == null)
            const Text(
              '申请已保留，符合条件的创始人恢复后将自动分派。',
              style: TextStyle(color: CuteTokens.muted, fontSize: 12),
            )
          else if (detail.isNotEmpty)
            Text(
              detail,
              style: const TextStyle(color: CuteTokens.muted, fontSize: 12),
            ),
          if (name != null && prior is String && prior.trim().isNotEmpty) ...[
            const SizedBox(height: 10),
            PaperSurface(
              color: CuteTokens.yellow,
              padding: const EdgeInsets.all(10),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Text(
                    '审核人已变更',
                    style: TextStyle(fontSize: 12, fontWeight: FontWeight.w700),
                  ),
                  Text(
                    '原审核人${displayPersonName(prior)}，申请已转交${displayPersonName(name)}。',
                    style: const TextStyle(fontSize: 12),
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

class _ReviewListRow extends StatelessWidget {
  const _ReviewListRow({required this.record, required this.onTap});

  final Record record;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => SizedBox(
    width: double.infinity,
    child: PaperSurface(
      onTap: onTap,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            record.title,
            maxLines: 2,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700),
          ),
          const SizedBox(height: 6),
          Text(
            _reviewMetadata(record),
            style: const TextStyle(color: CuteTokens.muted, fontSize: 12),
          ),
        ],
      ),
    ),
  );
}

class ListPage extends ConsumerStatefulWidget {
  const ListPage(this.resource, {super.key});
  final String resource;
  @override
  ConsumerState<ListPage> createState() => _ListPageState();
}

class _ListPageState extends ConsumerState<ListPage> {
  String search = '', filter = '全部', group = '全部标签', deadline = '全部期限';
  String? owner, ownerName;
  int inbox = 0;
  String auditActor = '';
  DateTime? auditDate;
  String? readingMessage;
  bool readingAll = false;
  Object? messageError;
  bool get messageBusy => readingMessage != null || readingAll;
  String notificationSearch = '';
  Timer? _messageSearchTimer;
  bool _loadingOlder = false;
  (String, String, bool) get _messageQuery =>
      (notificationSearch, filter == '全部' ? '' : filter, inbox == 1);

  void _refreshMessages() {
    unawaited(
      ref
          .read(notificationPageProvider(_messageQuery).notifier)
          .refresh(force: true, interactive: true),
    );
    if (_messageQuery != ('', '', false)) {
      unawaited(
        ref
            .read(notificationPageProvider(('', '', false)).notifier)
            .refresh(force: true),
      );
    }
  }

  Future<void> _loadOlder(PageResult _) async {
    if (_loadingOlder) return;
    setState(() => _loadingOlder = true);
    try {
      await ref
          .read(notificationPageProvider(_messageQuery).notifier)
          .loadMore();
    } finally {
      if (mounted) setState(() => _loadingOlder = false);
    }
  }

  @override
  void dispose() {
    _messageSearchTimer?.cancel();
    super.dispose();
  }

  @override
  void initState() {
    super.initState();
    ref.listenManual<Session>(sessionProvider, (before, after) {
      if (before?.id != after.id ||
          before?.token != after.token ||
          !after.canReadBusiness) {
        setState(() {
          readingMessage = null;
          readingAll = false;
          messageError = null;
          owner = null;
          ownerName = null;
        });
      }
    });
  }

  bool sameSession(Session captured) {
    if (!mounted) return false;
    final current = ref.read(sessionProvider);
    return current.id == captured.id &&
        current.token == captured.token &&
        current.canReadBusiness;
  }

  Future<void> readMessage(Record? message) async {
    if (messageBusy) return;
    final session = ref.read(sessionProvider);
    if (!session.canReadBusiness) return;
    final isFollowupReminder =
        message?.fields['notificationType'] == followupDueNotificationType;
    final repository = ref.read(repositoryProvider);
    setState(() {
      readingMessage = message?.id;
      readingAll = message == null;
      messageError = null;
    });
    try {
      try {
        await repository.execute(
          'notifications',
          message == null
              ? const Command('read-all', {})
              : Command('read', {'id': message.id}),
        );
      } catch (error) {
        if (message == null ||
            isFollowupReminder ||
            error is ApiFailure &&
                [
                  FailureKind.forbidden,
                  FailureKind.unauthorized,
                ].contains(error.kind)) {
          rethrow;
        }
        if (!mounted || !sameSession(session)) return;
        setState(() => messageError = error);
        notice(context, '未能标记已读，正在打开关联详情', tone: NoticeTone.warning);
      }
      if (!mounted) return;
      if (!sameSession(session)) return;
      _refreshMessages();
      if (message == null || isFollowupReminder) return;
      final target = message.fields['targetResource'];
      final id = message.fields['targetId'];
      if (id is! String ||
          id.trim().isEmpty ||
          ![
            'tasks',
            'logs',
            'reviews',
            'ai-work',
          ].contains(target)) {
        notice(context, '关联内容暂不可用，请返回工作台查看');
        return;
      }
      if (target == 'reviews' &&
          message.fields['notificationType'] == 'REVIEW_UNASSIGNED' &&
          session.role == UserRole.admin) {
        // 管理员无审批权，只负责补齐直属关系；申请详情仅申请人和审核人可读。
        context.push('/form/reporting');
      } else if (target == 'reviews') {
        context.push('/me/reviews/${encode(id)}');
      } else if (target == 'ai-work') {
        context.push('/ai/work/${encode(id)}');
      } else {
        openItem(context, target as String, id);
      }
    } catch (error) {
      if (sameSession(session)) setState(() => messageError = error);
    } finally {
      if (sameSession(session)) {
        setState(() {
          readingMessage = null;
          readingAll = false;
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final resource = widget.resource,
        user = ref.watch(sessionProvider),
        data = resource == 'audit'
            ? ref.watch(auditRecordsProvider)
            : resource == 'notifications'
            ? ref.watch(notificationPageProvider(_messageQuery))
            : ref.watch(recordsProvider(widget.resource));
    final deniedMessage =
        messageError is ApiFailure &&
        [
          FailureKind.forbidden,
          FailureKind.unauthorized,
        ].contains((messageError as ApiFailure).kind);
    Widget selector(
      String value,
      List<String> options,
      ValueChanged<String> onChanged,
    ) => PremiumDropdownField<String>(
      initialValue: value,
      decoration: const PaperInput(),
      isExpanded: false,
      items: options
          .map(
            (v) => DropdownMenuItem(
              value: v,
              child: Text(v, style: const TextStyle(fontSize: 12)),
            ),
          )
          .toList(),
      onChanged: (v) {
        if (v != null) onChanged(v);
      },
    );
    Future<void> open(Record r) async {
      if (resource == 'notifications') {
        await readMessage(r);
      } else if (resource == 'organization') {
        context.push('/me/team/${encode(r.id)}');
      } else if (resource == 'reviews') {
        context.push('/me/reviews/${encode(r.id)}');
      } else {
        openItem(context, resource, r.id);
      }
    }

    return PageFrame(
      title: resourceTitles[resource] ?? '记录',
      feedback: messageError != null && !deniedMessage
          ? ErrorPanel(
              '消息操作未完成：$messageError。请再次选择消息或全部已读重试。',
              key: ValueKey(messageError),
            )
          : null,
      actions: [
        if (resource == 'dashboard/personal')
          IconButton(
            tooltip: '新增重点',
            onPressed: () => openForm(context, 'focus-edit'),
            icon: const Icon(Icons.add),
          ),
        if (resource == 'tasks' && user.manager && user.dispatch)
          IconButton(
            tooltip: '派发任务',
            onPressed: () => openForm(context, 'dispatch'),
            icon: const Icon(Icons.add),
          ),
        if (resource == 'notifications')
          TextButton(
            onPressed: messageBusy || deniedMessage || !data.hasValue
                ? null
                : () => readMessage(null),
            child: Text(readingAll ? '正在标记…' : '全部已读'),
          ),
      ],
      child: PageBody(
        onRefresh: resource == 'reviews'
            ? () async {
                await ref
                    .refresh(recordsProvider(resource).future)
                    .then<void>((_) {}, onError: (Object _) {});
              }
            : null,
        children: [
          if (resource == 'organization')
            const Padding(
              padding: EdgeInsets.only(bottom: 16),
              child: Text(
                '组织成员 · 仅显示授权管理范围',
                style: TextStyle(color: CuteTokens.muted),
              ),
            ),
          TextField(
            decoration: PaperInput(
              hintText: resource == 'organization' ? '搜索姓名、部门或团队' : '搜索标题或内容',
              prefixIcon: const Icon(Icons.search),
            ),
            onChanged: (v) {
              if (resource != 'notifications') {
                setState(() => search = v);
                return;
              }
              _messageSearchTimer?.cancel();
              _messageSearchTimer = Timer(
                const Duration(milliseconds: 400),
                () {
                  if (mounted) {
                    setState(() {
                      notificationSearch = v.trim();
                    });
                  }
                },
              );
            },
          ),
          const SizedBox(height: 12),
          if (resource == 'reviews')
            PillTabs(
              labels: const ['待处理', '我发起', '全部'],
              selected: inbox,
              onChanged: (v) => setState(() => inbox = v),
            ),
          if (resource == 'notifications')
            PillTabs(
              labels: const ['全部', '未读'],
              selected: inbox,
              onChanged: (v) => setState(() {
                inbox = v;
              }),
            ),
          if (resource == 'tasks') ...[
            Wrap(
              spacing: 12,
              runSpacing: 4,
              children: [
                selector(
                  group,
                  {
                    '全部标签',
                    group,
                    ...data.valueOrNull?.items.map(
                          (r) => taskTagLabel(r.fields),
                        ) ??
                        <String>[],
                  }.toList(),
                  (v) => setState(() => group = v),
                ),
                selector(deadline, const [
                  '全部期限',
                  '未来7天',
                  '已过期限',
                ], (v) => setState(() => deadline = v)),
                if (user.manager)
                  TextButton.icon(
                    onPressed: () async {
                      final p = await showTuantuanBottomSheet<Record>(
                        context: context,
                        isScrollControlled: true,
                        builder: (_) => const PersonPicker(),
                      );
                      if (p != null && mounted) {
                        setState(() {
                          owner = p.id;
                          ownerName = p.title;
                        });
                      }
                    },
                    icon: const Icon(Icons.person_outline, size: 18),
                    label: Text(owner == null ? '参与人' : '参与人 $ownerName'),
                  ),
                if (owner != null)
                  TextButton(
                    onPressed: () => setState(() {
                      owner = null;
                      ownerName = null;
                    }),
                    child: const Text('清除人员'),
                  ),
              ],
            ),
          ],
          if (['notifications', 'reviews', 'audit'].contains(resource))
            SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              child: Row(
                children: [
                  for (final value
                      in resource == 'notifications'
                          ? ['全部', '任务', '审批', '评论', '待阅提醒', '截止提醒', '审核结果']
                          : resource == 'reviews'
                          ? ['全部', '待审', '已通过', '已驳回']
                          : ['全部', '日志', '任务', '组织'])
                    Padding(
                      padding: const EdgeInsets.only(right: 8),
                      child: TuantuanFilterChip(
                        label: Text(value),
                        selected: filter == value,
                        onSelected: (_) => setState(() {
                          filter = value;
                        }),
                      ),
                    ),
                ],
              ),
            ),
          const SizedBox(height: 12),
          if (resource == 'audit') ...[
            TextField(
              decoration: const PaperInput(
                labelText: '操作者标识',
                hintText: '按服务返回的操作者匹配',
              ),
              onChanged: (v) => setState(() => auditActor = v.trim()),
            ),
            Wrap(
              children: [
                TextButton.icon(
                  icon: const Icon(Icons.event),
                  label: Text(
                    auditDate == null
                        ? '发生日期'
                        : auditDate!.toIso8601String().split('T').first,
                  ),
                  onPressed: () async {
                    final day = await showPremiumDatePicker(
                      context,
                      initial: auditDate ?? DateTime.now(),
                      firstDate: DateTime(2020),
                      lastDate: DateTime(2100),
                    );
                    if (day != null && mounted) setState(() => auditDate = day);
                  },
                ),
                if (auditDate != null)
                  TextButton(
                    onPressed: () => setState(() => auditDate = null),
                    child: const Text('全部日期'),
                  ),
              ],
            ),
          ],
          if (deniedMessage) ...[
            RecordFailure(messageError!),
            TextButton(
              onPressed: () {
                setState(() => messageError = null);
                _refreshMessages();
              },
              child: const Text('重新检查消息权限'),
            ),
          ] else
            data.when(
              skipLoadingOnRefresh: resource == 'notifications',
              skipLoadingOnReload: false,
              skipError:
                  resource == 'notifications' &&
                  !(data.error is ApiFailure &&
                      [
                        FailureKind.unauthorized,
                        FailureKind.forbidden,
                      ].contains((data.error as ApiFailure).kind)),
              loading: () => const LoadingSkeleton(),
              error: (e, _) => RecordFailure(
                e,
                retry: () => resource == 'audit'
                    ? ref.invalidate(auditRecordsProvider)
                    : resource == 'notifications'
                    ? _refreshMessages()
                    : ref.invalidate(recordsProvider(resource)),
              ),
              data: (page) {
                final items = page.items.where((r) {
                  if (!'${r.title}${r.subtitle}${r.fields['body'] ?? ''}'
                      .contains(search)) {
                    return false;
                  }
                  if (resource == 'tasks') {
                    if (owner != null &&
                        !(r.fields['participantIds'] as List? ?? const [])
                            .map((value) => '$value')
                            .contains(owner)) {
                      return false;
                    }
                    if (group != '全部标签' && taskTagLabel(r.fields) != group) {
                      return false;
                    }
                    final due = DateTime.tryParse('${r.fields['deadline']}');
                    if (deadline == '未来7天' &&
                        (due == null ||
                            due.isBefore(DateTime.now()) ||
                            due.isAfter(
                              DateTime.now().add(const Duration(days: 7)),
                            ))) {
                      return false;
                    }
                    if (deadline == '已过期限' &&
                        (due == null || !due.isBefore(DateTime.now()))) {
                      return false;
                    }
                  }
                  if (resource == 'reviews' &&
                      (inbox == 0 &&
                              (r.ownerId == user.id ||
                                  r.fields['reviewState'] != '待审') ||
                          inbox == 1 && r.ownerId != user.id ||
                          filter != '全部' &&
                              r.fields['reviewState'] != filter)) {
                    return false;
                  }
                  if (resource == 'audit' &&
                      filter != '全部' &&
                      r.fields['auditType'] != filter) {
                    return false;
                  }
                  if (resource == 'audit') {
                    if (!'${r.fields['actor_id'] ?? ''}'.contains(auditActor)) {
                      return false;
                    }
                    if (auditDate != null) {
                      final day = businessEventTime(r.fields['created_at']);
                      if (day == null ||
                          day.year != auditDate!.year ||
                          day.month != auditDate!.month ||
                          day.day != auditDate!.day) {
                        return false;
                      }
                    }
                  }
                  return true;
                }).toList();
                if (items.isEmpty) {
                  return const EmptyIllustration(
                    title: '暂无匹配记录',
                    subtitle: '可以调整筛选条件',
                  );
                }
                String? last;
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    for (final r in items) ...[
                      if (resource == 'notifications') ...[
                        if (last != _notificationGroup(r))
                          Padding(
                            padding: const EdgeInsets.only(top: 12, bottom: 8),
                            child: Text(
                              last = _notificationGroup(r),
                              style: const TextStyle(
                                color: CuteTokens.muted,
                                fontWeight: FontWeight.w700,
                              ),
                            ),
                          ),
                      ],
                      if (resource == 'tasks')
                        _taskCard(context, r, () => open(r))
                      else if (resource == 'reviews')
                        Padding(
                          padding: const EdgeInsets.only(bottom: 8),
                          child: _ReviewListRow(
                            record: r,
                            onTap: () => open(r),
                          ),
                        )
                      else
                        InkWell(
                          onTap:
                              resource == 'notifications' &&
                                  (messageBusy ||
                                      (r.fields['notificationType'] ==
                                              followupDueNotificationType &&
                                          r.fields['read'] == true))
                              ? null
                              : () => open(r),
                          child: Padding(
                            padding: const EdgeInsets.symmetric(vertical: 14),
                            child: Row(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                if (resource == 'organization') ...[
                                  CircleAvatar(
                                    backgroundColor: CuteTokens.blue,
                                    child: Text(
                                      r.title.isEmpty
                                          ? '人'
                                          : r.title.substring(0, 1),
                                    ),
                                  ),
                                  const SizedBox(width: 12),
                                ],
                                if (resource == 'notifications') ...[
                                  SizedBox(
                                    width: 40,
                                    height: 40,
                                    child: Stack(
                                      children: [
                                        const TuantuanIconTile(
                                          icon: 'notification',
                                          size: 36,
                                        ),
                                        if (r.fields['read'] != true)
                                          Positioned(
                                            right: 0,
                                            top: 0,
                                            child: Container(
                                              width: 7,
                                              height: 7,
                                              decoration: const BoxDecoration(
                                                color: SunshinePalette.error,
                                                shape: BoxShape.circle,
                                              ),
                                            ),
                                          ),
                                      ],
                                    ),
                                  ),
                                  const SizedBox(width: 12),
                                ],
                                Expanded(
                                  child: Column(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: [
                                      Text(
                                        r.title,
                                        maxLines: 2,
                                        overflow: TextOverflow.ellipsis,
                                        style: const TextStyle(
                                          fontSize: 16,
                                          fontWeight: FontWeight.w700,
                                        ),
                                      ),
                                      const SizedBox(height: 6),
                                      if (resource == 'notifications')
                                        NotificationPreview(r)
                                      else
                                        Text(
                                          r.subtitle,
                                          style: const TextStyle(
                                            color: CuteTokens.muted,
                                            fontSize: 12,
                                          ),
                                        ),
                                      if (resource == 'notifications')
                                        Padding(
                                          padding: const EdgeInsets.only(
                                            top: 6,
                                          ),
                                          child: Text(
                                            '${r.fields['read'] == true ? '已读' : '未读'} · ${prettyDate(r.fields['createdAt'])}',
                                            style: const TextStyle(
                                              color: CuteTokens.muted,
                                              fontSize: 12,
                                            ),
                                          ),
                                        ),
                                      if (resource == 'audit')
                                        Text(
                                          '${prettyDate(r.fields['createdAt'])} · 操作者 ${displayPersonName(r.fields['actor_name'])}',
                                          style: Theme.of(
                                            context,
                                          ).textTheme.bodySmall,
                                        ),
                                    ],
                                  ),
                                ),
                                const SizedBox(width: 8),
                                if (resource == 'notifications' &&
                                    readingMessage == r.id)
                                  const SizedBox(
                                    width: 18,
                                    height: 18,
                                    child: SunnyLoadingIndicator(size: 18),
                                  )
                                else if (r.fields['notificationType'] !=
                                    followupDueNotificationType)
                                  const Icon(Icons.chevron_right, size: 18),
                              ],
                            ),
                          ),
                        ),
                      if (!['tasks', 'reviews'].contains(resource))
                        const Divider(height: 1),
                    ],
                  ],
                );
              },
            ),
          const DemoLabel(),
          if (resource == 'notifications' && data.hasValue) ...[
            if (data.isLoading) const LinearProgressIndicator(minHeight: 2),
            if (data.hasError)
              RecordFailure(data.error!, retry: _refreshMessages),
            if (data.requireValue.nextCursor != null)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 12),
                child: OutlinedButton(
                  onPressed: _loadingOlder || data.isLoading
                      ? null
                      : () => _loadOlder(data.requireValue),
                  child: Text(_loadingOlder ? '正在加载…' : '加载更多消息'),
                ),
              ),
          ],
        ],
      ),
    );
  }

  Widget _taskCard(BuildContext context, Record record, VoidCallback onTap) {
    final f = record.fields;
    final participantNames = taskParticipantNames(f);
    final tagName = taskTagLabel(f);
    final tagCategory = '${f['tagCategory'] ?? ''}';
    final tagColor = _recordColor(f['tagColor'] ?? f['tag_color']);
    return PaperSurface(
      onTap: onTap,
      color: SunshinePalette.surface,
      padding: const EdgeInsets.all(14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const TuantuanIconTile(
                icon: 'task',
                color: SunnyPalette.orange,
                size: 40,
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  record.title,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontFamily: AppTypography.displayFamily,
                    fontSize: 17,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
              const Icon(
                Icons.chevron_right_rounded,
                color: SunnyPalette.muted,
              ),
            ],
          ),
          const SizedBox(height: 12),
          Wrap(
            spacing: 6,
            runSpacing: 6,
            children: [
              TuantuanStatusPill(
                '${f['status'] ?? '待接收'}',
                color: SunnyPalette.mint,
                icon: Icons.flag_outlined,
              ),
              TuantuanStatusPill(
                '${tagCategory.isEmpty ? '' : '$tagCategory · '}$tagName',
                color: tagColor,
                icon: Icons.sell_outlined,
              ),
            ],
          ),
          const SizedBox(height: 12),
          _taskSummaryLine(
            Icons.schedule_outlined,
            '截止 ${prettyDate(f['deadline'])}',
          ),
          const SizedBox(height: 6),
          _taskSummaryLine(
            Icons.group_outlined,
            participantNames.isEmpty
                ? '参与人待选择'
                : '参与人 ${participantNames.take(3).join('、')}${participantNames.length > 3 ? ' 等' : ''}',
          ),
        ],
      ),
    );
  }

  Widget _taskSummaryLine(IconData icon, String text) => Row(
    children: [
      Icon(icon, size: 17, color: CuteTokens.muted),
      const SizedBox(width: 6),
      Expanded(
        child: Text(
          text,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(color: CuteTokens.muted, fontSize: 12),
        ),
      ),
    ],
  );

  Color _recordColor(dynamic value) {
    final text = '$value'.trim();
    if (text.isEmpty || text == 'null') return SunnyPalette.blue;
    final parsed = int.tryParse(text.replaceFirst('#', ''), radix: 16);
    return parsed == null
        ? SunnyPalette.blue
        : Color(
            text.replaceFirst('#', '').length <= 6
                ? 0xFF000000 | parsed
                : parsed,
          );
  }

  String _notificationGroup(Record r) {
    final d = businessEventTime(r.fields['createdAt']),
        now = shanghaiWallTime(DateTime.now());
    return d != null &&
            d.year == now.year &&
            d.month == now.month &&
            d.day == now.day
        ? '今天'
        : '更早';
  }
}

String prettyDate(dynamic value) {
  final date = businessEventTime(value);
  return date == null
      ? '未设置'
      : '${date.month}月${date.day}日 ${date.hour.toString().padLeft(2, '0')}:${date.minute.toString().padLeft(2, '0')}';
}

class DetailPage extends ConsumerStatefulWidget {
  const DetailPage(
    this.resource,
    this.id, {
    super.key,
    this.ownerId,
    this.customerId,
    this.readOnly = false,
  });
  final String resource, id;
  final String? ownerId;
  final String? customerId;
  final bool readOnly;
  @override
  ConsumerState<DetailPage> createState() => _DetailPageState();
}

class _DetailPageState extends ConsumerState<DetailPage> {
  Timer? logDeadlineTimer;
  DateTime? scheduledLogDeadline;
  void scheduleLogDeadline(Record item) {
    final deadline = LogEditWindow(item).until;
    if (deadline == scheduledLogDeadline) return;
    scheduledLogDeadline = deadline;
    logDeadlineTimer?.cancel();
    if (deadline != null && deadline.isAfter(DateTime.now())) {
      logDeadlineTimer = Timer(deadline.difference(DateTime.now()), () {
        if (mounted) setState(() {});
      });
    }
  }

  bool busy = false;
  String? error;
  late final Session initialLogIdentity = ref.read(sessionProvider);
  Timer? windowTimer;
  @override
  void initState() {
    super.initState();
    windowTimer = Timer.periodic(const Duration(seconds: 1), (_) {
      if (mounted && widget.resource.startsWith('logs')) setState(() {});
    });
  }

  @override
  void dispose() {
    logDeadlineTimer?.cancel();
    windowTimer?.cancel();
    super.dispose();
  }

  ApiFailure? logAccessError;
  Future<void> action(Record item, String action, {String? reason}) async {
    if (action == 'archive') {
      final yes = await showDialog<bool>(
        context: context,
        builder: (c) => TuantuanDialog(
          title: const Text('确认归档？'),
          content: const Text('归档后将结束本次工作安排。'),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(c, false),
              child: const Text('取消'),
            ),
            SunnyPrimaryButton(
              onPressed: () => Navigator.pop(c, true),
              child: const Text('归档'),
            ),
          ],
        ),
      );
      if (yes != true || !mounted) return;
    }
    setState(() {
      busy = true;
      error = null;
    });
    try {
      await ref
          .read(repositoryProvider)
          .execute(
            widget.resource,
            Command(
              action,
              {
                'id': item.id,
                'reason': ?reason,
                if (widget.resource == 'dashboard/personal') ...{
                  ...item.fields,
                  'title': item.title,
                  '内容': item.fields['内容'] ?? item.fields['text'] ?? '',
                  '排序位置': item.fields['排序位置'] ?? item.fields['position'] ?? 0,
                },
              },
              version: widget.resource == 'reviews'
                  ? (item.fields['baseVersion'] as num?)?.toInt() ??
                        item.version
                  : item.version,
              idempotencyKey: '${item.id}:${item.version}:$action',
            ),
          );
      refreshBusiness(ref);
      if (mounted) {
        notice(context, AppConfig.mock ? '已保存' : '操作已提交', success: true);
        if (action == 'archive' && widget.resource == 'dashboard/personal') {
          context.pop();
        }
      }
    } catch (e) {
      if (mounted) setState(() => error = '$e');
    }
    if (mounted) setState(() => busy = false);
  }

  Future<void> reject(Record item) async {
    final form = GlobalKey<FormState>();
    var value = '';
    final reason = await showDialog<String>(
      context: context,
      builder: (dialogContext) => TuantuanDialog(
        title: const Text('驳回申请'),
        content: Form(
          key: form,
          child: TextFormField(
            decoration: const PaperInput(labelText: '驳回原因'),
            maxLength: 500,
            maxLines: 3,
            onChanged: (text) => value = text.trim(),
            validator: (_) => value.isEmpty ? '请填写驳回原因' : null,
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext),
            child: const Text('取消'),
          ),
          SunnyPrimaryButton(
            onPressed: () {
              if (form.currentState?.validate() ?? false) {
                Navigator.pop(dialogContext, value);
              }
            },
            child: const Text('确认驳回'),
          ),
        ],
      ),
    );
    if (mounted && reason != null) await action(item, 'reject', reason: reason);
  }

  /// 个人置顶只影响本人任务列表；详情读取的是任务本身，切换后刷新列表与详情。
  Future<void> togglePin(Record item, bool pinned) async {
    setState(() {
      busy = true;
      error = null;
    });
    try {
      await ref
          .read(repositoryProvider)
          .execute(
            'tasks/pin',
            Command(pinned ? 'unpin' : 'pin', {'id': item.id}),
          );
      ref.invalidate(recordsProvider('tasks'));
      ref.invalidate(itemProvider(('tasks', item.id)));
      if (mounted) notice(context, pinned ? '已取消置顶' : '已置顶', success: true);
    } catch (e) {
      if (mounted) setState(() => error = '$e');
    }
    if (mounted) setState(() => busy = false);
  }

  /// 创始人互审申请人从其他在职创始人中更换审核人；失败保留原审核人并显示错误。
  Future<void> selectReviewer(Record item) async {
    final picked = await showModalBottomSheet<String>(
      context: context,
      showDragHandle: true,
      useSafeArea: true,
      builder: (_) => _ReviewerPickerSheet(reviewId: item.id),
    );
    if (picked == null || picked == item.fields['reviewerId'] || !mounted) {
      return;
    }
    setState(() {
      busy = true;
      error = null;
    });
    try {
      await ref
          .read(repositoryProvider)
          .execute(
            'reviews',
            Command(
              'select-reviewer',
              {
                'id': item.id,
                'reviewerId': picked,
                'expectedVersion':
                    (item.fields['baseVersion'] as num?)?.toInt() ??
                    item.version,
              },
              version:
                  (item.fields['baseVersion'] as num?)?.toInt() ?? item.version,
            ),
          );
      refreshBusiness(ref);
      if (mounted) notice(context, '已更换审核人', success: true);
    } catch (e) {
      if (mounted) setState(() => error = '$e');
    }
    if (mounted) setState(() => busy = false);
  }

  void edit(Record item, String kind) {
    if (kind == 'log-revise' || kind == 'log-edit') {
      final date =
          DateTime.tryParse('${item.fields['businessDate']}') ?? DateTime.now();
      ref.read(logDateProvider.notifier).state = date;
      unawaited(
        showDiaryComposer(
          context,
          ref,
          date: date,
          recordId: item.id,
          version: item.version,
        ).then((saved) {
          if (saved == true) refreshBusiness(ref);
        }),
      );
      return;
    }
    openForm(
      context,
      kind,
      id: kind == 'note'
          ? '${widget.resource}:${item.id}:${ref.read(sessionProvider).id}'
          : item.id,
      version: item.version,
    );
  }

  Widget button(String label, VoidCallback callback) => SunnyPrimaryButton(
    loading: busy,
    onPressed: busy ? null : callback,
    child: Text(label),
  );
  Widget section(String title, dynamic value) => Padding(
    padding: const EdgeInsets.only(top: 14),
    child: PaperSurface(
      color: SunshinePalette.surface,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            title,
            style: const TextStyle(fontSize: 16, fontWeight: FontWeight.w700),
          ),
          const SizedBox(height: 10),
          Text(
            _value(value),
            style: const TextStyle(fontSize: 14, height: 1.9),
          ),
        ],
      ),
    ),
  );
  String _value(dynamic value) {
    if (widget.resource == 'tasks' && value is Map) {
      return _value(value['text'] ?? value['content'] ?? value['description']);
    }
    if (value == null || '$value'.isEmpty) return '暂无内容';
    if (value is Map) {
      return value.entries.map((e) => '${e.key}：${_value(e.value)}').join('\n');
    }
    if (value is List) return value.map(_value).join('、');
    return '$value';
  }

  Widget timeline(List events) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      if (events.isEmpty)
        const Padding(
          padding: EdgeInsets.symmetric(vertical: 16),
          child: Text('暂无流转记录', style: TextStyle(color: CuteTokens.muted)),
        ),
      for (final (i, event) in events.indexed)
        IntrinsicHeight(
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              SizedBox(
                width: 24,
                child: Column(
                  children: [
                    const SizedBox(height: 6),
                    Container(
                      width: 10,
                      height: 10,
                      decoration: BoxDecoration(
                        color: i == events.length - 1
                            ? SunshinePalette.accentInk
                            : CuteTokens.line,
                        shape: BoxShape.circle,
                      ),
                    ),
                    if (i < events.length - 1)
                      Expanded(
                        child: Container(width: 1, color: CuteTokens.line),
                      ),
                  ],
                ),
              ),
              Expanded(
                child: Padding(
                  padding: const EdgeInsets.only(left: 8, bottom: 20),
                  child: Text(
                    _value(event),
                    style: const TextStyle(fontSize: 14, height: 1.6),
                  ),
                ),
              ),
            ],
          ),
        ),
    ],
  );
  @override
  Widget build(BuildContext context) {
    final key = (widget.resource, widget.id), user = ref.watch(sessionProvider);
    if (widget.resource.startsWith('logs') &&
        (user.id != initialLogIdentity.id ||
            user.token != initialLogIdentity.token ||
            !user.canReadBusiness)) {
      return PageFrame(
        title: '日志阅读',
        child: PageBody(
          children: [
            RecordFailure(
              error ??
                  const ApiFailure(
                    FailureKind.forbidden,
                    '阅读访问已停止，请返回后重新确认账号与权限',
                  ),
            ),
          ],
        ),
      );
    }
    final provider = widget.customerId != null
        ? scopedItemProvider(('customer-tasks', widget.id, widget.customerId!))
        : widget.ownerId == null
        ? itemProvider(key)
        : scopedItemProvider((widget.resource, widget.id, widget.ownerId!));
    return ref
        .watch(provider)
        .when(
          loading: () => PageFrame(
            title: '${resourceTitles[widget.resource] ?? '记录'}详情',
            child: const LoadingSkeleton(),
          ),
          error: (e, _) => PageFrame(
            title: '${resourceTitles[widget.resource] ?? '记录'}详情',
            child: PageBody(
              children: [
                RecordFailure(e, retry: () => ref.invalidate(provider)),
              ],
            ),
          ),
          data: (item) {
            final f = item.fields,
                resource = widget.resource,
                status = '${item.fields['status'] ?? ''}';
            final changeType = f['after'] is Map ? f['after']['changeType'] : null;
            final customerApplicationTitle = resource == 'reviews'
                ? customerReviewTitle(f['reviewKind'], changeType: changeType)
                : null;
            Widget? bottom;
            final actions = <Widget>[];
            final children = <Widget>[];
            if (resource == 'tasks') {
              final readOnly = widget.readOnly || f['readOnly'] == true;
              final participantIds = (f['participantIds'] as List? ?? const [])
                  .map((value) => '$value')
                  .toSet();
              final participantNames = taskParticipantNames(f);
              final canActOnTask =
                  !readOnly &&
                  (participantIds.contains(user.id) || item.ownerId == user.id);
              final dispatcher =
                  !readOnly &&
                  user.manager &&
                  (f['dispatcherId'] == user.id || user.administrator);
              if (canActOnTask && status == '待接收') {
                bottom = button('接收任务', () => action(item, 'receive'));
              }
              if (canActOnTask && ['进行中', '需补充'].contains(status)) {
                bottom = button('提交成果反馈', () => edit(item, 'feedback'));
              }
              if (dispatcher && status == '待验收') {
                bottom = button('查看成果并验收', () => edit(item, 'acceptance'));
              }
              if (dispatcher && status == '已验收') {
                bottom = button('归档任务', () => action(item, 'archive'));
              }
              final pinned = f['pinned'] == true;
              if (!readOnly) {
                actions.add(
                  IconButton(
                    key: const ValueKey('task-detail-pin'),
                    tooltip: pinned ? '取消置顶' : '置顶',
                    onPressed: busy ? null : () => togglePin(item, pinned),
                    icon: Icon(
                      pinned ? Icons.push_pin : Icons.push_pin_outlined,
                    ),
                  ),
                );
              }
              children.addAll([
                Wrap(
                  spacing: 12,
                  runSpacing: 8,
                  children: [
                    TuantuanStatusPill(
                      status == '需补充' ? status : taskCompletionLabel(f),
                      color: SunnyPalette.mint,
                      icon: Icons.flag_outlined,
                    ),
                    TuantuanStatusPill(
                      taskTagLabel(f),
                      color: _recordColor(f['tagColor'] ?? f['tag_color']),
                      icon: Icons.sell_outlined,
                    ),
                  ],
                ),
                const SizedBox(height: 16),
                Text(
                  item.title,
                  style: const TextStyle(
                    fontFamily: AppTypography.displayFamily,
                    fontSize: 26,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                section('任务说明', f['任务内容'] ?? f['content'] ?? f['body']),
                const SizedBox(height: 14),
                PaperSurface(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      const Text(
                        '任务信息',
                        style: TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      const SizedBox(height: 16),
                      _attribute(
                        '开始时间',
                        prettyDate(f['startAt'] ?? f['start_at']),
                      ),
                      const SizedBox(height: 14),
                      _attribute('截止时间', prettyDate(f['deadline'])),
                      const SizedBox(height: 14),
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          const SizedBox(
                            width: 74,
                            child: Text(
                              '参与人',
                              style: TextStyle(
                                fontSize: 13,
                                color: SunshinePalette.muted,
                              ),
                            ),
                          ),
                          Expanded(
                            child: Wrap(
                              spacing: 5,
                              runSpacing: 5,
                              children: [
                                if (participantNames.isEmpty)
                                  const Text('尚未返回参与人'),
                                for (final name in participantNames)
                                  AppLabelBadge(
                                    name,
                                    color: const Color(0xFFF5EDDA),
                                    compact: true,
                                  ),
                              ],
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 14),
                      _attribute('审核状态', switch (f['reviewState'] ??
                          f['approvalStatus']) {
                        null || '无需审核' => '无需审核',
                        'PENDING' || '待审' => '待审',
                        'APPROVED' || '已通过' => '已通过',
                        'REJECTED' || '已驳回' => '已驳回',
                        'SUPERSEDED' || '已失效' => '已失效',
                        _ => '审核状态未确认',
                      }),
                    ],
                  ),
                ),
                if ((f['attachments'] as List? ?? []).isNotEmpty) ...[
                  const SectionHeader('任务附件'),
                  for (final id
                      in (f['attachments'] as List).whereType<String>())
                    PaperSurface(
                      color: CuteTokens.blue,
                      child: ListTile(
                        contentPadding: EdgeInsets.zero,
                        leading: const Icon(Icons.insert_drive_file_outlined),
                        title: const Text('任务附件'),
                        subtitle: const Text('查看并保存文件'),
                        trailing: const Icon(Icons.download_outlined),
                        onTap: () => context.push('/attachments/${encode(id)}'),
                      ),
                    ),
                ],
                if ((f['attachments'] as List? ?? []).isEmpty &&
                    '${f['附件'] ?? ''}'.isNotEmpty)
                  Padding(
                    padding: const EdgeInsets.only(top: 20),
                    child: PaperSurface(
                      color: CuteTokens.blue,
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            '附件：${f['附件']}',
                            style: const TextStyle(fontWeight: FontWeight.w700),
                          ),
                          const SizedBox(height: 6),
                          const Text(
                            '附件暂不支持预览',
                            style: TextStyle(
                              color: CuteTokens.muted,
                              fontSize: 12,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                if (['待验收', '需补充', '已验收', '已归档'].contains(status))
                  section('成果反馈', f['成果说明']),
                if (f['验收意见'] != null) section('验收意见', f['验收意见']),
                const SectionHeader('流转记录'),
                timeline(f['events'] as List? ?? []),
                if (!readOnly) PublicComments(resource: 'tasks', record: item),
              ]);
            } else if (resource == 'reviews') {
              final self = item.ownerId == user.id;
              final pending = f['reviewState'] == '待审';
              final access = f['reviewKind'] == 'CUSTOMER_ACCESS';
              final followup = f['reviewKind'] == 'CUSTOMER_FOLLOWUP';
              final customerReview = f['approvalMode'] == 'CUSTOMER_TEAM';
              final customerName = f['before'] is Map
                  ? f['before']['customerVisibleName']
                  : null;
              final unassigned =
                  f['reviewerConfigured'] == false || f['reviewerId'] == null;
              final creating =
                  f['reviewKind'] == 'TASK_CREATE' ||
                  f['baseVersion'] == 0 ||
                  changeType == 'ENTRY_CREATE';
              final assigned = f['reviewerId'] == user.id;
              if (!self && pending && assigned) {
                bottom = button(
                  f['approval_mode'] == 'TASK_RECIPIENT' ? '接受这项任务' : '通过申请',
                  () => action(item, 'approve'),
                );
              }
              children.addAll([
                PaperSurface(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        customerApplicationTitle ?? item.title,
                        style: const TextStyle(
                          fontFamily: AppTypography.displayFamily,
                          fontSize: 21,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      if (customerName is String &&
                          customerName.trim().isNotEmpty &&
                          customerName != '客户 #${f['targetId']}') ...[
                        const SizedBox(height: 8),
                        Text(customerName),
                      ],
                      const SizedBox(height: 8),
                      Text(
                        _reviewMetadata(item),
                        style: const TextStyle(
                          fontSize: 12,
                          color: CuteTokens.muted,
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 20),
                PaperSurface(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      const Text(
                        '申请原因',
                        style: TextStyle(fontWeight: FontWeight.w700),
                      ),
                      const SizedBox(height: 8),
                      Text(_value(f['reason'])),
                    ],
                  ),
                ),
                SectionHeader(
                  access
                      ? '查看权限'
                      : followup
                      ? '客户跟进'
                      : creating
                      ? '创建内容'
                      : '修改内容',
                ),
                if (!access && !followup && !creating) ...[
                  PaperSurface(
                    outlined: true,
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          '申请前内容',
                          style: const TextStyle(
                            fontWeight: FontWeight.w700,
                            color: CuteTokens.muted,
                          ),
                        ),
                        const SizedBox(height: 12),
                        Text(
                          reviewSnapshotText(
                            f['before'],
                            f['displayReferences'],
                          ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 16),
                ],
                PaperSurface(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        access
                            ? '申请范围和期限'
                            : followup
                            ? '跟进详情'
                            : creating
                            ? '申请创建的内容'
                            : '申请修改后的内容',
                        style: const TextStyle(fontWeight: FontWeight.w700),
                      ),
                      const SizedBox(height: 12),
                      Text(
                        access
                            ? customerAccessRequestText(f['after'])
                            : reviewSnapshotText(
                                f['after'],
                                f['displayReferences'],
                              ),
                        style: const TextStyle(height: 1.7),
                      ),
                      if (followup && pending)
                        for (final file
                            in (f['after']?['attachments'] as List? ?? [])
                                .whereType<Map<String, dynamic>>())
                          followupFileView(
                            file,
                            onUnavailable: () => ref.invalidate(provider),
                          ),
                      const SizedBox(height: 12),
                      Text(
                        switch (f['reviewState']) {
                          '待审' =>
                            f['approval_mode'] == 'TASK_RECIPIENT'
                                ? '等待接收人确认，任务尚未生效'
                                : access
                                ? '审核通过后可查看所申请的字段'
                                : creating
                                ? '审核通过后创建记录'
                                : '审核通过后生效，审核前保留原内容',
                          '已通过' => '申请已通过，以上为本次申请获批时的内容',
                          '已驳回' => '申请已驳回，以上内容未生效',
                          '已失效' =>
                            f['approvalMode'] == 'FOUNDER_PEER'
                                ? '旧创始人互审申请已作废，请重新提交；以上内容未生效'
                                : '申请已失效，以上内容不再等待审核',
                          _ => '以上为提交申请时记录的内容',
                        },
                        style: const TextStyle(
                          color: CuteTokens.muted,
                          fontSize: 12,
                        ),
                      ),
                    ],
                  ),
                ),
                SectionHeader(reviewModeTitle(f['approvalMode'])),
                if (customerReview)
                  _CustomerReviewerCard(fields: f, pending: pending)
                else if (pending)
                  Text(
                    unassigned
                        ? reviewUnassignedText(f['approvalMode'])
                        : '审核人 ${displayPersonName(f['reviewerName'])}',
                    style: const TextStyle(color: CuteTokens.muted),
                  )
                else if (f['reviewerId'] != null)
                  Text(
                    '审核人 ${displayPersonName(f['reviewerName'])}',
                    style: const TextStyle(color: CuteTokens.muted),
                  ),
                if (followup && self && pending)
                  TextButton(
                    onPressed: busy
                        ? null
                        : () => action(item, 'withdraw-followup'),
                    child: const Text('撤回跟进申请'),
                  ),
                if (self &&
                    pending &&
                    f['reviewerSelectable'] == true &&
                    f['approvalMode'] != 'FOUNDER_PEER')
                  Align(
                    alignment: Alignment.centerLeft,
                    child: TextButton.icon(
                      onPressed: busy ? null : () => selectReviewer(item),
                      icon: const Icon(Icons.swap_horiz),
                      label: const Text('更换审核人'),
                    ),
                  ),
                if (f['decisionSource'] == 'FOUNDER_EXEMPT')
                  const Text(
                    '创始人权限内操作已按免审规则自动批准，无需其他创始人审核',
                    style: TextStyle(color: CuteTokens.muted),
                  ),
                for (final event in (f['reviewEvents'] as List? ?? []))
                  Padding(
                    padding: const EdgeInsets.only(bottom: 8),
                    child: Text(_value(event)),
                  ),
                const SizedBox(height: 20),
                Text(
                  self ? '这是你发起的申请，不能审核自己的修改' : '申请人不能审核自己的申请',
                  style: const TextStyle(color: CuteTokens.muted, fontSize: 12),
                ),
                if (self &&
                    f['reviewState'] == '已驳回' &&
                    f['targetId'] != null &&
                    ['logs', 'dashboard/company'].contains(f['targetResource']))
                  TextButton(
                    onPressed: () => openForm(
                      context,
                      f['targetResource'] == 'logs' ? 'log-revise' : 'publish',
                      id: '${f['targetId']}',
                    ),
                    child: const Text('修改后重新提交'),
                  ),
              ]);
            } else if (resource.startsWith('logs')) {
              scheduleLogDeadline(item);
              final window = LogEditWindow(item);
              if (item.ownerId == user.id) {
                final canEdit = window.canEditAt(DateTime.now());
                bottom = !window.submitted
                    ? SunnyPrimaryButton(
                        onPressed: busy || !canEdit
                            ? null
                            : () => action(item, 'submit'),
                        child: const Text('提交日志'),
                      )
                    : SunnyPrimaryButton(
                        onPressed: busy || !canEdit
                            ? null
                            : () => edit(item, 'log-revise'),
                        child: Text(canEdit ? '编辑日志' : '已满24小时 · 日志已锁定'),
                      );
                if (!window.submitted) {
                  actions.add(
                    TextButton(
                      onPressed: canEdit ? () => edit(item, 'log-edit') : null,
                      child: const Text('编辑草稿'),
                    ),
                  );
                }
              }
              children.addAll([
                Text(
                  item.title,
                  style: const TextStyle(
                    fontFamily: AppTypography.displayFamily,
                    fontSize: 24,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const SizedBox(height: 8),
                Text(
                  '${f['businessDate'] ?? ''} · 作者 ${displayPersonName(f['authorName'])} · ${f['status'] ?? (isSubmittedDiary(item) ? '已提交' : '提交状态未确认')}',
                  style: const TextStyle(color: CuteTokens.muted, fontSize: 12),
                ),
                if (f['editableUntil'] != null)
                  Text('可编辑至 ${prettyDate(f['editableUntil'])}'),
                if (isSubmittedDiary(item) &&
                    businessEventTime(f['submittedAt']) != null)
                  Padding(
                    padding: const EdgeInsets.only(top: 8),
                    child: Text(
                      '提交于 ${prettyDate(f['submittedAt'])}',
                      style: Theme.of(context).textTheme.bodySmall,
                    ),
                  ),
                const SizedBox(height: 20),
                PaperSurface(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        '今日工作',
                        style: const TextStyle(
                          fontSize: 17,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      const SizedBox(height: 10),
                      Text(
                        _value(f['今日工作']),
                        style: const TextStyle(fontSize: 15, height: 1.8),
                      ),
                      const SizedBox(height: 16),
                      const Text(
                        '关联任务',
                        style: TextStyle(fontWeight: FontWeight.w700),
                      ),
                      const SizedBox(height: 8),
                      DiaryTaskLinksReader(f['taskIds'] ?? f['关联任务']),
                    ],
                  ),
                ),
                if (isSubmittedDiary(item))
                  PublicComments(resource: 'logs', record: item),
              ]);
            } else if (resource == 'organization') {
              children.addAll([
                PaperSurface(
                  color: CuteTokens.blue,
                  child: Text(
                    '正在查看：${item.title} · 只读面板',
                    style: const TextStyle(fontWeight: FontWeight.w700),
                  ),
                ),
                section('个人介绍', f['个人介绍'] ?? f['body']),
                const Text('不展示私人备注或未提交草稿'),
                MemberRecords(
                  ownerId: item.id,
                  resource: 'dashboard/personal',
                  title: '个人重点',
                ),
                MemberRecords(
                  ownerId: item.id,
                  resource: 'logs/subordinates',
                  title: '已提交日志',
                ),
                TextButton(
                  onPressed: () => context.go('/me'),
                  child: const Text('返回本人面板'),
                ),
              ]);
            } else if (resource == 'audit') {
              children.addAll([
                Text(
                  item.title,
                  style: Theme.of(context).textTheme.headlineSmall,
                ),
                section('事件类型', f['type']),
                section('操作者', displayPersonName(f['actor_name'])),
                section('发生时间', f['created_at']),
                section('修改对象', f['object_id']),
                section('变更理由', f['reason']),
                section('修改前', f['before']),
                section('修改后', f['after']),
                if (f['trace_id'] != null) section('追踪信息', f['trace_id']),
                const Text('只读审计记录，不提供修改入口。'),
              ]);
            } else if (resource == 'ai-maps') {
              final sourcePaths = (f['sources'] as List? ?? [])
                  .map((e) => '$e')
                  .where(
                    (e) => RegExp(r'^/item/(tasks|logs)/[^/]+$').hasMatch(e),
                  )
                  .toList();
              children.addAll([
                Text(
                  item.title,
                  style: const TextStyle(
                    fontFamily: AppTypography.displayFamily,
                    fontSize: 24,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                section('建议草稿', f['body']),
                section(
                  '依据与不确定性',
                  f['uncertainty'] ?? '当前记录不足以确认实际影响，请核对来源与责任人。',
                ),
                Text('生成时间：${prettyDate(f['createdAt'])}'),
                const SectionHeader('参考来源'),
                for (final path in sourcePaths)
                  ListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text(path.contains('/logs/') ? '工作日志' : '工作任务'),
                    trailing: const Icon(Icons.chevron_right),
                    onTap: () => context.push(path),
                  ),
                if (sourcePaths.isEmpty) const Text('来源缺失，不能确认创建任务'),
                const SizedBox(height: 16),
                const Text(
                  '建议需人工核实，不会自动派发任务。',
                  style: TextStyle(color: CuteTokens.muted),
                ),
              ]);
              if (sourcePaths.isNotEmpty && user.manager && user.dispatch) {
                bottom = button(
                  '编辑并确认任务草稿',
                  () => context.push('/form/ai-draft?source=${item.id}'),
                );
              }
            } else {
              children.addAll([
                Text(
                  item.title,
                  style: const TextStyle(
                    fontFamily: AppTypography.displayFamily,
                    fontSize: 24,
                    fontWeight: FontWeight.w700,
                  ),
                ),
                const SizedBox(height: 8),
                Text(
                  item.subtitle,
                  style: const TextStyle(color: CuteTokens.muted),
                ),
                section('内容', f['内容'] ?? f['body']),
              ]);
              if (resource == 'dashboard/company') {
                actions.add(
                  PopupMenuButton<String>(
                    tooltip: '更多操作',
                    onSelected: (v) => edit(item, v),
                    itemBuilder: (_) => [
                      const PopupMenuItem(value: 'note', child: Text('我的私人备注')),
                      if (user.manager)
                        const PopupMenuItem(
                          value: 'publish',
                          child: Text('申请修改展示项'),
                        ),
                    ],
                  ),
                );
              }
              if (resource == 'dashboard/personal' && item.ownerId == user.id) {
                bottom = button('编辑与排序', () => edit(item, 'focus-edit'));
                actions.add(
                  PopupMenuButton<String>(
                    tooltip: '更多操作',
                    onSelected: (v) =>
                        v == 'archive' ? action(item, v) : edit(item, v),
                    itemBuilder: (_) => const [
                      if (AppConfig.mock)
                        PopupMenuItem(value: 'note', child: Text('我的私人备注')),
                      PopupMenuItem(value: 'archive', child: Text('归档重点')),
                    ],
                  ),
                );
              }
            }
            if (resource == 'dashboard/company' ||
                resource == 'dashboard/personal' && item.ownerId == user.id) {
              children.add(
                OwnPrivateNote(resource: resource, recordId: item.id),
              );
            }
            children.add(const DemoLabel());
            final review = resource == 'reviews' && bottom != null;
            return PageFrame(
              title: resource == 'tasks'
                  ? '任务详情'
                  : resource == 'reviews'
                  ? (customerApplicationTitle == null ? '修订审批' : '申请详情')
                  : resource.startsWith('logs')
                  ? '工作日志'
                  : '${resourceTitles[resource] ?? '记录'}详情',
              actions: actions,
              feedback: error == null
                  ? null
                  : ErrorPanel(
                      error!,
                      key: ValueKey(error),
                      retry: () {
                        setState(() => error = null);
                        ref.invalidate(provider);
                      },
                    ),
              bottom: bottom == null
                  ? null
                  : Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        BottomActions(
                          primary: bottom,
                          secondary: review
                              ? OutlinedButton(
                                  style: OutlinedButton.styleFrom(
                                    foregroundColor: Theme.of(
                                      context,
                                    ).colorScheme.error,
                                    side: BorderSide(
                                      color: Theme.of(
                                        context,
                                      ).colorScheme.error,
                                    ),
                                  ),
                                  onPressed: busy ? null : () => reject(item),
                                  child: const Text('驳回'),
                                )
                              : null,
                          note: review ? '驳回必须填写原因；冲突需重新读取' : null,
                        ),
                      ],
                    ),
              child: PageBody(children: children),
            );
          },
        );
  }

  Color _recordColor(dynamic value) {
    final text = '$value'.trim();
    if (text.isEmpty || text == 'null') return SunnyPalette.blue;
    final normalized = text.replaceFirst('#', '');
    final parsed = int.tryParse(normalized, radix: 16);
    return parsed == null
        ? SunnyPalette.blue
        : Color(normalized.length <= 6 ? 0xFF000000 | parsed : parsed);
  }

  Widget _attribute(String label, dynamic value) => Row(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      SizedBox(
        width: 84,
        child: Text(
          label,
          style: const TextStyle(color: CuteTokens.muted, fontSize: 13),
        ),
      ),
      Expanded(
        child: Text(
          _value(value),
          style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 16),
        ),
      ),
    ],
  );
}

class OwnPrivateNote extends ConsumerWidget {
  const OwnPrivateNote({
    super.key,
    required this.resource,
    required this.recordId,
  });
  final String resource, recordId;
  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final target = PrivateNoteTarget(
      resource,
      recordId,
      ref.watch(sessionProvider).id,
    );
    final id = target.key;
    if (!AppConfig.mock && !target.supported) {
      return const Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SectionHeader('我的私人备注'),
          Text('此类重点的私人备注尚未接入；公司重点和任务提供独立备注入口。'),
        ],
      );
    }
    return Padding(
      padding: const EdgeInsets.only(top: 16),
      child: PaperSurface(
        color: SunnyPalette.orange,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const Row(
              children: [
                TuantuanIconTile(
                  icon: 'log',
                  color: SunnyPalette.orange,
                  size: 36,
                ),
                SizedBox(width: 10),
                Expanded(
                  child: Text(
                    '我的私人备注',
                    style: TextStyle(fontWeight: FontWeight.w800, fontSize: 18),
                  ),
                ),
                Icon(Icons.lock_outline_rounded, size: 18),
              ],
            ),
            const SizedBox(height: 12),
            ref
                .watch(itemProvider(('private-notes', id)))
                .when(
                  loading: () => const SunnyLoadingIndicator(),
                  error: (e, _) =>
                      e is ApiFailure && e.kind == FailureKind.notFound
                      ? const Text('暂无私人备注')
                      : RecordFailure(
                          e,
                          retry: () => ref.invalidate(
                            itemProvider(('private-notes', id)),
                          ),
                        ),
                  data: (note) => PaperSurface(
                    child: Text(
                      '${note.fields['备注'] ?? note.fields['body'] ?? ''}',
                    ),
                  ),
                ),
            OutlinedButton.icon(
              onPressed: () => openForm(context, 'note', id: id),
              icon: const Icon(Icons.edit_note_rounded, size: 20),
              label: const Text('编辑私人备注'),
            ),
          ],
        ),
      ),
    );
  }
}

class MemberRecords extends ConsumerWidget {
  const MemberRecords({
    super.key,
    required this.ownerId,
    required this.resource,
    required this.title,
    this.previewLimit,
    this.onViewAll,
  });
  final String ownerId, resource, title;
  final int? previewLimit;
  final VoidCallback? onViewAll;
  @override
  Widget build(BuildContext context, WidgetRef ref) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      SectionHeader(title),
      ref
          .watch(memberRecordsProvider((resource, ownerId)))
          .when(
            loading: () => const SunnyLoadingIndicator(),
            error: (e, s) => RecordFailure(
              e,
              retry: () =>
                  ref.invalidate(memberRecordsProvider((resource, ownerId))),
            ),
            data: (loaded) {
              final visible = loaded.items
                  .where(
                    (r) => !resource.startsWith('logs') || isSubmittedDiary(r),
                  )
                  .toList();
              return Column(
                children: [
                  if (visible.isEmpty) const Text('暂无记录'),
                  for (final r
                      in previewLimit == null
                          ? visible
                          : visible.take(previewLimit!))
                    ListTile(
                      contentPadding: EdgeInsets.zero,
                      title: Text(r.title),
                      subtitle: Text(
                        resource.startsWith('logs')
                            ? '${r.fields['businessDate'] ?? '未标记业务日期'} · 已提交'
                            : resource == 'tasks'
                            ? '截止 ${businessEventTime(r.fields['deadline']) ?? '未设置'}'
                            : r.subtitle,
                      ),
                      trailing: const Icon(Icons.chevron_right),
                      onTap: () => openItem(
                        context,
                        resource,
                        r.id,
                        ownerId: resource == 'dashboard/personal'
                            ? ownerId
                            : null,
                      ),
                    ),
                  if (onViewAll != null)
                    Align(
                      alignment: Alignment.centerLeft,
                      child: TextButton(
                        onPressed: onViewAll,
                        child: Text('查看全部 ${visible.length} 条$title →'),
                      ),
                    ),
                ],
              );
            },
          ),
    ],
  );
}

class _ReviewerPickerSheet extends ConsumerStatefulWidget {
  const _ReviewerPickerSheet({required this.reviewId});
  final String reviewId;

  @override
  ConsumerState<_ReviewerPickerSheet> createState() =>
      _ReviewerPickerSheetState();
}

class _ReviewerPickerSheetState extends ConsumerState<_ReviewerPickerSheet> {
  late Future<PageResult> candidates = load();

  Future<PageResult> load() => ref
      .read(repositoryProvider)
      .list('reviews/reviewer-candidates', Query(ownerId: widget.reviewId));

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.fromLTRB(20, 8, 20, 24),
    child: FutureBuilder<PageResult>(
      future: candidates,
      builder: (context, snapshot) {
        final Widget body;
        if (snapshot.connectionState != ConnectionState.done) {
          body = const Padding(
            padding: EdgeInsets.all(24),
            child: Center(child: CircularProgressIndicator()),
          );
        } else if (snapshot.hasError) {
          body = ErrorPanel(
            '${snapshot.error}',
            retry: () => setState(() => candidates = load()),
          );
        } else if (snapshot.data!.items.isEmpty) {
          body = const Padding(
            padding: EdgeInsets.symmetric(vertical: 16),
            child: Text(
              '暂无其他在职创始人可选',
              style: TextStyle(color: CuteTokens.muted),
            ),
          );
        } else {
          body = Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              for (final person in snapshot.data!.items)
                ListTile(
                  title: Text(
                    displayPersonName(person.fields['name'] ?? person.title),
                  ),
                  trailing: person.fields['current'] == true
                      ? const Text(
                          '当前审核人',
                          style: TextStyle(color: CuteTokens.muted),
                        )
                      : null,
                  onTap: () => Navigator.pop(context, person.id),
                ),
            ],
          );
        }
        return Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text('选择审核人', style: Theme.of(context).textTheme.titleLarge),
            const SizedBox(height: 4),
            const Text(
              '只能从本公司其他在职创始人中选择，更换后原审核人不能再处理此申请。',
              style: TextStyle(color: CuteTokens.muted, fontSize: 12),
            ),
            const SizedBox(height: 12),
            body,
          ],
        );
      },
    ),
  );
}
