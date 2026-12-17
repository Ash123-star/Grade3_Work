import 'package:pandora_mobile/core/errors/api_failure.dart';
import 'package:pandora_mobile/shared/paper/paper.dart';
import 'dart:async';
import 'dart:convert';
import 'dart:typed_data';
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/repositories/repository.dart';
import 'package:pandora_mobile/shared/pickers/task_label_selector.dart';

class LabelAdapter implements HttpClientAdapter {
  final requests = <RequestOptions>[];
  int status = 200;
  Completer<void>? hold;
  List<Map<String, Object>> labels = [
    {
      'id': 'db-custom-927',
      'name': '门店质量核验',
      'color': '#CFE5FF',
      'status': 'ACTIVE',
    },
    {
      'id': 'db-disabled',
      'name': '旧标签',
      'color': '#E7D4FF',
      'status': 'DISABLED',
    },
  ];

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<Uint8List>? requestStream,
    Future<void>? cancelFuture,
  ) async {
    requests.add(options);
    final waiting = hold;
    if (waiting != null) await waiting.future;
    if (options.method == 'PUT' &&
        options.path == '/task-labels/db-custom-927') {
      final body = status == 200
          ? {
              'id': 'db-custom-927',
              ...Map<String, dynamic>.from(options.data),
              'version': 8,
            }
          : {'code': 'VERSION_CONFLICT', 'message': '标签版本已变化'};
      return ResponseBody.fromString(
        jsonEncode(body),
        status,
        headers: {
          Headers.contentTypeHeader: ['application/json'],
        },
      );
    }
    if (options.path == '/task-labels' && options.method == 'POST') {
      final item = {
        'id': 'created-label',
        'name': options.data['name'] as String,
        'color': options.data['color'] as String,
        'status': 'ACTIVE',
      };
      labels.add(item);
      return ResponseBody.fromString(
        jsonEncode(item),
        200,
        headers: {
          Headers.contentTypeHeader: ['application/json'],
        },
      );
    }
    final body = options.path == '/task-labels'
        ? status == 200
              ? {'items': labels}
              : {'code': 'LABEL_ERROR', 'message': '读取失败'}
        : {'id': 'new-task', 'title': '门店核验', 'version': 1};
    return ResponseBody.fromString(
      jsonEncode(body),
      status,
      headers: {
        Headers.contentTypeHeader: ['application/json'],
      },
    );
  }

  @override
  void close({bool force = false}) {}
}

