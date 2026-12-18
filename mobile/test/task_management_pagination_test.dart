import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pandora_mobile/core/errors/api_failure.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/features/tasks/task_management_source.dart';
import 'package:pandora_mobile/features/tasks/task_management_table.dart';
import 'package:pandora_mobile/features/common/detail_pages.dart';
import 'package:pandora_mobile/theme/app_theme.dart';
import 'support/local_test_state.dart';

void main() {
  Future<ProviderContainer> mount(
    WidgetTester tester,
    Future<PageResult> Function(Query) load,
  ) async {
    tester.view.physicalSize = const Size(390, 844);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.resetPhysicalSize);
    addTearDown(tester.view.resetDevicePixelRatio);
    final container = testContainer(
      overrides: [
        taskManagementLoaderProvider.overrideWithValue(load),
        taskManagementOptionsProvider.overrideWithValue(
          (_) async => ['甲', '乙'],
        ),
      ],
    );
    await tester.pumpWidget(
      OwnedTestProviderScope(
        container: container,
        child: MaterialApp(theme: appTheme(), home: const TaskManagementPage()),
      ),
    );
    await tester.pumpAndSettle();
    return container;
  }

  PageResult page(int offset) => PageResult(
    [
      for (var i = offset; i < (offset + 50).clamp(0, 101); i++)
        Record(id: 't$i', title: '任务$i'),
    ],
    total: 101,
    nextCursor: offset < 100 ? '${offset + 50}' : null,
  );

  testWidgets(
    'requests only 50, jumps to final page, keeps old page on failure and retries',
    (tester) async {
      final requests = <Query>[];
      var fail = false;
      await mount(tester, (q) async {
        requests.add(q);
        if (fail) throw const ApiFailure(FailureKind.unavailable, '网络暂时不可用');
        return page(int.parse(q.cursor!));
      });
      expect(requests.length, 1);
      expect(requests.single.limit, 50);
      await tester.tap(find.text('下一页'));
      await tester.pumpAndSettle();
      expect(requests.last.cursor, '50');
      expect(find.text('任务50'), findsOneWidget);
      fail = true;
      await tester.tap(find.text('下一页'));
      await tester.pumpAndSettle();
      expect(find.text('任务50'), findsOneWidget);
      expect(find.textContaining('网络暂时不可用'), findsOneWidget);
      fail = false;
      await tester.tap(find.text('重新加载').first);
      await tester.pumpAndSettle();
      expect(find.text('任务100'), findsOneWidget);
      expect(find.text('显示 101–101 条 / 共 101 条'), findsOneWidget);
      final count = requests.length;
      await tester.tap(find.text('下一页'));
      await tester.pumpAndSettle();
      expect(requests.length, count);
      await tester.enterText(
        find.byKey(const ValueKey('task-page-number')),
        '1',
      );
      await tester.tap(find.text('跳转'));
      await tester.pumpAndSettle();
      expect(requests.last.cursor, '0');
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'search resets page, late requests and switched account cannot restore old rows',
    (tester) async {
      final delayed = Completer<PageResult>();
      final requests = <Query>[];
      final container = await mount(tester, (q) {
        requests.add(q);
        if (q.search == '旧请求') return delayed.future;
        return Future.value(
          q.search.isEmpty
              ? page(0)
              : const PageResult([Record(id: 'new', title: '新结果')], total: 1),
        );
      });
      await tester.enterText(find.byType(TextField).first, '旧请求');
      await tester.pump(const Duration(milliseconds: 350));
      await tester.enterText(find.byType(TextField).first, '新请求');
      await tester.pump(const Duration(milliseconds: 350));
      await tester.pumpAndSettle();
      expect(find.text('新结果'), findsOneWidget);
      expect(requests.last.cursor, '0');
      container.read(sessionProvider.notifier).state = const Session(
        id: 'other',
        token: 'new-token',
      );
      await tester.pumpAndSettle();
      delayed.complete(
        const PageResult([Record(id: 'secret', title: '旧账号秘密')], total: 1),
      );
      await tester.pumpAndSettle();
      expect(find.text('旧账号秘密'), findsNothing);
      expect(requests.last.search, '');
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('authorization failure clears the retained page', (tester) async {
    var denied = false;
    await mount(tester, (q) async {
      if (denied) throw const ApiFailure(FailureKind.forbidden, '授权已收回');
      return page(0);
    });
    denied = true;
    await tester.tap(find.text('下一页'));
    await tester.pumpAndSettle();
    expect(find.text('任务0'), findsNothing);
    expect(find.text('每页 50 条'), findsNothing);
    expect(find.textContaining('授权已收回'), findsOneWidget);
  });

  testWidgets(
    'customer task uses scoped read and displays no mutation actions',
    (tester) async {
      final container = testContainer(
        overrides: [
          sessionProvider.overrideWith(
            (_) => const Session(id: 'u1', role: UserRole.admin),
          ),
          scopedItemProvider.overrideWith((_, key) async {
            expect(key, ('customer-tasks', 't1', 'c1'));
            return const Record(
              id: 't1',
              title: '客户共享任务',
              ownerId: 'u1',
              fields: {
                'phase': 'DISPATCHED',
                'status': '待接收',
                'participantIds': ['u1'],
                'dispatcherId': 'u1',
                'events': [],
              },
            );
          }),
        ],
      );
      await tester.pumpWidget(
        OwnedTestProviderScope(
          container: container,
          child: MaterialApp(
            theme: appTheme(),
            home: const DetailPage(
              'tasks',
              't1',
              customerId: 'c1',
              readOnly: true,
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('客户共享任务'), findsOneWidget);
      expect(find.text('接收任务'), findsNothing);
      expect(find.byKey(const ValueKey('task-detail-pin')), findsNothing);
      expect(find.text('发布评论'), findsNothing);
      expect(tester.takeException(), isNull);
    },
  );
}
