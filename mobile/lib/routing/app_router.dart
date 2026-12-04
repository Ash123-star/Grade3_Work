import 'dart:async';

import '../features/crm/crm_live_workspace.dart' show MyOfflineActivitiesPage;
import '../features/crm/crm_workspace.dart';
import '../core/push/push_controller.dart';
import '../features/settings/push_settings_page.dart';
import 'package:pandora_mobile/routing/branch_pager.dart';
import 'package:flutter/material.dart';
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/features/dashboard/dashboard_pages.dart';
import 'package:pandora_mobile/features/common/detail_pages.dart';
import 'package:pandora_mobile/features/common/form_page.dart';
import 'package:pandora_mobile/features/settings/utility_pages.dart';
import 'package:pandora_mobile/features/settings/diary_sync_page.dart';
import 'package:pandora_mobile/features/common/catalog.dart';
import 'package:pandora_mobile/features/common/demo_pages.dart';
import 'package:pandora_mobile/theme/app_theme.dart';
import 'package:pandora_mobile/shared/widgets.dart';
import 'package:pandora_mobile/shared/navigation/home_paper_navigation.dart';
import 'package:pandora_mobile/features/profile/member_workspace.dart';
import 'package:pandora_mobile/features/profile/personnel_page.dart';
import 'package:pandora_mobile/features/tasks/received_tasks_page.dart'
    show ReceivedTasksPage;
import 'package:pandora_mobile/features/tasks/task_management_table.dart';
import 'package:pandora_mobile/features/profile/own_profile_page.dart';
import 'package:pandora_mobile/features/logs/diary_composer_sheet.dart';
import 'package:pandora_mobile/core/state/session_lifecycle.dart';
import 'package:pandora_mobile/core/config.dart';
import 'package:pandora_mobile/features/management/management_page.dart';
import 'package:pandora_mobile/features/management/server_analytics_page.dart';
import 'package:pandora_mobile/shared/widgets/attachment_widgets.dart';
import 'package:pandora_mobile/features/ai_map/ai_job_pages.dart';
import 'package:pandora_mobile/features/ai_map/ai_map_tools.dart';
import 'package:pandora_mobile/features/ai_map/long_term_memory_page.dart'
    as memory;
import 'package:pandora_mobile/features/ai_map/workbench_page.dart';
import 'package:pandora_mobile/features/ai_map/work_management_pages.dart';