void main() {
  late LabelAdapter adapter;
  late HttpRepository repository;
  late TextEditingController controller;
  late GlobalKey<FormState> form;
  late ProviderContainer container;

  setUp(() {
    adapter = LabelAdapter();
    repository = HttpRepository('http://test.invalid/api', 'test-token');
    repository.dio.httpClientAdapter = adapter;
    controller = TextEditingController();
    form = GlobalKey<FormState>();
    container = ProviderContainer(
      overrides: [
        sessionProvider.overrideWith(
          (ref) => const Session(token: 'test-token'),
        ),
        repositoryProvider.overrideWithValue(repository),
      ],
    );
  });

  tearDown(() {
    container.dispose();
    repository.dio.close(force: true);
    controller.dispose();
  });

  Future<void> mount(WidgetTester tester) async {
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: MaterialApp(
          home: Scaffold(
            body: Form(
              key: form,
              child: TaskLabelSelector(
                controller: controller,
                historicalName: '旧标签',
              ),
            ),
          ),
        ),
      ),
    );
    await tester.pump();
  }

  testWidgets('创始人管理标签，取消不请求，确认仅移除停用项', (t) async {
    container.updateOverrides([
      sessionProvider.overrideWith(
        (r) => const Session(token: 'test-token', role: UserRole.founder),
      ),
      repositoryProvider.overrideWithValue(repository),
    ]);
    adapter.labels.first['category'] = '业务';
    adapter.labels.add({
      'id': 'keep',
      'name': '保留',
      'category': '业务',
      'color': '#FFFFFF',
      'status': 'ACTIVE',
    });
    controller.text = 'db-custom-927,keep';
    await mount(t);
    await t.pumpAndSettle();
    await t.tap(find.byKey(const ValueKey('task-label-select')));
    await t.pumpAndSettle();
    for (final step in ['管理', '停用', '取消', '停用', '确认停用']) {
      if (step == '确认停用') {
        expect(adapter.requests.where((r) => r.method == 'PUT'), isEmpty);
      }
      await t.tap(find.text(step).first);
      await t.pumpAndSettle();
    }
    expect(adapter.requests.where((r) => r.method == 'PUT'), hasLength(1));
    expect(controller.text, 'keep');
    expect(find.text('停用'), findsOneWidget);
  });
  test('停用使用原标签范围与版本，非创始人不发请求，版本冲突不重试', () async {
    const label = Record(
      id: 'db-custom-927',
      title: '门店核验',
      version: 7,
      fields: {
        'department_id': 'unit-2',
        'color': '#CFE5FF',
        'category': '业务',
        'status': 'ACTIVE',
      },
    );
    const founder = Session(role: UserRole.founder);
    await expectLater(
      repository.disableTaskLabel(label, const Session(role: UserRole.admin)),
      throwsA(
        isA<ApiFailure>().having((e) => e.kind, 'kind', FailureKind.forbidden),
      ),
    );
    expect(adapter.requests, isEmpty);
    final result = await repository.disableTaskLabel(label, founder);
    expect(result.fields['status'], 'DISABLED');
    expect(adapter.requests.single.data, {
      'name': '门店核验',
      'category': '业务',
      'color': '#CFE5FF',
      'departmentId': 'unit-2',
      'status': 'DISABLED',
      'version': 7,
    });
    adapter.status = 409;
    await expectLater(
      repository.disableTaskLabel(label, founder),
      throwsA(
        isA<ApiFailure>().having((e) => e.kind, 'kind', FailureKind.conflict),
      ),
    );
    expect(adapter.requests.length, 2);
  });
  testWidgets('窄屏拖动色盘、键盘遮挡和取消保持原选择', (t) async {
    t.view.physicalSize = const Size(320, 640);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    addTearDown(t.view.resetViewInsets);
    container.updateOverrides([
      sessionProvider.overrideWith(
        (r) => const Session(token: 'test-token', role: UserRole.founder),
      ),
      repositoryProvider.overrideWithValue(repository),
    ]);
    controller.text = 'db-custom-927';
    await mount(t);
    await t.pumpAndSettle();
    await t.tap(find.byKey(const ValueKey('task-label-add')));
    await t.pumpAndSettle();
    await t.enterText(find.byKey(const ValueKey('task-label-name')), '   ');
    await t.pumpAndSettle();
    await t.tap(find.text('保存并选中'));
    await t.pumpAndSettle();
    expect(find.text('请输入标签名称'), findsOneWidget);
    await t.tap(find.text('自定义颜色 ＋'));
    await t.pumpAndSettle();
    final plane = find.byKey(const ValueKey('palette:饱和度和明度'));
    await t.ensureVisible(plane);
    await t.pumpAndSettle();
    await t.drag(plane, const Offset(60, 20));
    await t.pumpAndSettle();
    final hex = find.byKey(const ValueKey('palette-hex'));
    final edit = t.widget<TextField>(hex).controller!;
    expect(edit.text, isNot('#CFE5FF'));
    final prev = edit.text;
    final hue = find.byKey(const ValueKey('palette:色相'));
    await t.ensureVisible(hue);
    await t.pumpAndSettle();
    await t.tap(hue);
    await t.pumpAndSettle();
    expect(edit.text, isNot(prev));
    t.view.viewInsets = const FakeViewPadding(bottom: 280);
    await t.pumpAndSettle();
    expect(t.getBottomRight(find.text('保存并选中')).dy, lessThan(360));
    await t.tap(find.text('取消'));
    await t.pumpAndSettle();
    expect(controller.text, 'db-custom-927');
    expect(adapter.requests.where((r) => r.method == 'POST'), isEmpty);
    expect(t.takeException(), isNull);
  });
  testWidgets('founder creates a label without losing existing selections', (
    t,
  ) async {
    container.updateOverrides([
      sessionProvider.overrideWith(
        (r) => const Session(token: 'test-token', role: UserRole.founder),
      ),
      repositoryProvider.overrideWithValue(repository),
    ]);
    controller.text = 'db-custom-927';
    await mount(t);
    await t.pumpAndSettle();
    await t.tap(find.byKey(const ValueKey('task-label-add')));
    await t.pumpAndSettle();
    await t.enterText(find.byType(TextField), '本周巡检');
    await t.pumpAndSettle();
    await t.tap(find.byKey(const ValueKey('palette:薄荷')));
    await t.pumpAndSettle();
    await t.tap(find.text('自定义颜色 ＋'));
    await t.pumpAndSettle();
    final hex = find.byKey(const ValueKey('palette-hex'));
    expect(t.widget<TextField>(hex).controller!.text, '#C4E6CE');
    await t.enterText(hex, '#XX');
    await t.pumpAndSettle();
    await t.tap(find.text('保存并选中'));
    await t.pumpAndSettle();
    expect(adapter.requests.where((r) => r.method == 'POST'), isEmpty);
    await t.enterText(hex, '#4b735f');
    await t.pumpAndSettle();
    await t.tap(find.text('保存并选中'));
    await t.pumpAndSettle();
    expect(controller.text, 'db-custom-927,created-label');
    expect(
      adapter.requests.singleWhere((r) => r.method == 'POST').data['color'],
      '#4B735F',
    );
    expect(form.currentState!.validate(), isTrue);
    expect(
      adapter.requests.where((r) => r.method == 'POST').single.data['name'],
      '本周巡检',
    );
  });
  testWidgets(
    'reads real catalog, supports zero or multiple selections and submits database IDs',
    (t) async {
      await mount(t);
      await t.pumpAndSettle();
      expect(find.byKey(const ValueKey('task-label-add')), findsNothing);
      expect(adapter.requests.single.path, '/task-labels');
      expect(
        adapter.requests.single.headers['Authorization'],
        'Bearer test-token',
      );
      await t.tap(find.byKey(const ValueKey('task-label-select')));
      await t.pumpAndSettle();
      expect(find.text('旧标签'), findsNothing);
      expect(find.text('重要'), findsNothing);
      expect(find.text('管理'), findsNothing);
      final option = find.byKey(
        const ValueKey('task-label-option:db-custom-927'),
      );
      expect(t.widget<PaperFilter>(option).selected, isFalse);
      expect(t.widget<PaperFilter>(option).tint, const Color(0xFFCFE5FF));
      await t.tap(find.text('门店质量核验'));
      await t.pumpAndSettle();
      expect(t.widget<PaperFilter>(option).selected, isTrue);
      expect(t.widget<PaperFilter>(option).tint, const Color(0xFFCFE5FF));
      await t.pumpAndSettle();
      await t.tap(find.text('确定'));
      await t.pumpAndSettle();
      expect(controller.text, 'db-custom-927');
      expect(form.currentState!.validate(), isTrue);
      await t.runAsync(
        () => repository.execute(
          'tasks',
          Command('create', {
            'title': '门店核验',
            'participantIds': ['member-1'],
            'labelIds': [controller.text],
            'startAt': '2026-11-02T09:00:00+08:00',
            'deadline': '2026-11-03T18:00:00+08:00',
          }, idempotencyKey: 'label-contract'),
        ),
      );
      final post = adapter.requests.last;
      expect(post.path, '/tasks');
      expect(post.data['labelIds'], ['db-custom-927']);
    },
  );

  testWidgets('loading catalog still permits an optional zero-label task', (
    t,
  ) async {
    adapter.hold = Completer<void>();
    await mount(t);
    expect(find.text('正在加载标签…'), findsOneWidget);
    expect(form.currentState!.validate(), isTrue);
    adapter.hold!.complete();
    await t.pumpAndSettle();
    expect(find.text('选择标签'), findsOneWidget);
  });

  testWidgets(
    'failed catalog offers retry and still permits an optional zero-label task',
    (t) async {
      adapter.status = 400;
      await mount(t);
      await t.pumpAndSettle();
      expect(find.text('标签加载失败，请重试'), findsOneWidget);
      expect(form.currentState!.validate(), isTrue);
      expect(find.text('重要'), findsNothing);
      adapter.status = 200;
      await t.tap(find.text('重新加载标签'));
      await t.pumpAndSettle();
      expect(find.text('选择标签'), findsOneWidget);
      expect(adapter.requests.length, 2);
    },
  );

  testWidgets(
    'empty catalog permits an optional zero-label task and permits refresh',
    (t) async {
      adapter.labels.clear();
      await mount(t);
      await t.pumpAndSettle();
      expect(find.text('选择标签'), findsOneWidget);
      expect(form.currentState!.validate(), isTrue);
      expect(find.text('刷新标签'), findsOneWidget);
    },
  );

  testWidgets(
    'async editing backfill shows valid label; disabled ID requires replacement',
    (t) async {
      await mount(t);
      await t.pumpAndSettle();
      controller.text = 'db-custom-927';
      await t.pumpAndSettle();
      expect(find.text('门店质量核验'), findsOneWidget);
      expect(form.currentState!.validate(), isTrue);
      controller.text = 'db-disabled';
      await t.pumpAndSettle();
      expect(find.textContaining('原标签：旧标签'), findsOneWidget);
      expect(form.currentState!.validate(), isFalse);
    },
  );

  testWidgets('catalog refresh invalidates an unavailable selected label', (
    t,
  ) async {
    controller.text = 'db-custom-927';
    await mount(t);
    await t.pumpAndSettle();
    expect(form.currentState!.validate(), isTrue);
    adapter.labels.clear();
    container.invalidate(recordsProvider('task-labels'));
    await t.pump();
    await t.pump(const Duration(milliseconds: 100));
    await t.pumpAndSettle();
    expect(form.currentState!.validate(), isFalse);
    expect(find.byKey(const ValueKey('task-label-selected')), findsNothing);
  });

  testWidgets(
    'multiple labels retain selected IDs in a stable transport value',
    (t) async {
      adapter.labels.add({
        'id': 'db-second',
        'name': '第二标签',
        'color': '#FFDDAA',
        'status': 'ACTIVE',
      });
      await mount(t);
      await t.pumpAndSettle();
      await t.tap(find.byKey(const ValueKey('task-label-select')));
      await t.pumpAndSettle();
      await t.tap(find.text('门店质量核验'));
      await t.tap(find.text('第二标签'));
      await t.tap(find.text('确定'));
      await t.pumpAndSettle();
      expect(controller.text.split(','), ['db-custom-927', 'db-second']);
      expect(form.currentState!.validate(), isTrue);
    },
  );
}
