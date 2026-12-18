import 'dart:math' as math;
import 'package:pandora_mobile/features/home/home_summary_card.dart';
import 'package:pandora_mobile/theme/home_paper_theme.dart';
import 'package:pandora_mobile/shared/calendar/civil_date.dart';
import 'package:pandora_mobile/features/personal_todos/presentation/daily_todos_section.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/shared/widgets.dart';
import 'package:pandora_mobile/shared/widgets/paper_layout.dart';
import 'package:pandora_mobile/shared/assets/generated_assets.dart';
import 'package:pandora_mobile/theme/app_theme.dart';

class DashboardPage extends ConsumerWidget {
  const DashboardPage({super.key});
  @override
  Widget build(BuildContext context, WidgetRef ref) =>
      Theme(data: homePaperTheme(context), child: const _HomeContent());
}

class _HomeContent extends ConsumerWidget {
  const _HomeContent();
  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final user = ref.watch(sessionProvider);
    final paper = HomePaperTokens.of(context);
    final date = shanghaiToday();
    final messages = user.canReadBusiness
        ? ref.watch(recordsProvider('notifications')).valueOrNull
        : null;
    final unread =
        messages != null &&
        (messages.unread ??
                messages.items
                    .where((item) => item.fields['read'] != true)
                    .length) >
            0;
    return Scaffold(
      backgroundColor: paper.canvas,
      body: SafeArea(
        bottom: false,
        child: TuantuanPaperBackdrop(
          child: Align(
            alignment: Alignment.topCenter,
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 760),
              child: LayoutBuilder(
                builder: (context, viewport) {
                  final narrow = viewport.maxWidth < 375;
                  final compact = viewport.maxWidth < 340;
                  final large = MediaQuery.textScalerOf(context).scale(1) > 1.3;
                  final cards = [
                    HomeSummaryCard(
                      title: '事件纪',
                      resource: 'dashboard/company',
                      onAll: () => _showFocusCollection(
                        context,
                        ref,
                        title: '事件纪',
                        resource: 'dashboard/company',
                      ),
                      onItem: (item) => _showCompanyItem(context, ref, item),
                    ),
                    HomeSummaryCard(
                      title: '任务看板',
                      resource: 'tasks/received-card',
                      onAll: () => context.push('/tasks/received'),
                      onItem: (item) => openItem(context, 'tasks', item.id),
                    ),
                  ];
                  return ListView(
                    key: const PageStorageKey('home-scroll'),
                    padding: const EdgeInsets.only(bottom: 24),
                    children: [
                      Padding(
                        padding: EdgeInsets.fromLTRB(
                          narrow ? 12 : 16,
                          24,
                          narrow ? 12 : 16,
                          18,
                        ),
                        child: Row(
                          children: [
                            Container(
                              decoration: BoxDecoration(
                                color: SunnyPalette.primaryContainer,
                                borderRadius: BorderRadius.circular(18),
                              ),
                              child: SunshineMascot(size: compact ? 44 : 52),
                            ),
                            SizedBox(width: compact ? 8 : 12),
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    '你好，${user.name}',
                                    style: paper.heading(
                                      compact ? 23 : 25,
                                      height: 1.3,
                                    ),
                                  ),
                                  const SizedBox(height: 6),
                                  Text(
                                    '${date.month}月${date.day}日 · 星期${['一', '二', '三', '四', '五', '六', '日'][date.weekday - 1]}',
                                    style: paper.body(12, color: paper.muted),
                                  ),
                                ],
                              ),
                            ),
                            const SizedBox(width: 8),
                            Material(
                              color: HomePaperTokens.messageSurface,
                              shape: RoundedRectangleBorder(
                                borderRadius: BorderRadius.circular(17),
                                side: const BorderSide(
                                  color: HomePaperTokens.messageEdge,
                                ),
                              ),
                              clipBehavior: Clip.antiAlias,
                              child: SizedBox(
                                width: 48,
                                height: 48,
                                child: Stack(
                                  children: [
                                    Positioned.fill(
                                      child: IconButton(
                                        tooltip: unread ? '消息，有未读消息' : '消息',
                                        onPressed: () =>
                                            openList(context, 'notifications'),
                                        icon: const TuantuanIcon(
                                          'notification',
                                          size: 25,
                                        ),
                                      ),
                                    ),
                                    if (unread)
                                      Positioned(
                                        right: 10,
                                        top: 9,
                                        child: IgnorePointer(
                                          child: Container(
                                            width: 10,
                                            height: 10,
                                            decoration: BoxDecoration(
                                              color: HomePaperTokens.unread,
                                              shape: BoxShape.circle,
                                              border: Border.all(
                                                color: HomePaperTokens
                                                    .messageSurface,
                                                width: 2,
                                              ),
                                            ),
                                          ),
                                        ),
                                      ),
                                  ],
                                ),
                              ),
                            ),
                          ],
                        ),
                      ),
                      if (user.canReadBusiness)
                        Padding(
                          padding: EdgeInsets.symmetric(
                            horizontal: narrow ? 10 : 16,
                          ),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.stretch,
                            children: [
                              if (compact || large)
                                Column(
                                  children: [
                                    cards[0],
                                    const SizedBox(height: 10),
                                    cards[1],
                                  ],
                                )
                              else
                                IntrinsicHeight(
                                  child: Row(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.stretch,
                                    children: [
                                      Expanded(child: cards[0]),
                                      SizedBox(width: narrow ? 8 : 10),
                                      Expanded(child: cards[1]),
                                    ],
                                  ),
                                ),
                              const SizedBox(height: 24),
                              DailyTodosSection(key: ObjectKey(user)),
                            ],
                          ),
                        ),
                    ],
                  );
                },
              ),
            ),
          ),
        ),
      ),
    );
  }
}