final routerProvider = Provider<GoRouter>((ref) {
  final router = GoRouter(
    initialLocation: '/dashboard',
    redirect: (context, state) {
      final session = ref.read(sessionProvider);
      final path = state.uri.path;
      final public = [
        '/auth/login',
        '/auth/register',
        '/auth/pending',
        '/auth/disabled',
        '/auth/expired',
      ].contains(path);
      if (session.expired && !public) return '/auth/expired';
      if (session.status == 'DISABLED' &&
          path != '/auth/disabled' &&
          path != '/auth/login') {
        return '/auth/disabled';
      }
      if (!session.authenticated) return public ? null : '/auth/login';
      if (session.mustChangePassword) {
        return path == '/auth/password' ? null : '/auth/password';
      }
      if (!session.canReadBusiness) {
        return [
              '/auth/pending',
              '/auth/password',
              '/form/password',
              '/me/notifications',
            ].contains(path) || path.startsWith('/membership-result/')
            ? null
            : '/auth/pending';
      }
      if (path == '/form/support' ||
          path == '/list/feedback' ||
          path.startsWith('/item/feedback/')) {
        return '/me/help';
      }
      return null;
    },
    routes: [
      GoRoute(
        path: '/crm/customers',
        builder: (_, _) => const CrmWorkspacePage(),
      ),
      GoRoute(
        path: '/me/activities',
        builder: (_, _) => const MyOfflineActivitiesPage(),
      ),
      GoRoute(path: '/me/notifications', builder: (_, _) => const PushSettingsPage()),
      GoRoute(path: '/membership-result/:id', builder: (_, s) => MembershipResultPage(s.pathParameters['id']!)),
      GoRoute(
        path: '/ai/directions',
        builder: (_, _) => const LegacyDirectionPage(),
      ),
      GoRoute(
        path: '/ai/work/:id',
        builder: (_, s) => WorkDetailPage(
          s.pathParameters['id']!,
          key: ValueKey(s.uri.toString()),
        ),
      ),
      GoRoute(
        path: '/ai/work-settings',
        builder: (_, _) => const WorkSettingsPage(),
      ),
      GoRoute(path: '/ai/procedures', builder: (_, _) => const ProcedurePage()),
      GoRoute(
        path: '/ai/procedures/:id',
        builder: (_, s) => ProcedurePage(id: s.pathParameters['id']!),
      ),
      GoRoute(
        path: '/tasks/:id/delivery-check',
        builder: (_, s) => DeliveryCheckPage(
          s.pathParameters['id']!,
          int.tryParse(s.uri.queryParameters['version'] ?? '') ?? 0,
        ),
      ),
      GoRoute(path: '/ai/memory', builder: (_, _) => const memory.AiPage()),
      GoRoute(
        path: '/logs/subordinates',
        builder: (_, _) => const LogsPage(subordinates: true),
      ),
      StatefulShellRoute(
        navigatorContainerBuilder: (context, shell, children) =>
            BranchPager(shell: shell, children: children),
        builder: (context, state, shell) => Scaffold(
          body: shell,
          bottomNavigationBar: MediaQuery.viewInsetsOf(context).bottom > 0
              ? null
              : HomePaperNavigation(
                  index: shell.currentIndex,
                  onSelected: (i) => shell.goBranch(i),
                ),
        ),
        branches: [
          StatefulShellBranch(
            preload: true,
            routes: [
              GoRoute(
                path: '/dashboard',
                builder: (_, _) => const DashboardPage(),
              ),
            ],
          ),
          StatefulShellBranch(
            preload: true,
            routes: [
              GoRoute(
                path: '/view',
                builder: (_, _) => const CalendarPage(),
                routes: [
                  GoRoute(
                    path: 'day',
                    builder: (_, _) => const CalendarPage(initialPeriod: '日'),
                  ),
                  GoRoute(
                    path: 'week',
                    builder: (_, _) => const CalendarPage(initialPeriod: '周'),
                  ),
                  GoRoute(
                    path: 'month',
                    builder: (_, _) => const CalendarPage(initialPeriod: '月'),
                  ),
                ],
              ),
            ],
          ),
          StatefulShellBranch(
            preload: true,
            routes: [
              GoRoute(path: '/logs', builder: (_, _) => const LogsPage()),
            ],
          ),
          StatefulShellBranch(
            preload: true,
            routes: [GoRoute(path: '/ai', builder: (_, _) => const AiPage())],
          ),
          StatefulShellBranch(
            preload: true,
            routes: [
              GoRoute(path: '/me', builder: (_, _) => const ProfilePage()),
            ],
          ),
        ],
      ),
      GoRoute(path: '/me/profile', builder: (_, _) => const OwnProfilePage()),
      GoRoute(path: '/me/people', builder: (_, _) => const PersonnelPage()),
      GoRoute(
        path: '/tasks/received',
        builder: (_, _) => const ReceivedTasksPage(),
      ),
      GoRoute(path: '/me/tasks', builder: (_, _) => const TaskManagementPage()),
      GoRoute(
        path: '/attachments/:id',
        builder: (_, s) => AttachmentDownloadPage(
          s.pathParameters['id']!,
          key: ValueKey('${s.uri}:${ref.read(sessionProvider).id}'),
        ),
      ),
      GoRoute(
        path: '/history/:id/version/:version',
        builder: (_, s) => DiaryVersionPage(
          logId: s.pathParameters['id']!,
          version: int.tryParse(s.pathParameters['version']!) ?? -1,
        ),
      ),
      GoRoute(
        path: '/me/team/:memberId',
        pageBuilder: (_, s) => NoTransitionPage<void>(
          key: ValueKey(
            'member:${s.pathParameters['memberId']}:${s.uri.queryParameters['date']}',
          ),
          child: MemberWorkspace(
            s.pathParameters['memberId']!,
            businessDate: s.uri.queryParameters['date'],
            key: ValueKey(
              'member:${s.pathParameters['memberId']}:${s.uri.queryParameters['date']}',
            ),
          ),
        ),
      ),
      GoRoute(
        path: '/me/team/:memberId/:category',
        pageBuilder: (_, s) => NoTransitionPage<void>(
          key: ValueKey(
            'member:${s.pathParameters['memberId']}:${s.uri.queryParameters['date']}',
          ),
          child: MemberWorkspace(
            s.pathParameters['memberId']!,
            category: s.pathParameters['category']!,
            businessDate: s.uri.queryParameters['date'],
            key: ValueKey(
              'member:${s.pathParameters['memberId']}:${s.uri.queryParameters['date']}',
            ),
          ),
        ),
      ),
      GoRoute(
        path: '/me/reviews',
        builder: (_, _) => const ListPage('reviews'),
      ),
      GoRoute(
        path: '/me/reviews/:id',
        builder: (_, s) => DetailPage(
          'reviews',
          s.pathParameters['id']!,
          key: ValueKey(s.uri.toString()),
        ),
      ),
      GoRoute(
        path: '/ai/graph',
        builder: (_, _) => AppConfig.mock
            ? const PageFrame(
                title: '工作关系图',
                child: PageBody(children: [AiGraph()]),
              )
            : const ServerAiGraphPage(),
      ),
      GoRoute(path: '/ai/usage', builder: (_, _) => const ServerAiUsagePage()),
      GoRoute(
        path: '/ai/jobs/:id/edit',
        builder: (_, s) => AiJobPage(
          s.pathParameters['id']!,
          edit: true,
          key: ValueKey(s.uri.toString()),
        ),
      ),
      GoRoute(
        path: '/ai/jobs/:id/actions/:index',
        builder: (_, s) => AiJobPage(
          s.pathParameters['id']!,
          actionIndex: int.tryParse(s.pathParameters['index']!),
          key: ValueKey(s.uri.toString()),
        ),
      ),
      GoRoute(
        path: '/ai/jobs/:id/confirm/:index',
        builder: (_, s) => AiConfirmPage(
          s.pathParameters['id']!,
          int.tryParse(s.pathParameters['index']!) ?? -1,
          key: ValueKey(s.uri.toString()),
        ),
      ),
      GoRoute(
        path: '/list/:resource',
        builder: (_, s) => ListPage(
          s.pathParameters['resource']!,
          key: ValueKey(s.uri.toString()),
        ),
      ),
      GoRoute(
        path: '/item/:resource/:id',
        builder: (_, s) => DetailPage(
          s.pathParameters['resource']!,
          s.pathParameters['id']!,
          ownerId: s.uri.queryParameters['ownerId'],
          key: ValueKey(s.uri.toString()),
        ),
      ),
      GoRoute(
        path: '/form/:kind',
        builder: (_, s) =>
            ['log-edit', 'log-revise'].contains(s.pathParameters['kind'])
            ? DiaryComposerRoutePage(
                key: ValueKey('${s.uri}:${ref.read(sessionProvider).id}'),
                id: s.uri.queryParameters['id'],
                version: int.tryParse(s.uri.queryParameters['version'] ?? ''),
              )
            : managementKinds.contains(s.pathParameters['kind'])
            ? ManagementPage(
                s.pathParameters['kind']!,
                memberId: s.uri.queryParameters['id'],
                key: ValueKey('${s.uri}:${ref.read(sessionProvider).id}'),
              )
            : screens.containsKey(s.pathParameters['kind'])
            ? FormPage(
                s.pathParameters['kind']!,
                key: ValueKey(s.uri.toString()),
                id: s.uri.queryParameters['id'],
                source: s.uri.queryParameters['source'],
                initialBusinessDate:
                    s.uri.queryParameters['initialBusinessDate'],
                scheduleConstraints:
                    s.uri.queryParameters.containsKey('initialBusinessDate')
                    ? {
                        'zone': 'Asia/Shanghai',
                        'minDate': s.uri.queryParameters['calendarMinDate'],
                        'maxDate': s.uri.queryParameters['calendarMaxDate'],
                        'revision': s.uri.queryParameters['calendarRevision'],
                      }
                    : null,
                version:
                    int.tryParse(s.uri.queryParameters['version'] ?? '') ?? 1,
                restoreDiaryDraft:
                    s.uri.queryParameters['draftSource'] == 'diary',
              )
            : const UtilityPage('not-found'),
      ),
      GoRoute(path: '/auth/login', builder: (_, _) => const FormPage('login')),
      GoRoute(
        path: '/auth/register',
        builder: (_, _) => const FormPage('register'),
      ),
      GoRoute(
        path: '/auth/password',
        builder: (_, _) => const FormPage('password'),
      ),
      GoRoute(path: '/me/help', builder: (_, _) => const HelpPage()),
      GoRoute(path: '/guide', builder: (_, _) => const GuidePage()),
      GoRoute(
        path: '/me/statistics',
        builder: (_, _) => const ServerAnalyticsPage(),
      ),
      GoRoute(path: '/export', builder: (_, _) => const AnalyticsExportPage()),
      GoRoute(path: '/me/settings', builder: (_, _) => const SettingsPage()),
      GoRoute(
        path: '/conflict',
        builder: (_, s) => DiarySyncPage(
          date: s.uri.queryParameters['date'],
          id: s.uri.queryParameters['id'],
          version: s.uri.queryParameters['version'],
          key: ValueKey(s.uri.toString()),
        ),
      ),
      GoRoute(
        path: '/auth/pending',
        builder: (_, _) => const UtilityPage('pending'),
      ),
      GoRoute(
        path: '/auth/disabled',
        builder: (_, _) => const UtilityPage('disabled'),
      ),
      GoRoute(
        path: '/auth/expired',
        builder: (_, _) => const UtilityPage('expired'),
      ),
      for (final path in [
        'privacy',
        'licenses',
        'history',
        'report',
        'ai-usage',
      ])
        GoRoute(
          path: '/$path',
          builder: (_, _) => path == 'ai-usage' && !AppConfig.mock
              ? const ServerAiUsagePage()
              : UtilityPage(path),
        ),
      GoRoute(path: '/me/admin', builder: (_, _) => const UtilityPage('admin')),
    ],
    errorBuilder: (_, _) => const UtilityPage('not-found'),
  );
  ref.listen(sessionProvider, (_, _) => router.refresh());
  ref.listen(pushRouteProvider, (_, route) {
    if (route == null) return;
    ref.read(pushRouteProvider.notifier).state = null;
    final session = ref.read(sessionProvider);
    if (session.canReadBusiness) {
      final current = router.routerDelegate.currentConfiguration.uri.path;
      if (current.startsWith('/auth/')) {
        router.go(route.startsWith('/me/') ? '/me' : '/dashboard');
      }
    }
    unawaited(router.push<void>(route));
  });
  ref.onDispose(router.dispose);
  return router;
});

class PandoraApp extends ConsumerWidget {
  const PandoraApp({super.key});
  @override
  Widget build(BuildContext context, WidgetRef ref) => MaterialApp.router(
    title: '潘多拉工作台',
    debugShowCheckedModeBanner: false,
    theme: appTheme(),
    locale: const Locale('zh', 'CN'),
    supportedLocales: const [Locale('zh', 'CN'), Locale('en')],
    localizationsDelegates: GlobalMaterialLocalizations.delegates,
    routerConfig: ref.watch(routerProvider),
    builder: (context, child) => MediaQuery(
      data: MediaQuery.of(
        context,
      ).copyWith(textScaler: TextScaler.linear(ref.watch(fontScaleProvider))),
      child: SessionLifecycle(child: child!),
    ),
  );
}
