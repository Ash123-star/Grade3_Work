import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pandora_mobile/core/config.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/repositories/repository.dart';
import 'package:pandora_mobile/mock/crm_demo_store.dart';
import 'package:pandora_mobile/features/crm/crm_live_api.dart';
import 'package:pandora_mobile/routing/app_router.dart';
import 'package:pandora_mobile/theme/app_theme.dart';

void main() {
  testWidgets('正式构建注册客户目录，遵守登录和待确认限制，不解析本地客户数据', (tester) async {
    final repository = HttpRepository('https://fixture.invalid/api', 'token');
    repository.dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (r, h) => h.resolve(
          Response(
            requestOptions: r,
            data: r.path == '/customers/followup-plans'
                ? []
                : {'items': [], 'total': 0},
            statusCode: 200,
          ),
        ),
      ),
    );
    final container = ProviderContainer(
      overrides: [
        crmDemoProvider.overrideWith((ref) => throw StateError('正式入口不可加载本地数据')),
        httpRepositoryProvider.overrideWithValue(repository),
      ],
    );
    addTearDown(container.dispose);
    final session = container.read(sessionProvider.notifier);
    final router = container.read(routerProvider);
    void routeToDirectory(Session identity) {
      session.state = identity;
      router.go('/crm/customers');
    }

    routeToDirectory(const Session(active: false));
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: MaterialApp.router(theme: appTheme(), routerConfig: router),
      ),
    );
    await tester.pumpAndSettle();
    expect(router.routeInformationProvider.value.uri.path, '/auth/login');
    expect(find.text('申请加入'), findsNothing);
    router.go('/auth/register');
    await tester.pumpAndSettle();
    expect(router.routeInformationProvider.value.uri.path, '/auth/login');
    routeToDirectory(
      const Session(active: false, status: 'PENDING', token: 'fixture-token'),
    );
    await tester.pumpAndSettle();
    expect(router.routeInformationProvider.value.uri.path, '/auth/pending');
    routeToDirectory(const Session(token: 'fixture-token'));
    await tester.pumpAndSettle();
    expect(router.routeInformationProvider.value.uri.path, '/crm/customers');
    expect(find.text('暂无已分享的客户资料，可联系创始人分享'), findsOneWidget);
    expect(find.text('＋ 新增客户'), findsNothing);
    expect(find.text('林小满'), findsNothing);
    expect(tester.takeException(), isNull);
  }, skip: AppConfig.mock);

  testWidgets('正式客户档案查重、保留重试键、处理冲突和服务端失权', (tester) async {
    final repository = HttpRepository('https://fixture.invalid/api', 'token');
    final fixture = _CustomerFixture();
    repository.dio.interceptors.add(
      InterceptorsWrapper(onRequest: fixture.handle),
    );
    final container = ProviderContainer(
      overrides: [httpRepositoryProvider.overrideWithValue(repository)],
    );
    addTearDown(container.dispose);
    container.read(sessionProvider.notifier).state = const Session(
      id: 'admin',
      role: UserRole.founder,
      token: 'token',
    );
    final router = container.read(routerProvider)..go('/crm/customers');
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: MaterialApp.router(theme: appTheme(), routerConfig: router),
      ),
    );
    await tester.pumpAndSettle();
    Future<void> tap(String label) async {
      final finder = find.text(label);
      if (finder.hitTestable().evaluate().isEmpty) {
        FocusManager.instance.primaryFocus?.unfocus();
        await tester.pumpAndSettle();
        await Scrollable.ensureVisible(
          tester.element(finder.last),
          alignment: 0.5,
        );
        await tester.pumpAndSettle();
      }
      await tester.tap(finder.hitTestable().last);
      await tester.pumpAndSettle();
    }

    await tap('新增客户');
    await tap('企业客户');
    await tester.enterText(find.widgetWithText(TextFormField, '客户名称'), '山海工作室');
    await tester.enterText(
      find.widgetWithText(TextFormField, '微信号'),
      'company-wx',
    );
    FocusManager.instance.primaryFocus?.unfocus();
    await tester.pumpAndSettle();
    await tap('新增联系人');
    await tester.enterText(find.widgetWithText(TextFormField, '联系人姓名'), '王联系人');
    await tap('保存');
    await tap('保存档案');
    await tap('取消');
    expect(fixture.creates, hasLength(1));
    expect(find.text('王联系人'), findsOneWidget);
    await tap('保存档案');
    await tap('仍然建档');
    expect(find.text('新增客户'), findsOneWidget);
    await tap('保存档案');
    expect(fixture.creates, hasLength(4));
    expect(fixture.creates.take(2).toSet(), hasLength(1));
    expect(fixture.creates.skip(2).toSet(), hasLength(1));
    expect(fixture.creates.first, isNot(fixture.creates.last));
    expect(fixture.customer?['wechat'], 'company-wx');
    expect(find.text('王联系人'), findsOneWidget);

    await tap('编辑档案');
    await tester.enterText(
      find.widgetWithText(TextFormField, '客户名称'),
      '未保存的名称',
    );
    await tap('王联系人');
    await tester.enterText(find.widgetWithText(TextFormField, '职务'), '采购');
    await tap('保存');
    await tap('保存档案');
    expect(find.text('档案版本已变化，请读取新版并核对修改。'), findsOneWidget);
    expect(find.text('未保存的名称'), findsOneWidget);
    await tap('读取新版');
    expect(find.textContaining('新版：新版工作室'), findsOneWidget);
    expect(find.text('新联系人'), findsOneWidget);
    expect(fixture.versions, [1]);
    await tap('已核对，继续编辑');
    await tap('保存档案');
    expect(fixture.versions, [1, 2]);
    expect(fixture.customer!['name'], '未保存的名称');
    expect(fixture.customer!['wechat'], 'new-wx');
    final contacts = fixture.customer!['contacts'] as List;
    expect(contacts.map((c) => c['id']), ['new-contact', 'original-contact']);
    expect(contacts.last['role'], '采购');
    expect(contacts.last['phone'], '10086');

    expect(find.text('会员权益'), findsWidgets);
    expect(find.text('核销一次'), findsNothing);
    expect(fixture.redemptions, isEmpty);

    for (final label in ['业务', '任务', '登记客户参与', '商城订单', '登记线下业务']) {
      expect(find.text(label), findsNothing);
    }
    await tap('客户资料');
    await tap('编辑档案');
    await tester.enterText(find.widgetWithText(TextFormField, '客户名称'), '拒绝保存');
    fixture.denied = true;
    await tap('保存档案');
    expect(find.text('拒绝保存'), findsNothing);
    expect(find.text('保存档案'), findsNothing);
    final deniedRead = expectLater(
      container.read(liveCrmApiProvider).customers(0, '', ''),
      throwsA(isA<Exception>()),
    );
    await tester.pumpAndSettle();
    await deniedRead;
    expect(find.text('无权访问客户目录'), findsOneWidget);
    expect(find.text('CNY 50.00'), findsNothing);
    expect(tester.takeException(), isNull);
  }, skip: AppConfig.mock);

  testWidgets('客户目录紧凑列表不使用旧VIP标签，保留筛选并移除员工视角', (tester) async {
    await tester.binding.setSurfaceSize(const Size(390, 844));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    final queries = <Map<String, dynamic>>[];
    final repository = HttpRepository('https://fixture.invalid/api', 'token');
    repository.dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (req, handler) {
          if (req.path == '/customers/followup-plans') {
            return handler.resolve(
              Response(requestOptions: req, statusCode: 200, data: []),
            );
          }
          if (req.path == '/customers') {
            queries.add(Map<String, dynamic>.from(req.queryParameters));
            final silent = req.queryParameters['silentDays'] == '30';
            return handler.resolve(
              Response(
                requestOptions: req,
                statusCode: 200,
                data: {
                  'items': silent
                      ? <Map<String, dynamic>>[]
                      : [
                          {
                            'id': 'c1',
                            'name': '星澜新能源',
                            'kind': 'ENTERPRISE',
                            'tier': 'VIP',
                            'lifecycleStage': 'ACTIVE_CUSTOMER',
                            'industry': '新能源装备',
                            'ownerName': '林致远',
                            'tags': ['重点客户'],
                          },
                          {'id': 'c2', 'name': '仅授权客户'},
                        ],
                  'total': silent ? 0 : 2,
                },
              ),
            );
          }
          if (req.path == '/offline-deliveries/employees') {
            return handler.resolve(
              Response(
                requestOptions: req,
                statusCode: 200,
                data: {
                  'items': [
                    {'id': 'e1', 'name': '林致远', 'status': 'ACTIVE'},
                  ],
                  'total': 1,
                },
              ),
            );
          }
          return handler.resolve(
            Response(requestOptions: req, statusCode: 200, data: {'items': []}),
          );
        },
      ),
    );
    final container = ProviderContainer(
      overrides: [httpRepositoryProvider.overrideWithValue(repository)],
    );
    addTearDown(container.dispose);
    container.read(sessionProvider.notifier).state = const Session(
      id: 'admin-1',
      role: UserRole.admin,
      token: 'token',
    );
    final router = container.read(routerProvider)..go('/crm/customers');
    await tester.pumpWidget(
      UncontrolledProviderScope(
        container: container,
        child: MaterialApp.router(theme: appTheme(), routerConfig: router),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('星澜新能源'), findsOneWidget);
    expect(find.text('VIP客户'), findsNothing);
    expect(find.text('跟进日程'), findsNothing);
    expect(find.text('企业客户 · 新能源装备'), findsOneWidget);
    expect(find.text('今日跟进'), findsOneWidget);
    expect(find.text('仅授权客户'), findsOneWidget);
    expect(find.text('部分授权'), findsOneWidget);
    expect(find.text('仅显示已分享的内容'), findsOneWidget);
    expect(find.bySemanticsLabel('导出可见客户'), findsOneWidget);
    expect(find.text('申请访问客户'), findsOneWidget);

    await tester.tap(find.text('筛选'));
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('30天'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('30天'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('应用筛选'));
    await tester.pumpAndSettle();

    expect(queries.last['silentDays'], '30');
    expect(find.text('未跟进 ≥ 30天'), findsOneWidget);
    expect(find.text('没有找到匹配客户'), findsOneWidget);

    await tester.tap(find.text('清除筛选').first);
    await tester.pumpAndSettle();
    expect(find.text('星澜新能源'), findsOneWidget);

    expect(find.text('员工视角'), findsNothing);
    expect(find.text('林致远'), findsNothing);
    expect(tester.takeException(), isNull);
  }, skip: AppConfig.mock);
}