Future<void> _showCompanyItem(
  BuildContext context,
  WidgetRef ref,
  Record item,
) async {
  final openedSession = ref.read(sessionProvider);
  final colors = Theme.of(context).colorScheme;
  final reduceMotion = MediaQuery.disableAnimationsOf(context);
  await showGeneralDialog<void>(
    context: context,
    barrierDismissible: true,
    barrierLabel: '关闭公司重点详情',
    barrierColor: colors.scrim.withValues(alpha: .72),
    transitionDuration: reduceMotion ? Duration.zero : WorkMotion.overlay,
    pageBuilder: (dialogContext, _, _) => Consumer(
      builder: (dialogContext, dialogRef, _) {
        final session = dialogRef.watch(sessionProvider);
        final accessChanged =
            session.id != openedSession.id ||
            session.token != openedSession.token ||
            !session.canReadBusiness;
        final records = accessChanged
            ? null
            : dialogRef.watch(recordsProvider('dashboard/company'));
        final current = records != null && !records.isLoading
            ? records.valueOrNull?.items
                  .where((record) => record.id == item.id)
                  .firstOrNull
            : null;
        final Widget body;
        if (accessChanged) {
          body = const Center(child: Text('账号权限已变化，详情已清除'));
        } else {
          body = records!.when(
            loading: () => const Center(child: SunnyLoadingIndicator()),
            error: (error, _) => RecordFailure(
              error,
              retry: () =>
                  dialogRef.invalidate(recordsProvider('dashboard/company')),
            ),
            data: (_) {
              if (current == null) {
                return const Center(child: Text('该内容已不可用'));
              }
              final rawBody =
                  current.fields['text'] ??
                  current.fields['body'] ??
                  current.fields['content'];
              final content = rawBody is Map
                  ? '${rawBody['text'] ?? rawBody['content'] ?? rawBody['正文'] ?? ''}'
                  : '${rawBody ?? ''}';
              return SingleChildScrollView(
                padding: const EdgeInsets.all(20),
                child: Text(
                  content.trim().isEmpty ? '暂无可展示内容' : content,
                  style: Theme.of(
                    dialogContext,
                  ).textTheme.bodyLarge?.copyWith(height: 1.65),
                ),
              );
            },
          );
        }
        return Center(
          child: SafeArea(
            child: SizedBox(
              width: math.min(
                MediaQuery.sizeOf(dialogContext).width - 32,
                560.0,
              ),
              height: math.min(
                MediaQuery.sizeOf(dialogContext).height * .72,
                640.0,
              ),
              child: PaperSurface(
                color: colors.surface,
                borderColor: colors.outlineVariant,
                padding: EdgeInsets.zero,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Padding(
                      padding: const EdgeInsets.fromLTRB(20, 12, 8, 12),
                      child: Row(
                        children: [
                          Expanded(
                            child: Text(
                              current?.title ?? '',
                              style: Theme.of(
                                dialogContext,
                              ).textTheme.titleLarge,
                            ),
                          ),
                          IconButton(
                            tooltip: '关闭',
                            onPressed: () => Navigator.of(dialogContext).pop(),
                            icon: const Icon(Icons.close_rounded),
                          ),
                        ],
                      ),
                    ),
                    Divider(height: 1, color: colors.outlineVariant),
                    Expanded(child: body),
                  ],
                ),
              ),
            ),
          ),
        );
      },
    ),
    transitionBuilder: (context, animation, _, child) => FadeTransition(
      opacity: animation,
      child: ScaleTransition(
        scale: Tween<double>(begin: .96, end: 1).animate(
          CurvedAnimation(parent: animation, curve: Curves.easeOutCubic),
        ),
        child: child,
      ),
    ),
  );
}

