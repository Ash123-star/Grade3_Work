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
  bool rich = false;
  int version = 1, uploads = 0;
  bool failUpload = true, failSubmit = true, failGrant = false;
  bool failEntry = false;
  bool changeConflict = false, loseField = false;
  Map<String, dynamic>? memberValue;
  bool historyOnly = false;
  List<Map<String, dynamic>>? periods;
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
  final directoryQueries = <Map<String, String>>[];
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
      case ('GET', '/customers/followup-plans'):
        ok([
          {
            'customerId': 'c',
            'overdue': true,
            'nextFollowUpAt': '2024-01-01T00:00:00Z',
          },
        ]);
      case ('GET', '/customers/c/tasks/linked-task'):
        ok({
          'id': 'linked-task',
          'title': '核对报价',
          'issuer_id': 'founder',
          'phase': 'ACCEPTED',
          'readOnly': true,
          'participants': [
            {'id': 'employee', 'name': '小王'},
          ],
          'fields': {'content': '核对客户报价与交付边界'},
          'events': [],
        });
      case ('GET', '/customers/c/tasks'):
        ok({
          'items': [
            {
              'title': '核对报价',
              'id': 'linked-task',
              'participants': [
                {'id': 'employee', 'name': '小王'},
              ],
              'phase': 'ACCEPTED',
              'deadline': '2026-12-19T00:00:00Z',
            },
          ],
          'total': 1,
        });
      case ('GET', '/customers'):
        directoryQueries.add({
          for (final e in r.queryParameters.entries) e.key: '${e.value}',
        });
        if (r.queryParameters['silentDays'] == '30') {
          ok({'items': <Map<String, dynamic>>[], 'total': 0});
          return;
        }
        ok({
          'items': [
            profile,
            if (rich) ...[
              for (final (i, name) in [
                '禾屿设计工作室',
                '周知夏',
                '青山文化传媒',
                '陈一帆',
                '橙子影业',
                '顾言',
              ].indexed)
                {
                  'id': 'demo$i',
                  'name': name,
                  'kind': i.isEven ? 'ENTERPRISE' : 'INDIVIDUAL',
                  'updatedAt': '2026-12-15T09:00:00Z',
                  'member': i == 1 || i == 2,
                  if (i == 0) 'industry': '空间设计',
                },
            ],
          ],
          'total': rich ? 7 : 1,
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
      case ('POST', '/customers/c/access-requests'):
        accessRequest = Map<String, dynamic>.from(r.data as Map);
        ok({'reviewId': 'read-review', 'reviewerConfigured': true}, 202);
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
          if (periods != null) ...{
            'memberHistory': periods,
            'memberValueEnabled': true,
          },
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
      case ('GET', '/reviews') when r.queryParameters['customerQueue'] == 'mine':
        ok({
          'items': [
            if (changeRequest != null)
              {
                'id': 'review',
                'kind': 'CUSTOMER_UPDATE',
                'status': withdrawn ? 'SUPERSEDED' : 'PENDING',
              },
          ],
          'total': changeRequest == null ? 0 : 1,
        });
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
      case ('GET', '/attachments/file/preview'):
        ok({
          'id': 'file',
          'filename': 'proof.txt',
          'contentType': 'text/plain',
          'sizeBytes': 5,
          'previewAvailable': true,
          'kind': 'TEXT',
          'text': 'proof',
          'truncated': false,
        });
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
    await expectLater(api.allPeople(), throwsA(isA<Exception>()));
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
    expect(find.text('会员权益'), findsWidgets);
    expect(find.text('legacy-member'), findsOneWidget);
    expect(find.text('会员等级'), findsNothing);
    expect(find.text('绑定会员'), findsNothing);
    expect(find.text('编辑会员'), findsNothing);
  });
  testWidgets('会员权益只显示一份，不展示历史或默认开放扣减', (tester) async {
    final fixture = _Fixture()
      ..memberValue = {
        'memberNo': 'M-999',
        'endsOn': '2027-01-31',
        'balance': '800.00',
      }
      ..periods = [
        {'startsOn': '2025-02-01', 'endsOn': '2026-01-31', 'memberNo': 'M-123'},
      ];
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    expect(find.text('会员权益'), findsWidgets);
    expect(find.text('2027-01-31'), findsOneWidget);
    expect(find.text('会员历史'), findsNothing);
    expect(find.text('M-999'), findsOneWidget);
    expect(find.text('M-123'), findsNothing);
    expect(find.text('登记权益消费'), findsNothing);
  });
  testWidgets('只有历史权限不显示会员卡或扣款入口', (tester) async {
    await _mount(tester, _Fixture()..historyOnly = true);
    await tap(tester, '山海客户');
    expect(find.text('会员权益'), findsNothing);
    expect(find.text('登记权益消费'), findsNothing);
  });
  testWidgets('过期余额不结转，不展示消费按钮', (tester) async {
    await _mount(
      tester,
      _Fixture()
        ..memberValue = {
          'expiresOn': '2020-01-01',
          'balance': '500.00',
          'canDebit': true,
        },
    );
    await tap(tester, '山海客户');
    expect(find.text('已到期'), findsOneWidget);
    expect(find.text('500.00'), findsNothing);
    expect(find.text('登记权益消费'), findsNothing);
  });
  for (final canDebit in [false, true]) {
    testWidgets('会员有效时仅只读展示余额，不暴露已退役的移动端手工扣减入口（canDebit=$canDebit）', (
      tester,
    ) async {
      final fixture = _Fixture()
        ..memberValue = {
          'expiresOn': '2099-01-01',
          'total': '10000.00',
          'used': '2000.00',
          'balance': '8000.00',
          'canDebit': canDebit,
        };
      await _mount(tester, fixture);
      await tap(tester, '山海客户');
      expect(find.text('会员权益'), findsWidgets);
      expect(find.text('8000.00'), findsOneWidget);
      expect(find.text('期限已结束，余额仍可用'), findsNothing);
      expect(find.text('发放权益'), findsNothing);
      expect(find.text('登记权益消费'), findsNothing);
      expect(fixture.debitKeys, isEmpty);
    });
  }
  testWidgets('跟进退出保留草稿，再次进入可恢复，放弃后清空', (t) async {
    await _mount(t, _Fixture());
    await tap(t, '山海客户');
    await tap(t, '写跟进');
    await fill(t, '本次跟进', '保存一份草稿');
    await tap(t, '‹');
    await tap(t, '保存草稿并返回');
    await tap(t, '写跟进');
    expect(find.text('保存一份草稿'), findsOneWidget);
    await tap(t, '‹');
    await tap(t, '放弃跟进');
    await tap(t, '写跟进');
    expect(find.text('保存一份草稿'), findsNothing);
  });
  testWidgets('员工快捷筛选使用服务端未跟进天数，清除后恢复目录', (t) async {
    final fixture = _Fixture()..canAppend = false;
    await _mount(t, fixture, width: 390);
    expect(find.text('我负责的'), findsNothing);
    await tap(t, '30 天未跟进');
    expect(fixture.directoryQueries.last['silentDays'], '30');
    expect(find.text('山海客户'), findsNothing);
    expect(find.text('没有找到匹配客户'), findsOneWidget);
    await tap(t, '清除筛选');
    expect(find.text('山海客户'), findsOneWidget);
    await tap(t, '7 天未跟进');
    expect(fixture.directoryQueries.last['silentDays'], '7');
    expect(find.text('山海客户'), findsOneWidget);
  });

  testWidgets('手绘目录含多种身份，失效筛选可清除', (t) async {
    final fixture = _Fixture(founder: true)..rich = true;
    fixture.profile.addAll({
      'kind': 'INDIVIDUAL',
      'member': true,
      'ownerName': '陈晨',
    });
    await _mount(t, fixture, width: 390);
    await capture(t, 'directory-full');
    await tap(t, '今日跟进');
    expect(find.text('没有找到匹配客户'), findsOneWidget);
    await tap(t, '清除筛选');
    expect(find.text('禾屿设计工作室'), findsOneWidget);
    await t.tap(find.text('会员').first);
    await t.pumpAndSettle();
    expect(find.text('橙子影业'), findsNothing);
    expect(find.text('周知夏'), findsOneWidget);
  });
  testWidgets('档案不再写等级和对接人，允许跟进从授权获得', (tester) async {
    final fixture = _Fixture(founder: true);
    await _mount(tester, fixture);
    await capture(tester, 'directory');
    expect(find.text('跟进日程'), findsNothing);
    await tap(tester, '已逾期');
    await tap(tester, '山海客户');
    await tap(tester, '关联任务');
    await tap(tester, '核对报价');
    expect(find.text('小王'), findsOneWidget);
    await tap(tester, '查看详情');
    expect(find.text('任务详情'), findsOneWidget);
    expect(find.text('核对客户报价与交付边界'), findsOneWidget);
    expect(find.byKey(const ValueKey('task-detail-pin')), findsNothing);
    await tester.tap(find.byTooltip('返回').last);
    await tester.pumpAndSettle();
    expect(find.text('关联任务仅供查看'), findsOneWidget);
    expect(find.text('我方跟进负责人'), findsNothing);
    await tap(tester, '客户资料');
    await tap(tester, '编辑档案');
    expect(find.text('选择我方跟进负责人'), findsNothing);
    expect(find.text('VIP客户'), findsNothing);
    await fill(tester, '职业', '设计师');
    await tap(tester, '保存档案');
    expect(fixture.savedProfile?['occupation'], '设计师');
    for (final k in ['tier', 'ownerIds', 'ownerId']) {
      expect(fixture.savedProfile!.containsKey(k), isFalse);
    }
  });
  testWidgets('跟进预设不含任务和会员权限，部门批选只提交所选人', (tester) async {
    final fixture = _Fixture(founder: true);
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '分享授权');
    await tester.tap(find.bySemanticsLabel('全选技术部').first);
    await tester.pumpAndSettle();
    await tap(tester, '下一步');
    await tap(tester, '跟进记录');
    await tester.ensureVisible(find.text('基础查看'));
    await tester.pumpAndSettle();
    expect(find.text('允许查看后续新增内容'), findsOneWidget);
    await capture(tester, 'preset');
    await fill(tester, '共享原因', '跟进客户');
    await tap(tester, '核对授权');
    await tap(tester, '分享给1位同事');
    final w = fixture.grantWrites.single;
    expect(w['recipientId'], 'p2');
    expect(w['resources'], contains('collection:progress'));
    expect(w['resources'], isNot(contains('collection:followup')));
    expect(w['resources'], isNot(contains('collection:tasks')));
    expect(w['resources'], isNot(contains('collection:memberSummary')));
    expect(w['includeFuture'], isFalse);
  });
  testWidgets('分享后续新增内容由独立开关控制', (tester) async {
    final fixture = _Fixture(founder: true);
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '分享授权');
    await tester.tap(find.bySemanticsLabel('全选技术部').first);
    await tester.pumpAndSettle();
    await tap(tester, '下一步');
    await tap(tester, '基础查看');
    await tap(tester, '允许查看后续新增内容');
    await fill(tester, '共享原因', '持续跟进');
    await tap(tester, '核对授权');
    await tap(tester, '分享给1位同事');
    final w = fixture.grantWrites.single;
    expect(w['includeFuture'], isTrue);
    expect(w['resources'], isNot(contains('collection:followup')));
  });
  testWidgets('从表单末尾提交旧版本时自动显示冲突并可核对负责人', (tester) async {
    final fixture = _Fixture(founder: true);
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '编辑档案');
    await tester.ensureVisible(find.text('对接员工由分享授权自动更新。'));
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

  testWidgets('客户档案位于会员权益之前，对接员工按列表展示并可展开', (tester) async {
    final fixture = _Fixture()
      ..memberValue = {
        'memberNo': 'M-999',
        'endsOn': '2099-01-31',
        'balance': '800.00',
      }
      ..profile.addAll({
        'owners': [
          for (final (i, name) in ['陈晨', '李然', '周舟', '吴桐', '方圆'].indexed)
            {'id': 'p$i', 'name': name, 'positionLabel': '顾问'},
        ],
      });
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    expect(
      tester.getTopLeft(find.text('客户档案')).dy,
      lessThan(tester.getTopLeft(find.text('会员权益')).dy),
    );
    expect(
      tester.getTopLeft(find.text('会员权益')).dy,
      lessThan(tester.getTopLeft(find.text('补充资料')).dy),
    );
    expect(find.text('陈晨'), findsOneWidget);
    expect(find.text('吴桐'), findsOneWidget);
    expect(find.text('方圆'), findsNothing);
    await tap(tester, '展开全部 5 人');
    expect(find.text('方圆'), findsOneWidget);
    await tap(tester, '收起');
    expect(find.text('方圆'), findsNothing);
  });

  testWidgets('跟进附件内嵌展示区区分文件类型并提供预览入口', (tester) async {
    final fixture = _Fixture();
    fixture.progress.add({
      'id': 'prg1',
      'stage': '首次沟通',
      'note': '发送资料',
      'actorName': '本人',
      'createdAt': '2026-12-01T00:00:00Z',
      'approvedByName': '王经理',
      'attachments': [
        {'id': 'pdf1', 'filename': '合同.pdf', 'size': 10},
        {'id': 'doc1', 'filename': '方案.docx', 'size': 10},
      ],
    });
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '跟进记录');
    expect(find.text('合同.pdf'), findsOneWidget);
    expect(find.text('PDF'), findsNWidgets(2));
    expect(find.text('方案.docx'), findsOneWidget);
    expect(find.text('W'), findsOneWidget);
    expect(find.bySemanticsLabel('预览附件 合同.pdf'), findsOneWidget);
  });

  testWidgets('员工只读已分享字段，跟进上传失败可重试、提交保留幂等键，附件直接下载', (tester) async {
    final fixture = _Fixture();
    final container = await _mount(tester, fixture, width: 320, scale: 1.5);
    expect(find.text('新增客户'), findsNothing);
    await tap(tester, '山海客户');
    expect(find.text('联系电话'), findsNothing);
    expect(find.text('编辑档案'), findsNothing);
    expect(find.text('会员'), findsNothing);
    await tap(tester, '跟进记录');
    await tap(tester, '写跟进');
    await tap(tester, '提交审核');
    expect(find.text('请填写本次跟进'), findsOneWidget);
    await tap(tester, '到访接待');
    await tester.enterText(
      find.widgetWithText(TextFormField, '跟进内容'),
      '确认下次活动需求',
    );
    // Let the validation message collapse before scrolling to the attachment.
    await tester.pumpAndSettle();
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
    expect(find.text('proof.txt'), findsOneWidget);
    await tap(tester, '查看详情');
    expect(find.text('跟进详情'), findsOneWidget);
    expect(find.text('审核人：王经理'), findsOneWidget);
    await tap(tester, 'proof.txt');
    expect(find.text('附件预览'), findsOneWidget);
    expect(find.text('proof'), findsOneWidget);
    await tester.pump(const Duration(seconds: 5));
    await tester.pumpAndSettle();
    await tap(tester, '下载到本地');
    expect(find.text('附件已保存'), findsWidgets);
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
    await tap(tester, '分享授权');
    expect(find.textContaining('委派'), findsNothing);
    expect(find.textContaining('加载更多同事'), findsNothing);
    final colleague = find.text('陈同事').first;
    expect(find.textContaining('资深顾问'), findsNothing);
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
    await tap(tester, '下一步');
    await tap(tester, '基础身份信息');
    await tap(tester, '客户名称');
    await fill(tester, '共享原因', '协作跟进');
    await capture(tester, 'share-selection-390');
    await tap(tester, '核对授权');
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
      await tap(tester, '跟进记录');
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
    await tap(tester, '跟进记录');
    await tap(tester, '写跟进');
    await tester.enterText(
      find.widgetWithText(TextFormField, '本次跟进'),
      '尚未提交的跟进',
    );
    await tap(tester, '‹');
    expect(find.text('保留这次跟进？'), findsOneWidget);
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
    await tap(tester, '我的申请');
    await tap(tester, '撤回');
    expect(fixture.withdrawn, isTrue);
    expect(find.text('已撤回或失效'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('分享冲突保留选择，明确回读后才允许再次提交', (tester) async {
    final fixture = _Fixture(founder: true)..failGrant = true;
    await _mount(tester, fixture, width: 320, scale: 1.5);
    await tap(tester, '山海客户');
    await tap(tester, '分享授权');
    await tap(tester, '技术部');
    await tap(tester, '客户一组');
    await tap(tester, '王同事');
    await tap(tester, '下一步');
    await tap(tester, '基础身份信息');
    await tap(tester, '客户名称');
    await fill(tester, '共享原因', '限时协作');
    await tap(tester, '核对授权');
    await tap(tester, '分享给1位同事');
    expect(find.text('核对最新权限'), findsOneWidget);
    expect(fixture.grantWrites, isEmpty);
    await tap(tester, '核对最新权限');
    await tap(tester, '分享给1位同事');
    expect(fixture.grantWrites.single['version'], 2);
    expect(fixture.grantWrites.single['resources'], ['field:name']);
    expect(fixture.grantWrites.single['reason'], '限时协作');
    expect(find.text('客户详情'), findsOneWidget);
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

  testWidgets('员工只在已分配客户内申请更多字段，不暴露未分享客户', (tester) async {
    final fixture = _Fixture();
    await _mount(tester, fixture);
    expect(find.text('申请访问客户'), findsNothing);
    expect(find.text('未分享客户'), findsNothing);
    await tap(tester, '山海客户');
    expect(find.text('申请访问客户'), findsNothing);
    await tap(tester, '申请更多字段');
    expect(find.text('客户字段模板'), findsOneWidget);
    expect(find.textContaining('可申请'), findsOneWidget);
    await tap(tester, '基础身份信息');
    expect(find.text('已可见'), findsOneWidget);
    await tap(tester, '联系方式与地址');
    await tap(tester, '联系电话');
    await fill(tester, '申请原因', '联系客户');
    await tap(tester, '提交查看申请');
    expect(fixture.accessRequest, {
      'resources': ['field:phone'],
      'reason': '联系客户',
      'endsAt': null,
    });
    expect(tester.takeException(), isNull);
  });
  testWidgets('字段申请未选范围或未填原因不能提交，只勾微信按文本提交', (tester) async {
    final fixture = _Fixture();
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '申请更多字段');
    await tap(tester, '提交查看申请');
    expect(fixture.accessRequest, isNull);
    await tap(tester, '联系方式与地址');
    await tap(tester, '微信号');
    await tap(tester, '提交查看申请');
    expect(fixture.accessRequest, isNull);
    await fill(tester, '申请原因', '测试联系资料核对');
    await tap(tester, '提交查看申请');
    expect(fixture.accessRequest?['resources'], ['field:wechat']);
    expect(fixture.accessRequest?['reason'], '测试联系资料核对');
    expect(tester.takeException(), isNull);
  });
  testWidgets('申请修改资料时校验客户名称数字与联系电话格式', (tester) async {
    final fixture = _Fixture(editable: true)
      ..editableOverride = ['name', 'phone', 'wechat'];
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    expect(find.text('申请修改资料'), findsOneWidget);
    expect(find.text('申请更多字段'), findsOneWidget);
    expect(
      (tester.getCenter(find.text('申请修改资料')).dy -
              tester.getCenter(find.text('申请更多字段')).dy)
          .abs(),
      lessThan(1),
    );
    await tap(tester, '申请修改资料');
    await tester.enterText(find.widgetWithText(TextFormField, '客户名称'), '山海客户2');
    await tester.enterText(
      find.widgetWithText(TextFormField, '联系电话'),
      '13800138001aaa',
    );
    await tap(tester, '提交审核');
    expect(find.text('客户名称不能包含数字'), findsOneWidget);
    expect(find.text('请输入有效的联系电话'), findsOneWidget);
    expect(fixture.changeRequest, isNull);
    expect(tester.takeException(), isNull);
  });
}