class _CustomerFixture {
  final creates = <String>[];
  final versions = <int>[];
  final redemptions = <Map<String, dynamic>>[];
  Map<String, dynamic>? customer;
  bool denied = false;

  void handle(RequestOptions req, RequestInterceptorHandler handler) {
    void answer(Object data, [int status = 200]) => handler.resolve(
      Response(requestOptions: req, statusCode: status, data: data),
    );
    void fail(int status, String code) => handler.reject(
      DioException.badResponse(
        statusCode: status,
        requestOptions: req,
        response: Response(
          statusCode: status,
          requestOptions: req,
          data: {'code': code, 'message': '请求未完成'},
        ),
      ),
    );
    switch ((req.method, req.path)) {
      case ('GET', '/customers/followup-plans'):
        answer([]);
      case ('GET', '/customers'):
        if (denied) {
          fail(403, 'FORBIDDEN');
          return;
        }
        answer({
          'items': [?customer],
          'total': customer == null ? 0 : 1,
        });
      case ('POST', '/customers'):
        final body = req.data as Map<String, dynamic>;
        creates.add(req.headers['Idempotency-Key'] as String);
        if (body['confirmDuplicate'] != true) {
          fail(409, 'CUSTOMER_POSSIBLE_DUPLICATE');
        } else if (creates.length == 3) {
          fail(503, 'UNAVAILABLE');
        } else {
          customer = {
            ...body,
            'contacts': [
              for (final c in body['contacts'])
                {...c as Map<String, dynamic>, 'id': 'original-contact'},
            ],
            'id': 'company',
            'status': 'ACTIVE',
            'version': 1,
          };
          answer(customer!, 201);
        }
      case ('GET', '/customers/company'):
        if (denied) {
          fail(404, 'NOT_FOUND');
          return;
        }
        answer({
          'customer': customer,
          'canEditProfile': true,
          'membership': {'mallMemberId': 'member'},
          'benefits': [
            {
              'id': 'trial',
              'name': '体验权益',
              'kind': 'OTHER',
              'status': 'ACTIVE',
              'validFrom': '2000-01-01',
              'validTo': '2099-12-31',
              'maxUses': 1,
            },
          ],
          'progress': [],
        });
      case ('PUT', '/customers/company'):
        if (denied) {
          fail(403, 'FORBIDDEN');
          return;
        }
        final body = req.data as Map<String, dynamic>;
        versions.add(body['version'] as int);
        if (versions.length == 1) {
          customer = {
            ...customer!,
            'name': '新版工作室',
            'version': 2,
            'wechat': 'new-wx',
            'contacts': [
              {'id': 'new-contact', 'name': '新联系人'},
              {
                ...customer!['contacts'][0] as Map<String, dynamic>,
                'phone': '10086',
              },
            ],
          };
          fail(409, 'VERSION_CONFLICT');
        } else {
          customer = {...customer!, ...body, 'version': 3};
          answer(customer!);
        }
      case ('GET', '/customers/company/benefits/trial/redemptions'):
        answer(redemptions);
      case ('POST', '/customers/company/benefits/trial/redemptions'):
        if (req.headers['Idempotency-Key'] == null || redemptions.isNotEmpty) {
          fail(409, 'BENEFIT_UNAVAILABLE');
        } else {
          final row = {
            ...req.data as Map<String, dynamic>,
            'redeemedAt': '2026-11-27T03:00:00Z',
          };
          redemptions.add(row);
          answer(row, 201);
        }
      default:
        fail(500, 'UNEXPECTED_FIXTURE_REQUEST');
    }
  }
}
