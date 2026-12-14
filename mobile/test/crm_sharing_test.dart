import 'support/test_fonts.dart';
import 'dart:async';
import 'dart:io';
import 'dart:ui' as ui;
import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pandora_mobile/core/state/providers.dart';
import 'package:pandora_mobile/data/models/models.dart';
import 'package:pandora_mobile/data/models/attachments.dart';
import 'package:pandora_mobile/data/repositories/repository.dart';
import 'package:pandora_mobile/features/crm/crm_live_api.dart';
import 'package:pandora_mobile/features/crm/crm_live_workspace.dart';
import 'package:pandora_mobile/shared/widgets/attachment_widgets.dart';
import 'package:pandora_mobile/theme/app_theme.dart';
import 'support/flutter_sdk_assets.dart';

const evidence = String.fromEnvironment('CRM_SCREENSHOTS');
Future<void> capture(WidgetTester tester, String name) async {
  if (evidence.isEmpty) return;
  final boundary = tester.renderObject<RenderRepaintBoundary>(
    find.byKey(const ValueKey('crm-evidence')),
  );
  await tester.runAsync(() async {
    final image = await boundary.toImage(pixelRatio: 2);
    final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
    Directory(evidence).createSync(recursive: true);
    File('$evidence/$name.png').writeAsBytesSync(bytes!.buffer.asUint8List());
    image.dispose();
  });
}

Future<void> tap(WidgetTester tester, String label) async {
  final target = find.text(label).last;
  await tester.ensureVisible(target);
  await tester.pumpAndSettle();
  await tester.tap(target);
  await tester.pumpAndSettle();
}

Future<void> fill(WidgetTester tester, String label, String value) async {
  final field = find.widgetWithText(TextField, label);
  await tester.ensureVisible(field);
  await tester.enterText(field, value);
  tester.testTextInput.hide();
  await tester.pumpAndSettle();
}

