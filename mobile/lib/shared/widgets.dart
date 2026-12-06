import '../features/crm/crm_components.dart';
import 'calendar/civil_date.dart';
import 'package:pandora_mobile/shared/pickers/premium_pickers.dart';
export 'package:pandora_mobile/shared/widgets/paper_layout.dart'
    show TuantuanDialog, TuantuanSheet, showTuantuanBottomSheet;
export 'package:pandora_mobile/shared/widgets/page_states.dart';
export 'package:pandora_mobile/shared/widgets/floating_feedback.dart' show NoticeTone;
export 'package:pandora_mobile/shared/widgets/sunny_button.dart';
import 'package:pandora_mobile/shared/widgets/page_states.dart';
import 'package:pandora_mobile/shared/widgets/floating_feedback.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:pandora_mobile/shared/widgets/cute_components.dart';
import 'package:pandora_mobile/shared/widgets/paper_layout.dart';
import 'package:pandora_mobile/shared/assets/generated_assets.dart';
import 'package:pandora_mobile/theme/app_theme.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';

String encode(String value) => Uri.encodeComponent(value);
void openList(BuildContext context, String resource) =>
    context.push('/list/${encode(resource)}');
void openItem(
  BuildContext context,
  String resource,
  String id, {
  String? ownerId,
}) => context.push(
  '/item/${encode(resource)}/${encode(id)}${ownerId == null ? '' : '?ownerId=${encode(ownerId)}'}',
);
void openForm(
  BuildContext context,
  String form, {
  String? id,
  int? version,
  bool restoreDiaryDraft = false,
}) {
  final query = [
    if (id != null) 'id=${encode(id)}',
    if (id != null) 'version=${version ?? 1}',
    if (restoreDiaryDraft) 'draftSource=diary',
  ].join('&');
  context.push('/form/$form${query.isEmpty ? '' : '?$query'}');
}

void notice(
  BuildContext context,
  String text, {
  bool success = false,
  NoticeTone tone = NoticeTone.info,
  String? actionLabel,
  VoidCallback? onAction,
}) => showAppNotice(
  context,
  text,
  success ? NoticeTone.success : tone,
  actionLabel: actionLabel,
  onAction: onAction,
);

class PageBody extends StatelessWidget {
  const PageBody({
    super.key,
    required this.children,
    this.bottomPadding = 24,
    this.controller,
    this.header,
    this.onRefresh,
  });
  final List<Widget> children;
  final double bottomPadding;
  final ScrollController? controller;
  final Widget? header;
  final Future<void> Function()? onRefresh;
  @override
  Widget build(BuildContext context) {
    final content = Align(
      alignment: Alignment.topCenter,
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 760),
        child: ListView(
          controller: controller,
          physics: onRefresh == null ? null : const AlwaysScrollableScrollPhysics(),
          padding: EdgeInsets.only(top: 8, bottom: bottomPadding),
          children: [
            ?header,
            for (final child in children)
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 16),
                child: child,
              ),
          ],
        ),
      ),
    );
    return TuantuanPaperBackdrop(
      child: onRefresh == null
          ? content
          : RefreshIndicator(onRefresh: onRefresh!, child: content),
    );
  }
}

