import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/models/task_display.dart';
import 'package:pandora_mobile/shared/widgets/paper_layout.dart';
import 'package:pandora_mobile/shared/widgets.dart';
import 'package:pandora_mobile/shared/assets/curated_assets.dart';
import 'package:pandora_mobile/theme/app_theme.dart';

bool isReceivedTask(Record item, String id) {
  final ids = (item.fields['participantIds'] as List?)?.map(
    (value) => '$value',
  );
  return ids?.contains(id) ?? (item.ownerId == id);
}

/// Dashboard company-task records have no management toolbar.
class ReceivedTasksPage extends ConsumerStatefulWidget {
  const ReceivedTasksPage({super.key});
  @override
  ConsumerState<ReceivedTasksPage> createState() => _ReceivedTasksPageState();
}

class _ReceivedTasksPageState extends ConsumerState<ReceivedTasksPage> {
  List<String> cursors = ['0'];
  @override
  Widget build(BuildContext context) {
    final user = ref.watch(sessionProvider);
    ref.listen(sessionProvider, (_, next) {
      if (mounted) setState(() => cursors = ['0']);
    });
    final pages = [
      for (final cursor in cursors) ref.watch(receivedTaskPageProvider(cursor)),
    ];
    final items = <String, Record>{};
    for (final page in pages) {
      if (page.isLoading || page.hasError) continue;
      for (final item in page.valueOrNull?.items ?? <Record>[]) {
        if (isReceivedTask(item, user.id)) items[item.id] = item;
      }
    }
    final last = pages.last.valueOrNull;
    final next = last?.nextCursor;
    final more =
        last != null &&
        last.items.isNotEmpty &&
        next != null &&
        !cursors.contains(next) &&
        (int.tryParse(next) ?? 0) > (int.tryParse(cursors.last) ?? 0) &&
        (int.tryParse(next) ?? 0) < last.total;
    return PageFrame(
      title: '任务看板',
      actions: [
        IconButton(
          tooltip: '刷新任务看板',
          onPressed: () {
            setState(() => cursors = ['0']);
            ref.invalidate(receivedTaskPageProvider);
            ref.invalidate(homePreviewProvider('tasks/received-card'));
          },
          icon: const Icon(Icons.refresh),
        ),
      ],
      child: PageBody(
        children: [
          if (items.isEmpty && pages.every((p) => p.hasValue))
            const EmptyIllustration(title: '暂无参与任务'),
          for (final item in items.values)
            Padding(
              padding: const EdgeInsets.only(bottom: 12),
              child: _TaskRecordCard(
                item: item,
                compact: false,
                received: true,
                onTap: () => openItem(context, 'tasks', item.id),
              ),
            ),
          for (var i = 0; i < pages.length; i++)
            if (pages[i].isLoading)
              const LoadingSkeleton()
            else if (pages[i].hasError)
              RecordFailure(
                pages[i].error!,
                retry: () =>
                    ref.invalidate(receivedTaskPageProvider(cursors[i])),
              ),
          if (more && !pages.any((p) => p.hasError))
            OutlinedButton(
              onPressed: () => setState(() => cursors = [...cursors, next]),
              child: const Text('加载更多任务'),
            ),
        ],
      ),
    );
  }
}

/// A mobile record workspace for tasks received from leaders and tasks
/// published to participants. The page intentionally keeps the dashboard
/// summary separate from the full management view.
class _TaskRecordCard extends StatelessWidget {
  const _TaskRecordCard({
    required this.item,
    required this.compact,
    required this.received,
    required this.onTap,
  });

  final Record item;
  final bool compact;
  final bool received;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final f = item.fields;
    final tagColor =
        _colorFromHex('${f['tagColor'] ?? ''}') ?? SunnyPalette.blue;
    final participants = taskParticipantNames(f).join('、');
    final deadline = businessEventTime(f['deadline']);
    return PaperSurface(
      onTap: onTap,
      padding: EdgeInsets.fromLTRB(
        16,
        compact ? 12 : 16,
        12,
        compact ? 12 : 16,
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            width: 8,
            height: compact ? 48 : 72,
            decoration: BoxDecoration(
              color: tagColor,
              borderRadius: BorderRadius.circular(8),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  item.title,
                  maxLines: compact ? 1 : 2,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontFamily: AppTypography.displayFamily,
                    fontWeight: FontWeight.w800,
                    fontSize: 17,
                  ),
                ),
                const SizedBox(height: 6),
                Wrap(
                  spacing: 6,
                  runSpacing: 4,
                  children: [
                    for (final label in taskTagNames(f))
                      AppLabelBadge(label, color: tagColor, compact: true),
                    AppLabelBadge(
                      '${f['status'] ?? '状态未提供'}',
                      color: SunnyPalette.mint,
                      compact: true,
                    ),
                    AppLabelBadge(
                      received
                          ? '我接收'
                          : '${f['dispatcherId'] ?? ''}' == ''
                          ? '任务记录'
                          : '发布记录',
                      color: SunnyPalette.purple,
                      compact: true,
                    ),
                  ],
                ),
                if (!compact) ...[
                  const SizedBox(height: 8),
                  Text(
                    '开始 ${_taskDate(f['startAt'])} · 截止 ${deadline == null ? '未设置' : '${deadline.month}月${deadline.day}日 ${_taskTime(deadline)}'}',
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                  if (participants.isNotEmpty)
                    Text(
                      '参与人 $participants',
                      style: Theme.of(context).textTheme.bodySmall,
                    ),
                ],
              ],
            ),
          ),
          const Icon(Icons.chevron_right_rounded),
        ],
      ),
    );
  }
}

String _taskDate(dynamic value) {
  final date = businessEventTime(value);
  return date == null ? '未设置' : '${date.month}月${date.day}日 ${_taskTime(date)}';
}

String _taskTime(DateTime value) =>
    '${value.hour.toString().padLeft(2, '0')}:${value.minute.toString().padLeft(2, '0')}';

Color? _colorFromHex(String value) {
  final normalized = value.replaceFirst('#', '');
  if (normalized.length != 6) return null;
  final number = int.tryParse('FF$normalized', radix: 16);
  return number == null ? null : Color(number);
}