Future<void> _showFocusCollection(
  BuildContext context,
  WidgetRef ref, {
  required String title,
  required String resource,
}) async {
  await showTuantuanFocusSheet<void>(
    context: context,
    title: title,
    child: Consumer(
      builder: (context, dialogRef, _) {
        final state = dialogRef.watch(recordsProvider(resource));
        return state.when(
          loading: () => const Center(child: SunnyLoadingIndicator()),
          error: (error, _) => Center(
            child: RecordFailure(
              error,
              retry: () => dialogRef.invalidate(recordsProvider(resource)),
            ),
          ),
          data: (page) => page.items.isEmpty
              ? const Center(child: Text('暂无记录'))
              : ListView.separated(
                  padding: const EdgeInsets.fromLTRB(22, 14, 22, 28),
                  itemCount: page.items.length,
                  separatorBuilder: (_, _) => const Divider(height: 1),
                  itemBuilder: (context, index) {
                    final item = page.items[index];
                    final body =
                        '${item.fields['内容'] ?? item.fields['text'] ?? item.fields['body'] ?? ''}'
                            .trim();
                    return InkWell(
                      onTap: () => _showFocusDetail(context, item),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(vertical: 14),
                        child: Row(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Padding(
                              padding: const EdgeInsets.only(top: 5),
                              child: Icon(
                                resource == 'dashboard/company'
                                    ? Icons.circle
                                    : Icons.radio_button_unchecked_rounded,
                                size: resource == 'dashboard/company' ? 10 : 18,
                                color: Theme.of(context).colorScheme.primary,
                              ),
                            ),
                            const SizedBox(width: 14),
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    item.title,
                                    maxLines: 2,
                                    overflow: TextOverflow.ellipsis,
                                    style: Theme.of(context)
                                        .textTheme
                                        .titleMedium
                                        ?.copyWith(fontWeight: FontWeight.w600),
                                  ),
                                  if (body.isNotEmpty) ...[
                                    const SizedBox(height: 5),
                                    Text(
                                      body,
                                      maxLines: 3,
                                      overflow: TextOverflow.ellipsis,
                                      style: Theme.of(context)
                                          .textTheme
                                          .bodyMedium
                                          ?.copyWith(
                                            color: Theme.of(
                                              context,
                                            ).colorScheme.onSurfaceVariant,
                                            height: 1.4,
                                          ),
                                    ),
                                  ],
                                ],
                              ),
                            ),
                          ],
                        ),
                      ),
                    );
                  },
                ),
        );
      },
    ),
  );
}

Future<void> _showFocusDetail(BuildContext context, Record item) async {
  final rawBody =
      item.fields['内容'] ??
      item.fields['text'] ??
      item.fields['body'] ??
      item.fields['content'];
  final body = rawBody is Map
      ? '${rawBody['text'] ?? rawBody['content'] ?? rawBody['正文'] ?? ''}'.trim()
      : '${rawBody ?? ''}'.trim();
  await showTuantuanFocusSheet<void>(
    context: context,
    title: item.title,
    child: SingleChildScrollView(
      padding: const EdgeInsets.fromLTRB(22, 16, 22, 24),
      child: Text(
        body.isEmpty ? '暂无正文' : body,
        style: Theme.of(context).textTheme.bodyLarge?.copyWith(height: 1.6),
      ),
    ),
  );
}