class _Fixture {
  _Fixture({this.founder = false, this.editable = false});
  final bool founder;
  final bool editable;
  int version = 1, uploads = 0;
  bool failUpload = true, failSubmit = true, failGrant = false;
  bool failEntry = false;
  bool changeConflict = false, loseField = false;
  Map<String, dynamic>? memberValue;
  bool historyOnly = false;
  Map<String, dynamic>? legacyMember;
  Map<String, dynamic>? participationRecord;
  final debitKeys = <String>[];
  Map<String, String> deliveryQuery = const {};
  String serverWechat = 'old-wx';
  List<String>? editableOverride;
  final changeKeys = <String>[];
  final entryKeys = <String>[];
  final submitKeys = <String>[];
  final grantWrites = <Map<String, dynamic>>[];
  final receipts = <String, int>{};
  final shareKeys = <String>[];
  bool loseReceipt = false, expired = false, canAppend = true;
  int? lifetimeSeconds;
  Map<String, dynamic>? accessRequest;
  Map<String, dynamic>? savedProfile;
  final permissions = <String, Set<String>>{
    'p1': {'field:phone'},
  };
  final entries = <Map<String, dynamic>>[];
  final progress = <Map<String, dynamic>>[];
  final pending = <Map<String, dynamic>>[];
  Map<String, dynamic>? changeRequest;
  String? changeKey;
  bool withdrawn = false;
  final profile = <String, dynamic>{'id': 'c', 'name': '山海客户'};
  void handle(RequestOptions r, RequestInterceptorHandler h) {
    void ok(dynamic data, [int status = 200]) =>
        h.resolve(Response(requestOptions: r, statusCode: status, data: data));
    void fail(int status, String code) => h.reject(
      DioException.badResponse(
        statusCode: status,
        requestOptions: r,
        response: Response(
          requestOptions: r,
          statusCode: status,
          data: {'code': code, 'message': '暂时未完成，请重试'},
        ),
      ),
    );
    switch ((r.method, r.path)) {
      case ('GET', '/customers'):
        ok({
          'items': [profile],
          'total': 1,
        });
      case ('GET', '/customers/discovery'):
        ok({
          'items': [
            {'id': 'unshared', 'name': '未分享客户'},
          ],
          'total': 1,
        });
      case ('POST', '/customers/unshared/access-requests'):
        accessRequest = Map<String, dynamic>.from(r.data as Map);
        ok({'reviewId': 'read-review', 'reviewerConfigured': false}, 202);
      case ('PUT', '/customers/c'):
        if (r.data['version'] != version) {
          fail(409, 'VERSION_CONFLICT');
          return;
        }
        savedProfile = Map<String, dynamic>.from(r.data as Map);
        ok({'id': 'c', 'version': ++version});
      case ('GET', '/customers/c'):
        if (expired) {
          fail(404, 'NOT_FOUND');
          return;
        }
        ok({
          'customer': {
            ...profile,
            if (editable && (editableOverride?.contains('wechat') ?? true))
              'wechat': serverWechat,
            if (founder) ...{
              'kind': 'INDIVIDUAL',
              'phone': '13800000000',
              'status': 'ACTIVE',
              'version': version,
            },
          },
          if (founder) 'membership': legacyMember,
          'canEditProfile': founder,
          if (founder) 'benefits': [],
          if (historyOnly) ...{
            'memberValueEnabled': true,
            'canReadMemberHistory': true,
          },
          if (memberValue != null) ...{
            'memberValueEnabled': true,
            'memberValue': memberValue,
          },
          'entries': entries,
          'progress': progress,
          'pendingProgress': pending,
          'expectedVersion': version,
          'editableFields': editableOverride ?? (editable ? ['wechat'] : []),
          'canAppendProgress': canAppend,
          'editableEntryIds': [],
          'editableContactIds': [if (profile.containsKey('contacts')) 'c1'],
          if (lifetimeSeconds != null) ...{
            'accessCheckedAt': '2026-12-06T00:00:00Z',
            'nextAccessChangeAt': DateTime.utc(
              2026,
              12,
              6,
            ).add(Duration(seconds: lifetimeSeconds!)).toIso8601String(),
          },
        });
      case ('GET', '/commerce/member-value/c/entries'):
        if (!historyOnly || expired) {
          fail(403, 'FORBIDDEN');
          return;
        }
        ok([
          {
            'id': 'history-01',
            'kind': 'DEBIT',
            'amount': '500.00',
            'detail': {'content': '履约记录'},
          },
        ]);
      case ('POST', '/commerce/member-value/c/debits'):
        debitKeys.add(r.headers['Idempotency-Key'] as String);
        if (debitKeys.length == 1) {
          fail(503, 'TRY_AGAIN');
          return;
        }
        memberValue!['balance'] = '7500.00';
        memberValue!['used'] = '2500.00';
        ok({'id': 'debit-test', 'balance': '7500.00'});
      case ('GET', '/offline-deliveries'):
        deliveryQuery = {
          for (final e in r.queryParameters.entries) e.key: '${e.value}',
        };
        ok({
          'items': [if (participationRecord != null) participationRecord],
          'total': participationRecord == null ? 0 : 1,
        });
      case ('GET', '/offline-deliveries/participation'):
        ok({
          ...participationRecord!,
          if (changeRequest != null && !withdrawn)
            'pendingReview': {
              'id': 'review',
              'kind': 'CUSTOMER',
              'action': 'EDIT',
              'canWithdraw': true,
              'canOpen': true,
            },
        });
      case ('POST', '/customers/c/change-requests'):
        changeKey = r.headers['Idempotency-Key'] as String?;
        changeKeys.add(changeKey!);
        if (changeConflict) {
          changeConflict = false;
          version++;
          serverWechat = 'server-wx';
          profile['note'] = '同事刚更新的备注';
          if (profile['contacts'] case final List contacts) {
            profile['contacts'] = contacts.reversed
                .map(
                  (c) => <String, dynamic>{
                    ...c as Map<String, dynamic>,
                    'note': '最新备注',
                  },
                )
                .toList();
          }
          if (loseField) editableOverride = ['note'];
          fail(409, 'VERSION_CONFLICT');
          return;
        }
        changeRequest = Map<String, dynamic>.from(r.data as Map);
        ok({'reviewId': 'review', 'status': 'PENDING'}, 202);
      case ('GET', '/customers/c/change-requests'):
        ok([
          if (changeRequest != null)
            {
              'id': 'review',
              'reason': changeRequest!['reason'],
              'status': withdrawn ? 'SUPERSEDED' : 'PENDING',
            },
        ]);
      case ('POST', '/reviews/review/withdraw-customer'):
        withdrawn = true;
        ok({'id': 'review', 'status': 'SUPERSEDED'});
      case ('POST', '/customers/c/entries'):
        entryKeys.add(r.headers['Idempotency-Key'] as String);
        if (entries.isNotEmpty) {
          ok(entries.last, 201);
          return;
        }
        entries.add({
          ...r.data as Map<String, dynamic>,
          'id': 'e',
          'version': 1,
        });
        version++;
        if (failEntry) {
          failEntry = false;
          fail(503, 'UNAVAILABLE');
          return;
        }
        ok(entries.last, 201);
      case ('GET', '/customers/c/grants'):
        ok([
          for (final user in permissions.entries)
            for (final key in user.value)
              {
                'recipientId': user.key,
                'recipientName': user.key == 'p1' ? '陈同事' : '王同事',
                'recipientStatus': 'ACTIVE',
                'resource': key,
              },
        ]);
      case ('GET', '/organization/people'):
        ok({
          'items': [
            {
              'id': 'user',
              'name': '本人',
              'status': 'ACTIVE',
              'departmentName': '运营部',
              'teamName': '客户一组',
            },
            {
              'id': 'p1',
              'name': '陈同事',
              'positionLabel': '资深顾问',
              'status': 'ACTIVE',
              'role': 'EMPLOYEE',
              'departmentName': '市场部',
              'teamName': '客户一组',
            },
            {
              'id': 'p2',
              'name': '王同事',
              'status': 'ACTIVE',
              'role': 'EMPLOYEE',
              'departmentName': '技术部',
              'teamName': '客户一组',
            },
          ],
          'total': 2,
        });
      case ('GET', '/customers/c/sharing'):
        ok(grantWrites);
      case ('POST', '/customers/c/sharing'):
        final body = Map<String, dynamic>.from(r.data as Map);
        final key = r.headers['Idempotency-Key'] as String;
        shareKeys.add(key);
        if (receipts.containsKey(key)) {
          ok({'version': receipts[key]});
          return;
        }
        if (failGrant) {
          failGrant = false;
          version++;
          fail(409, 'VERSION_CONFLICT');
          return;
        }
        if (body['version'] != version) {
          fail(409, 'VERSION_CONFLICT');
          return;
        }
        grantWrites.add(body);
        receipts[key] = ++version;
        if (loseReceipt) {
          loseReceipt = false;
          fail(503, 'UNAVAILABLE');
          return;
        }
        ok({'version': version});
      case ('POST', '/attachments'):
        uploads++;
        if (failUpload) {
          failUpload = false;
          fail(503, 'UNAVAILABLE');
          return;
        }
        ok({'id': 'file', 'filename': 'proof.txt', 'size': 5});
      case ('POST', '/customers/c/progress'):
        submitKeys.add(r.headers['Idempotency-Key'] as String);
        if (failSubmit) {
          failSubmit = false;
          fail(503, 'UNAVAILABLE');
          return;
        }
        pending.add({
          ...r.data as Map<String, dynamic>,
          'reviewId': 'review',
          'status': 'PENDING',
          'actorName': '本人',
          'reviewerName': '王经理',
          'id': 'prg',
          'createdAt': '2026-11-28T00:00:00Z',
          'attachments': [
            {'id': 'file', 'filename': 'proof.txt', 'size': 5},
          ],
        });
        ok({
          'status': 'PENDING_REVIEW',
          'reviewId': 'review',
          'reviewerName': '王经理',
        }, 202);
      case ('GET', '/attachments/file'):
        h.resolve(
          Response(
            requestOptions: r,
            statusCode: 200,
            data: Uint8List.fromList('proof'.codeUnits),
            headers: Headers.fromMap({
              'content-disposition': ['attachment; filename="proof.txt"'],
            }),
          ),
        );
      default:
        fail(500, 'UNEXPECTED');
    }
  }
}