class PageFrame extends StatelessWidget {
  const PageFrame({
    super.key,
    required this.title,
    required this.child,
    this.showTitle = true,
    this.actions,
    this.fab,
    this.bottom,
    this.feedback,
  });
  final String title;
  final Widget child;
  final bool showTitle;
  final List<Widget>? actions;
  final Widget? fab;
  final Widget? bottom;
  final Widget? feedback;
  @override
  Widget build(BuildContext context) {
    final canGoBack = Navigator.of(context).canPop();
    final inlineAction = actions?.length == 1;
    final edgeWidth = inlineAction ? 88.0 : 48.0;
    final headerContent = Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (showTitle || canGoBack || inlineAction)
          ConstrainedBox(
            constraints: const BoxConstraints(minHeight: 52),
            child: Row(
              children: [
                SizedBox(
                  width: edgeWidth,
                  child: Align(
                    alignment: Alignment.centerLeft,
                    child: canGoBack
                        ? IconButton(
                            tooltip: '返回',
                            icon: const Icon(Icons.chevron_left_rounded),
                            onPressed: () => Navigator.of(context).maybePop(),
                          )
                        : null,
                  ),
                ),
                Expanded(
                  child: showTitle
                      ? Text(
                          title,
                          textAlign: TextAlign.center,
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                          style: Theme.of(context).textTheme.titleMedium
                              ?.copyWith(
                                fontSize: 19,
                                fontWeight: FontWeight.w700,
                              ),
                        )
                      : const SizedBox.shrink(),
                ),
                if (inlineAction && !showTitle)
                  actions!.single
                else
                  SizedBox(
                    width: edgeWidth,
                    child: inlineAction
                        ? Align(
                            alignment: Alignment.centerRight,
                            child: actions!.single,
                          )
                        : null,
                  ),
              ],
            ),
          ),
        if (!inlineAction && (actions?.isNotEmpty ?? false))
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Wrap(
              key: const ValueKey('page-scroll-actions'),
              alignment: WrapAlignment.end,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 4,
              runSpacing: 4,
              children: actions!,
            ),
          ),
      ],
    );
    final header = showTitle || canGoBack || (actions?.isNotEmpty ?? false)
        ? Padding(
            padding: const EdgeInsets.only(top: 8, bottom: 4),
            child: headerContent,
          )
        : const SizedBox.shrink();
    final content = child;
    return Scaffold(
      body: Stack(
        children: [
          Positioned.fill(
            child: SafeArea(
              child: content is PageBody
                  ? PageBody(
                      controller: content.controller,
                      bottomPadding: content.bottomPadding,
                      header: header,
                      children: content.children,
                    )
                  : TuantuanPaperBackdrop(
                      child: Column(
                        children: [
                          header,
                          Expanded(child: content),
                        ],
                      ),
                    ),
            ),
          ),
          if (feedback != null)
            Positioned(
              left: 16,
              right: 16,
              bottom: 12,
              child: SafeArea(
                top: false,
                child: Align(
                  alignment: Alignment.bottomCenter,
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: 728),
                    child: FloatingFeedback(
                      key: feedback!.key,
                      child: feedback!,
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
      floatingActionButton: fab,
      bottomNavigationBar: bottom == null
          ? null
          : Padding(
              padding: EdgeInsets.only(
                bottom: MediaQuery.viewInsetsOf(context).bottom,
              ),
              child: bottom,
            ),
    );
  }
}

class DemoLabel extends StatelessWidget {
  const DemoLabel({super.key});
  @override
  Widget build(BuildContext context) => const SizedBox.shrink();
}

class RecordList extends ConsumerWidget {
  const RecordList(
    this.resource, {
    super.key,
    this.limit,
    this.onTap,
    this.dated = false,
  });
  final String resource;
  final int? limit;
  final bool dated;
  final void Function(Record)? onTap;
  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final provider = dated
        ? datedRecordsProvider(resource)
        : recordsProvider(resource);
    return ref
        .watch(provider)
        .when(
          loading: () => const LoadingSkeleton(),
          error: (e, s) =>
              ErrorPanel(e.toString(), retry: () => ref.invalidate(provider)),
          data: (page) => page.items.isEmpty
              ? const EmptyIllustration()
              : Column(
                  children: page.items
                      .take(limit ?? page.items.length)
                      .map(
                        (item) => Padding(
                          padding: const EdgeInsets.only(bottom: 10),
                          child: TuantuanRecordCard(
                            icon: _resourceIcon(resource),
                            accent: _resourceAccent(context, resource),
                            title: item.title,
                            subtitle: item.subtitle,
                            onTap: () => onTap != null
                                ? onTap!(item)
                                : openItem(context, resource, item.id),
                          ),
                        ),
                      )
                      .toList(),
                ),
        );
  }
}

String _resourceIcon(String resource) => switch (resource) {
  'tasks' => 'task',
  'logs' || 'logs/subordinates' => 'log',
  'notifications' => 'notification',
  'reviews' => 'approval',
  'organization' => 'members',
  'dashboard/company' || 'dashboard/personal' => 'mindmap',
  _ => 'report',
};

Color _resourceAccent(BuildContext context, String resource) =>
    switch (resource) {
      'tasks' => SunnyPalette.orange,
      'logs' || 'logs/subordinates' => SunnyPalette.coral,
      'notifications' => SunnyPalette.blue,
      'reviews' => SunnyPalette.purple,
      'organization' => SunnyPalette.primaryContainer,
      _ => Theme.of(context).colorScheme.surface,
    };

class DateControls extends ConsumerWidget {
  const DateControls({
    super.key,
    this.showTaskManagement = false,
    this.showCustomerDirectory = false,
  });
  final bool showTaskManagement, showCustomerDirectory;
  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final date = ref.watch(selectedDateProvider),
        period = ref.watch(periodProvider);
    void move(int direction) =>
        ref.read(selectedDateProvider.notifier).state = period == '月'
        ? DateTime(date.year, date.month + direction, 1)
        : date.add(Duration(days: direction * (period == '周' ? 7 : 1)));
    void selectPeriod(int i) =>
        ref.read(periodProvider.notifier).state = const ['日', '周', '月'][i];
    final selected = const ['日', '周', '月'].indexOf(period);
    final tabs = showCustomerDirectory
        ? CrmSegments(const ['日', '周', '月'], selected, selectPeriod)
        : PillTabs(
            labels: const ['日', '周', '月'],
            selected: selected,
            onChanged: selectPeriod,
          );
    void todayAction() {
      ref.read(selectedDateProvider.notifier).state = showCustomerDirectory
          ? shanghaiToday()
          : DateTime.now();
    }

    final Widget today = showTaskManagement
        ? _DateControlAction(
            label: '今天',
            icon: Icons.today_outlined,
            onPressed: todayAction,
          )
        : TextButton.icon(
            onPressed: todayAction,
            icon: const Icon(Icons.today_outlined, size: 18),
            label: const Text('今天'),
          );
    return Column(
      children: [
        Row(
          children: [
            IconButton(
              tooltip: '上一个$period',
              onPressed: () => move(-1),
              icon: const Icon(Icons.chevron_left),
            ),
            Expanded(
              child: TextButton(
                onPressed: () async {
                  final next = await showCalendarDateWheel(
                    context: context,
                    initialDate: date,
                  );
                  if (next != null) {
                    ref.read(selectedDateProvider.notifier).state = next;
                  }
                },
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Flexible(
                      child: FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Text(
                          (period == '月' || showCustomerDirectory)
                              ? '${date.year}年${date.month}月'
                              : '${date.month}月${date.day}日${period == '周' ? ' · 本周' : ''}',
                          style: TextStyle(
                            fontSize: showCustomerDirectory ? 19 : 22,
                            fontWeight: FontWeight.w900,
                            color: CuteTokens.ink,
                          ),
                          maxLines: 1,
                        ),
                      ),
                    ),
                    const Icon(Icons.arrow_drop_down, color: CuteTokens.ink),
                  ],
                ),
              ),
            ),
            IconButton(
              tooltip: '下一个$period',
              onPressed: () => move(1),
              icon: const Icon(Icons.chevron_right),
            ),
            if (showCustomerDirectory)
              TextButton(
                onPressed: todayAction,
                style: TextButton.styleFrom(
                  minimumSize: const Size(48, 48),
                  padding: const EdgeInsets.all(4),
                ),
                child: Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 6,
                    vertical: 5,
                  ),
                  decoration: BoxDecoration(
                    color: SunnyPalette.surface,
                    borderRadius: BorderRadius.circular(8),
                    border: Border.all(color: DogBrandPalette.line),
                  ),
                  child: const Text(
                    '今天',
                    semanticsLabel: '回到今天',
                    style: TextStyle(
                      fontSize: 12,
                      color: SunnyPalette.primaryStrong,
                    ),
                  ),
                ),
              ),
          ],
        ),
        tabs,
        if (showCustomerDirectory) const SizedBox(height: 8),
        if (showTaskManagement)
          Row(
            children: [
              Expanded(
                child: _DateControlAction(
                  label: '派发任务',
                  icon: Icons.table_rows_rounded,
                  asset: showCustomerDirectory ? 'task' : null,
                  onPressed: () => context.push('/me/tasks'),
                  emphasized: false,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: showCustomerDirectory
                    ? _DateControlAction(
                        label: '客户目录',
                        icon: Icons.people_outline,
                        asset: 'members',
                        onPressed: () => context.push('/crm/customers'),
                      )
                    : today,
              ),
            ],
          )
        else
          Align(alignment: Alignment.centerRight, child: today),
        const SizedBox(height: 8),
      ],
    );
  }
}

class _DateControlAction extends StatelessWidget {
  const _DateControlAction({
    required this.label,
    required this.icon,
    required this.onPressed,
    this.emphasized = true,
    this.asset,
  });
  final String? asset;
  final String label;
  final IconData icon;
  final VoidCallback onPressed;
  final bool emphasized;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Semantics(
      button: true,
      label: label,
      child: Material(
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
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 12),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  if (asset case final name?)
                    OssAssetImage(
                      'assets/generated_ui/sunshine/icons/$name.png',
                      width: 18,
                      height: 18,
                      fallback: Icon(icon, size: 18, color: colors.primary),
                    )
                  else
                    Icon(icon, size: 18, color: colors.primary),
                  const SizedBox(width: 6),
                  Flexible(
                    child: Text(
                      label,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.bodyMedium?.copyWith(
                        color: colors.onSurface,
                        fontWeight: FontWeight.w600,
                      ),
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
}

Future<DateTime?> showCalendarDateWheel({
  required BuildContext context,
  required DateTime initialDate,
}) => showPremiumDatePicker(
  context,
  initial: initialDate,
  firstDate: DateTime(2020),
  lastDate: DateTime(2040, 12, 31),
);