Future<ProviderContainer> _mount(
  WidgetTester tester,
  _Fixture fixture, {
  double width = 390,
  double scale = 1,
  Future<void> Function()? whilePicking,
  Widget home = const LiveCrmWorkspace(),
}) async {
  await tester.binding.setSurfaceSize(Size(width, 844));
  addTearDown(() => tester.binding.setSurfaceSize(null));
  final repository = HttpRepository('https://fixture.invalid/api', 'token');
  repository.dio.interceptors.add(
    InterceptorsWrapper(onRequest: fixture.handle),
  );
  final container = ProviderContainer(
    overrides: [
      httpRepositoryProvider.overrideWithValue(repository),
      repositoryProvider.overrideWithValue(repository),
      attachmentPickerProvider.overrideWithValue((_) async {
        await whilePicking?.call();
        return [
          SelectedAttachment(
            'proof.txt',
            Uint8List.fromList('proof'.codeUnits),
          ),
        ];
      }),
      attachmentSaverProvider.overrideWithValue((_, _) async => 'saved'),
    ],
  );
  addTearDown(container.dispose);
  container.read(sessionProvider.notifier).state = Session(
    id: 'user',
    token: 'token',
    role: fixture.founder ? UserRole.founder : UserRole.employee,
  );
  await tester.pumpWidget(
    UncontrolledProviderScope(
      container: container,
      child: MaterialApp(
        theme: appTheme(),
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(
            context,
          ).copyWith(textScaler: TextScaler.linear(scale)),
          child: RepaintBoundary(
            key: const ValueKey('crm-evidence'),
            child: child!,
          ),
        ),
        home: home,
      ),
    ),
  );
  await tester.pumpAndSettle();
  return container;
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUpAll(() async {
    if (evidence.isNotEmpty) {
      await (FontLoader('Roboto')..addFont(
            Future.value(
              ByteData.sublistView(File(systemUiFontPath).readAsBytesSync()),
            ),
          ))
          .load();
      await loadOptionalTestFonts(const ['TuantuanDisplay']);
      await (FontLoader('MaterialIcons')..addFont(
            Future.value(
              ByteData.sublistView(
                File(materialIconsFontPath).readAsBytesSync(),
              ),
            ),
          ))
          .load();
    }
  });
  test('人员列表按100条拉取、跨页去重，遇停滞不返回残缺名单', () async {
    final dio = Dio();
    var stalled = false;
    dio.interceptors.add(
      InterceptorsWrapper(
        onRequest: (r, h) {
          final start = r.queryParameters['cursor'] as int;
          expect(r.queryParameters['limit'], 100);
          h.resolve(
            Response(
              requestOptions: r,
              statusCode: 200,
              data: {
                'total': 500,
                'nextCursor': stalled ? start : start + 100,
                'items': [
                  for (var i = start; i < start + 100; i++)
                    {'id': '${i == 100 ? 99 : i}', 'name': '顾问$i'},
                ],
              },
            ),
          );
        },
      ),
    );
    final api = LiveCrmApi(dio);
    final people = await api.allPeople();
    expect(people, hasLength(499));
    expect(people.last['name'], '顾问499');
    stalled = true;
    await expectLater(api.allEmployees(), throwsA(isA<Exception>()));
  });

  testWidgets('旧会员仅回读，不展示等级或移动绑定入口', (tester) async {
    final fixture = _Fixture(founder: true)
      ..legacyMember = {
        'mallMemberId': 'legacy-member',
        'level': '金卡',
        'status': 'ACTIVE',
      };
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '会员');
    expect(find.text('legacy-member'), findsOneWidget);
    expect(find.text('会员等级'), findsNothing);
    expect(find.text('绑定会员'), findsNothing);
    expect(find.text('编辑会员'), findsNothing);
  });
  testWidgets('只授流水不显示账户余额或扣款入口，到期清空记录', (tester) async {
    final fixture = _Fixture()
      ..historyOnly = true
      ..lifetimeSeconds = 5;
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '会员');
    expect(find.text('履约记录'), findsOneWidget);
    expect(find.text('可用余额（元）'), findsNothing);
    expect(find.text('登记权益消费'), findsNothing);
    fixture.expired = true;
    await tester.pump(const Duration(seconds: 6));
    await tester.pumpAndSettle();
    expect(find.text('履约记录'), findsNothing);
  });
  for (final canDebit in [false, true]) {
    testWidgets('会员期限结束，消费权限 $canDebit，扣款重试不换键', (tester) async {
      final fixture = _Fixture()
        ..memberValue = {
          'expiresOn': '2020-01-01',
          'total': '10000.00',
          'used': '2000.00',
          'balance': '8000.00',
          'canDebit': canDebit,
        };
      await _mount(tester, fixture);
      await tap(tester, '山海客户');
      await tap(tester, '会员');
      expect(find.text('期限已结束，余额仍可用'), findsOneWidget);
      expect(find.text('发放权益'), findsNothing);
      if (!canDebit) {
        expect(find.text('登记权益消费'), findsNothing);
        return;
      }
      await tap(tester, '登记权益消费');
      await fill(tester, '消费内容', '一次服务');
      await fill(tester, '扣减原因', '确认服务');
      for (final amount in ['0', '1.001']) {
        await fill(tester, '兑现价值（元）', amount);
        await tap(tester, '确认扣减');
        expect(fixture.debitKeys, isEmpty);
      }
      await fill(tester, '兑现价值（元）', '500.00');
      await tap(tester, '确认扣减');
      await tap(tester, '确认扣减');
      expect(fixture.debitKeys, hasLength(2));
      expect(fixture.debitKeys.toSet(), hasLength(1));
      expect(find.text('7500.00'), findsOneWidget);
    });
  }
  testWidgets('创始人编辑等级和多位负责人，按选择顺序提交首位及全量名单', (tester) async {
    final fixture = _Fixture(founder: true);
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '编辑档案');
    await tap(tester, '普通客户');
    expect(find.text('银卡'), findsNothing);
    await tap(tester, 'VIP客户');
    await tap(tester, '选择我方跟进负责人');
    expect(find.textContaining('加载更多员工'), findsNothing);
    await tap(tester, '技术部');
    await tap(tester, '客户一组');
    await tap(tester, '王同事');
    await tester.enterText(find.byType(TextField).last, '资深顾问');
    await tester.pump(const Duration(milliseconds: 160));
    await tester.pumpAndSettle();
    expect(find.text('王同事'), findsNothing);
    await tap(tester, '陈同事');
    await tap(tester, '确定（2）');
    expect(find.byType(InputChip), findsNWidgets(2));
    await capture(tester, 'customer-owners');
    await tap(tester, '保存档案');
    expect(fixture.savedProfile?['tier'], 'VIP');
    expect(fixture.savedProfile?['ownerIds'], ['p2', 'p1']);
    expect(fixture.savedProfile?['ownerId'], 'p2');
  });

  testWidgets('从表单末尾提交旧版本时自动显示冲突并可核对负责人', (tester) async {
    final fixture = _Fixture(founder: true);
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '编辑档案');
    await tester.ensureVisible(find.text('选择我方跟进负责人'));
    await tester.pumpAndSettle();
    fixture.version++;
    fixture.profile['owners'] = [
      {'id': 'p2', 'name': '王同事'},
    ];
    await tap(tester, '保存档案');
    expect(find.text('读取新版').hitTestable(), findsOneWidget);
    await tap(tester, '读取新版');
    expect(find.textContaining('新版：王同事'), findsOneWidget);
    expect(fixture.savedProfile, isNull);
  });

  testWidgets('员工只读已分享字段，跟进上传失败可重试、提交保留幂等键，附件直接下载', (tester) async {
    final fixture = _Fixture();
    final container = await _mount(tester, fixture, width: 320, scale: 1.5);
    expect(find.text('新增客户'), findsNothing);
    await tap(tester, '山海客户');
    expect(find.text('联系电话'), findsNothing);
    expect(find.text('编辑档案'), findsNothing);
    expect(find.text('会员'), findsNothing);
    await tap(tester, '跟进');
    await tap(tester, '写跟进');
    await tap(tester, '提交审核');
    expect(find.text('请填写本次跟进'), findsOneWidget);
    await tap(tester, '到访接待');
    await tester.enterText(
      find.widgetWithText(TextFormField, '跟进内容'),
      '确认下次活动需求',
    );
    await tap(tester, '添加附件');
    expect(find.text('重试上传'), findsOneWidget);
    await tap(tester, '重试上传');
    expect(fixture.uploads, 2);
    await capture(tester, 'employee-followup-320-large');
    await tap(tester, '提交审核');
    expect(find.text('确认下次活动需求'), findsOneWidget);
    await tap(tester, '提交审核');
    expect(fixture.submitKeys, hasLength(2));
    expect(fixture.submitKeys.toSet(), hasLength(1));
    expect(fixture.progress, isEmpty);
    expect(find.text('待审与近期驳回'), findsOneWidget);
    expect(fixture.pending.single['attachmentIds'], ['file']);
    fixture.progress.add({
      ...fixture.pending.removeLast(),
      'approvedByName': '王经理',
    });
    final refresh = tester
        .widget<RefreshIndicator>(find.byType(RefreshIndicator).last)
        .onRefresh();
    await tester.pumpAndSettle();
    await refresh;
    expect(find.text('审核人：王经理'), findsOneWidget);
    await tap(tester, 'proof.txt');
    expect(find.text('附件已保存'), findsOneWidget);
    container.read(sessionProvider.notifier).state = const Session(
      id: 'another',
      token: 'other',
    );
    await tester.pumpAndSettle();
    expect(find.text('确认下次活动需求'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('创始人追加独立分享，回执丢失后重试不复制或覆盖历史范围', (tester) async {
    final fixture = _Fixture(founder: true)
      ..failEntry = true
      ..loseReceipt = true;
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '新增资料');
    await tester.enterText(find.widgetWithText(TextFormField, '资料名称'), '服务喜好');
    await tester.enterText(
      find.widgetWithText(TextFormField, '资料内容'),
      '偏好安静的座位',
    );
    await tap(tester, '保存');
    await tap(tester, '保存');
    expect(fixture.entryKeys.toSet(), hasLength(1));
    expect(find.text('偏好安静的座位'), findsOneWidget);
    await capture(tester, 'founder-profile-390');
    await tap(tester, '分享资料');
    expect(find.textContaining('委派'), findsNothing);
    expect(find.textContaining('加载更多同事'), findsNothing);
    await tap(tester, '基础身份信息');
    await tap(tester, '客户名称');
    final colleague = find.widgetWithText(CheckboxListTile, '陈同事');
    expect(colleague, findsNothing);
    await tap(tester, '市场部');
    await tap(tester, '客户一组');
    await tester.ensureVisible(colleague);
    expect(find.textContaining('资深顾问'), findsOneWidget);
    await tester.tap(colleague);
    await tester.pumpAndSettle();
    await tap(tester, '技术部');
    await tap(tester, '客户一组');
    await tap(tester, '王同事');
    await capture(tester, 'share-colleagues-organization-tree-390');
    await fill(tester, '共享原因', '协作跟进');
    await capture(tester, 'share-selection-390');
    await tap(tester, '分享给2位同事');
    await tap(tester, '分享给2位同事');
    expect(fixture.permissions, {
      'p1': {'field:phone'},
    });
    expect(fixture.grantWrites.map((w) => w['resources']), [
      ['field:name'],
      ['field:name'],
    ]);
    expect(fixture.grantWrites.map((w) => w['recipientId']), ['p1', 'p2']);
    expect(fixture.shareKeys.take(2).toSet(), hasLength(1));
    expect(fixture.grantWrites.map((w) => w['version']), [2, 3]);
    expect(tester.takeException(), isNull);
  });

  for (final revoke in [false, true]) {
    testWidgets('系统选文件返回先复核权限：${revoke ? "失权清空且不上传" : "保留跟进草稿"}', (
      tester,
    ) async {
      final picked = Completer<void>();
      final fixture = _Fixture();
      await _mount(tester, fixture, whilePicking: () => picked.future);
      await tap(tester, '山海客户');
      await tap(tester, '跟进');
      await tap(tester, '写跟进');
      await tester.enterText(
        find.widgetWithText(TextFormField, '跟进内容'),
        '跟进草稿',
      );
      await tap(tester, '添加附件');
      final lifecycle = tester.binding.handleAppLifecycleStateChanged;
      lifecycle(AppLifecycleState.inactive);
      lifecycle(AppLifecycleState.hidden);
      lifecycle(AppLifecycleState.paused);
      fixture.canAppend = !revoke;
      picked.complete();
      await tester.pump();
      expect(fixture.uploads, 0);
      lifecycle(AppLifecycleState.hidden);
      lifecycle(AppLifecycleState.inactive);
      lifecycle(AppLifecycleState.resumed);
      await tester.pumpAndSettle();
      expect(find.text('跟进草稿'), revoke ? findsNothing : findsOneWidget);
      expect(fixture.uploads, revoke ? 0 : 1);
    });
  }

  testWidgets('跟进退出前确认，取消退出保留输入', (tester) async {
    await _mount(tester, _Fixture());
    await tap(tester, '山海客户');
    await tap(tester, '跟进');
    await tap(tester, '写跟进');
    await tester.enterText(
      find.widgetWithText(TextFormField, '本次跟进'),
      '尚未提交的跟进',
    );
    await tap(tester, '‹');
    expect(find.text('放弃这次跟进？'), findsOneWidget);
    await tap(tester, '取消');
    expect(find.text('尚未提交的跟进'), findsOneWidget);
    await tap(tester, '‹');
    await tap(tester, '放弃跟进');
    expect(find.text('尚未提交的跟进'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('员工只提交授权字段并可撤回，档案旧值保持不变', (tester) async {
    final fixture = _Fixture(editable: true);
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '申请修改资料');
    expect(find.widgetWithText(TextFormField, '联系电话'), findsNothing);
    expect(find.text('old-wx'), findsOneWidget);
    await tester.enterText(find.widgetWithText(TextFormField, '微信号'), 'new-wx');
    await tester.enterText(find.widgetWithText(TextFormField, '修改理由'), '确认新号码');
    await tap(tester, '提交审核');
    expect(fixture.changeKey, isNotEmpty);
    expect(fixture.changeRequest, {
      'changeType': 'PROFILE',
      'expectedVersion': 1,
      'reason': '确认新号码',
      'changes': {'wechat': 'new-wx'},
    });
    expect(find.text('old-wx'), findsOneWidget);
    expect(find.text('new-wx'), findsNothing);
    await tap(tester, '我的修改申请');
    await tap(tester, '撤回');
    expect(fixture.withdrawn, isTrue);
    expect(find.text('已撤回或失效'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('分享冲突保留选择，明确回读后才允许再次提交', (tester) async {
    final fixture = _Fixture(founder: true)..failGrant = true;
    await _mount(tester, fixture, width: 320, scale: 1.5);
    await tap(tester, '山海客户');
    await tap(tester, '分享资料');
    await tap(tester, '基础身份信息');
    await tap(tester, '客户名称');
    await tap(tester, '技术部');
    await tap(tester, '客户一组');
    await tap(tester, '王同事');
    await fill(tester, '共享原因', '限时协作');
    await tap(tester, '分享给1位同事');
    expect(find.text('核对最新权限'), findsOneWidget);
    expect(fixture.grantWrites, isEmpty);
    await tap(tester, '核对最新权限');
    await tap(tester, '分享给1位同事');
    expect(fixture.grantWrites.single['version'], 2);
    expect(fixture.grantWrites.single['resources'], ['field:name']);
    expect(fixture.grantWrites.single['reason'], '限时协作');
    expect(tester.takeException(), isNull);
  });

  testWidgets('员工核对授权投影后才用新版本提交，仅保留本人修改的字段', (tester) async {
    final fixture = _Fixture(editable: true)
      ..changeConflict = true
      ..editableOverride = ['wechat', 'note'];
    await _mount(tester, fixture, width: 320, scale: 1.5);
    await tap(tester, '山海客户');
    await tap(tester, '申请修改资料');
    await fill(tester, '微信号', 'draft-wx');
    await fill(tester, '修改理由', '客户已确认');
    await tap(tester, '提交审核');
    expect(find.text('server-wx'), findsOneWidget);
    expect(find.text('draft-wx'), findsOneWidget);
    await tap(tester, '提交审核');
    expect(fixture.changeRequest, isNull);
    await tap(tester, '已核对，继续编辑');
    await tap(tester, '提交审核');
    expect(fixture.changeRequest, {
      'changeType': 'PROFILE',
      'expectedVersion': 2,
      'reason': '客户已确认',
      'changes': {'wechat': 'draft-wx'},
    });
    expect(fixture.changeKeys.toSet(), hasLength(2));
    expect(tester.takeException(), isNull);
  });

  testWidgets('版本冲突后权限变窄，即使仍可看客户也销毁失权字段及草稿', (tester) async {
    final fixture = _Fixture(editable: true)
      ..changeConflict = true
      ..loseField = true;
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '申请修改资料');
    await fill(tester, '微信号', 'private-wx');
    await fill(tester, '修改理由', 'private-reason');
    await tap(tester, '提交审核');
    expect(find.text('private-wx'), findsNothing);
    expect(find.text('private-reason'), findsNothing);
    expect(find.text('server-wx'), findsNothing);
    expect(fixture.changeRequest, isNull);
    expect(tester.takeException(), isNull);
  });

  testWidgets('客户授权到期时清除草稿上打开的日期选择器', (tester) async {
    final fixture = _Fixture(editable: true)
      ..lifetimeSeconds = 30
      ..editableOverride = ['birthDate', 'wechat'];
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '申请修改资料');
    await fill(tester, '微信号', 'private-wx');
    final date = find.widgetWithText(TextField, '生日');
    await tester.ensureVisible(date);
    await tester.tap(date);
    await tester.pumpAndSettle();
    expect(find.text('选择生日'), findsOneWidget);
    fixture.expired = true;
    await tester.pump(const Duration(seconds: 31));
    await tester.pumpAndSettle();
    expect(find.text('选择生日'), findsNothing);
    expect(find.text('private-wx'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('联系人被重新排序后，以同一联系人编号提交并保留他人修改', (tester) async {
    final fixture = _Fixture()
      ..changeConflict = true
      ..editableOverride = ['contacts'];
    fixture.profile.addAll({
      'kind': 'ENTERPRISE',
      'contacts': [
        {'id': 'c1', 'name': '联系人甲', 'role': '原职务'},
        {'id': 'c2', 'name': '联系人乙'},
      ],
    });
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '申请修改此联系人');
    await fill(tester, '职务', '新职务');
    await fill(tester, '修改理由', '人工核实');
    await tap(tester, '提交审核');
    await tap(tester, '已核对，继续编辑');
    await tap(tester, '提交审核');
    expect(fixture.changeRequest?['changes']?['contacts'], [
      {'id': 'c2', 'name': '联系人乙', 'note': '最新备注'},
      {'id': 'c1', 'name': '联系人甲', 'role': '新职务', 'note': '最新备注'},
    ]);
    expect(tester.takeException(), isNull);
  });

  testWidgets('到期销毁打开的客户草稿，回读被拒绝不再展示旧值', (tester) async {
    final fixture = _Fixture(editable: true)..lifetimeSeconds = 30;
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '申请修改资料');
    await tester.enterText(
      find.widgetWithText(TextFormField, '微信号'),
      'private-draft',
    );
    fixture.expired = true;
    await tester.pump(const Duration(seconds: 31));
    await tester.pumpAndSettle();
    expect(find.text('private-draft'), findsNothing);
    expect(find.text('old-wx'), findsNothing);
    expect(find.text('提交审核'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('名称目录独立申请只读，不附带写权限或委派权限', (tester) async {
    final fixture = _Fixture()..canAppend = false;
    await _mount(tester, fixture);
    expect(find.text('未分享客户'), findsNothing);
    await tap(tester, '申请访问客户');
    await tap(tester, '未分享客户');
    await tap(tester, '联系方式与地址');
    expect(find.textContaining('13800000000'), findsNothing);
    await tap(tester, '联系电话');
    await fill(tester, '申请原因', '联系客户');
    await tap(tester, '提交读取申请');
    expect(fixture.accessRequest, {
      'resources': ['field:phone'],
      'reason': '联系客户',
      'endsAt': null,
    });
    expect(tester.takeException(), isNull);
  });
  testWidgets('读取申请未选范围或未填原因不能提交，只勾微信按文本提交', (tester) async {
    final fixture = _Fixture();
    await _mount(tester, fixture);
    await tap(tester, '申请访问客户');
    await tap(tester, '未分享客户');
    await tap(tester, '提交读取申请');
    expect(fixture.accessRequest, isNull);
    await tap(tester, '联系方式与地址');
    await tap(tester, '微信号');
    await tap(tester, '提交读取申请');
    expect(fixture.accessRequest, isNull);
    await fill(tester, '申请原因', '测试联系资料核对');
    await tap(tester, '提交读取申请');
    expect(fixture.accessRequest?['resources'], ['field:wechat']);
    expect(fixture.accessRequest?['reason'], '测试联系资料核对');
    expect(tester.takeException(), isNull);
  });
  testWidgets('我的线下活动只回读本人负责与参与的记录，不出现登记入口', (tester) async {
    final fixture = _Fixture()
      ..participationRecord = {
        'id': 'participation',
        'kind': 'COMPANY_VISIT',
        'title': '批号-参访',
        'businessDate': '2026-12-10',
        'customerId': 'c',
        'customerName': '山海客户',
        'ownerName': '本人',
        'participantDetails': [],
        'activityStatus': 'SCHEDULED',
        'deliveryStatus': 'PENDING',
      };
    await _mount(tester, fixture, home: const MyOfflineActivitiesPage());
    expect(fixture.deliveryQuery['employeeId'], 'user');
    expect(fixture.deliveryQuery.containsKey('customerId'), isFalse);
    expect(find.text('批号-参访'), findsOneWidget);
    expect(find.textContaining('山海客户'), findsWidgets);
    expect(find.textContaining('2026-12-10'), findsWidgets);
    expect(find.textContaining('活动待结束'), findsOneWidget);
    expect(find.text('登记线下业务'), findsNothing);
    await tap(tester, '批号-参访');
    expect(find.text('业务资料'), findsOneWidget);
    expect(find.text('业务负责人'), findsOneWidget);
    expect(find.text('参与员工'), findsOneWidget);
    expect(find.text('本人'), findsOneWidget);
    expect(find.text('修改资料'), findsNothing);
    expect(tester.takeException(), isNull);
  });
}
