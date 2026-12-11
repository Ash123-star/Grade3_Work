import 'support/test_fonts.dart';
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
  bool readParticipations = false;
  Map<String, dynamic>? legacyMember;
  Map<String, dynamic>? participationRecord;
  final debitKeys = <String>[];
  final participationKeys = <String>[];
  Map<String, dynamic>? participationCommand;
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
  final permissions = <String, Set<String>>{
    'p1': {'field:phone'},
  };
  final entries = <Map<String, dynamic>>[];
  final progress = <Map<String, dynamic>>[];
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
          'expectedVersion': version,
          'editableFields': editableOverride ?? (editable ? ['wechat'] : []),
          'canAppendProgress': canAppend,
          'canRegisterParticipation': canAppend,
          'canReadParticipations': readParticipations,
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
      case ('POST', '/customers/c/participations'):
        participationKeys.add(r.headers['Idempotency-Key'] as String);
        participationCommand = Map<String, dynamic>.from(r.data as Map);
        if (participationKeys.length == 1) {
          fail(503, 'TRY_AGAIN');
          return;
        }
        ok({'id': 'participation', 'transactionId': 'joint-debit'}, 201);
        participationRecord = {
          ...Map<String, dynamic>.from(
            participationCommand!['participation'] as Map,
          ),
          'id': 'participation',
          'customerId': 'c',
          'customerName': '山海客户',
          'customerStatus': 'ACTIVE',
          'version': 1,
          'ownerName': '本人',
          'participantDetails': [],
          'activityStatus': 'SCHEDULED',
          'deliveryStatus': 'PENDING',
          'canRequestEdit': true,
        };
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
      case ('GET', '/customers/c/tasks'):
        ok({
          'items': [
            {
              'id': 't',
              'title': '接待任务',
              'phase': 'RECEIVED',
              'ownerName': '负责人',
            },
          ],
          'total': 1,
        });
      case ('GET', '/tasks/t'):
        ok({
          'id': 't',
          'title': '接待任务',
          'participants': [],
          'fields': {'content': '核对接待名单'},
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
        progress.add({
          ...r.data as Map<String, dynamic>,
          'id': 'prg',
          'createdAt': '2026-11-28T00:00:00Z',
          'attachments': [
            {'id': 'file', 'filename': 'proof.txt', 'size': 5},
          ],
        });
        ok(progress.last, 201);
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
      attachmentPickerProvider.overrideWithValue(
        (_) async => [
          SelectedAttachment(
            'proof.txt',
            Uint8List.fromList('proof'.codeUnits),
          ),
        ],
      ),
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
  testWidgets('员工参与与扣款联合提交，非法金额拦截且失败重试保留幂等键', (tester) async {
    final fixture = _Fixture()..memberValue = {'canDebit': true};
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '跟进');
    await tap(tester, '登记客户参与');
    await tap(tester, '业务类型');
    await tap(tester, '沙龙');
    await fill(tester, '业务标题', '参与沙龙');
    await tap(tester, '选择业务日期');
    await tap(tester, '确定');
    await tap(tester, '选择业务负责人');
    expect(find.text('本人'), findsNothing);
    await tap(tester, '运营部');
    await tap(tester, '客户一组');
    await tap(tester, '本人');
    await tap(tester, '选择参与员工');
    await tap(tester, '市场部');
    await tap(tester, '客户一组');
    await tap(tester, '陈同事');
    await fill(tester, '搜索姓名、部门或团队', '技术部');
    await tester.testTextInput.receiveAction(TextInputAction.search);
    await tester.pump(const Duration(milliseconds: 200));
    await tester.pumpAndSettle();
    await tap(tester, '王同事');
    await tap(tester, '确定（2）');
    await tap(tester, '同时登记会员消费');
    await fill(tester, '兑现价值（元）', '0');
    await fill(tester, '扣减原因', '已确认兑现');
    await tap(tester, '登记');
    expect(fixture.participationKeys, isEmpty);
    await fill(tester, '兑现价值（元）', '12.50');
    await tap(tester, '登记');
    await tap(tester, '登记');
    expect(fixture.participationKeys, hasLength(2));
    expect(fixture.participationKeys.toSet(), hasLength(1));
    expect((fixture.participationCommand!['debit'] as Map)['amount'], '12.50');
    expect(
      (fixture.participationCommand!['participation'] as Map)['ownerId'],
      'user',
    );
    expect(fixture.debitKeys, isEmpty);
    expect(
      (fixture.participationCommand!['participation'] as Map)['participants'],
      ['p1', 'p2'],
    );
  });
  testWidgets('参与附件失败可重试，员工从客户回读并按客户审核链申请修改和撤回', (tester) async {
    final fixture = _Fixture()..readParticipations = true;
    await _mount(tester, fixture);
    await tap(tester, '山海客户');
    await tap(tester, '业务');
    expect(find.text('商城订单'), findsNothing);
    await tap(tester, '登记线下业务');
    await tap(tester, '业务类型');
    await tap(tester, '沙龙');
    await fill(tester, '业务标题', '参与记录验收');
    await fill(tester, '地点（选填）', '合成会场');
    await fill(tester, '实际结果／说明（选填）', '已完成服务');
    await tap(tester, '选择业务日期');
    await tap(tester, '确定');
    await tap(tester, '选择业务负责人');
    await tap(tester, '运营部');
    await tap(tester, '客户一组');
    await tap(tester, '本人');
    await tap(tester, '添加参与附件');
    await tap(tester, '登记');
    expect(fixture.participationKeys, isEmpty);
    final retry = find.byTooltip('重试上传');
    await tester.ensureVisible(retry);
    await tester.tap(retry);
    await tester.pumpAndSettle();
    await tap(tester, '登记');
    await tap(tester, '登记');
    final participation = fixture.participationCommand!['participation'] as Map;
    expect(participation['location'], '合成会场');
    expect(participation['outcome'], '已完成服务');
    expect(participation['attachmentIds'], ['file']);
    expect(find.text('参与记录验收'), findsWidgets);
    await tap(tester, '修改资料');
    await fill(tester, '业务标题', '拟修改参与内容');
    await fill(tester, '申请理由', '请负责人核对');
    await tap(tester, '提交审核');
    expect(fixture.changeRequest!['changeType'], 'PARTICIPATION_UPDATE');
    expect(fixture.changeRequest!['deliveryId'], 'participation');
    expect((fixture.changeRequest!['changes'] as Map)['title'], '拟修改参与内容');
    expect(find.text('修改资料待审，正式记录尚未改变。'), findsOneWidget);
    await tap(tester, '撤回申请');
    expect(fixture.withdrawn, isTrue);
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
    await tap(tester, '提交跟进');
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
    await tap(tester, '提交跟进');
    expect(find.text('确认下次活动需求'), findsOneWidget);
    await tap(tester, '提交跟进');
    expect(fixture.submitKeys, hasLength(2));
    expect(fixture.submitKeys.toSet(), hasLength(1));
    expect(fixture.progress.single['attachmentIds'], ['file']);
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
    await tap(tester, '客户名称');
    final colleague = find.widgetWithText(CheckboxListTile, '陈同事');
    expect(colleague, findsNothing);
    await tap(tester, '市场部');
    await tap(tester, '客户一组');
    await tester.ensureVisible(colleague);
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

  testWidgets('客户内打开的关联任务只读，到期后清除已打开的任务正文', (tester) async {
    final fixture = _Fixture()..lifetimeSeconds = 30;
    await _mount(tester, fixture, width: 320, scale: 1.5);
    await tap(tester, '山海客户');
    await tap(tester, '任务');
    await tap(tester, '接待任务');
    expect(find.text('核对接待名单'), findsOneWidget);
    expect(find.text('派发任务'), findsNothing);
    fixture.expired = true;
    await tester.pump(const Duration(seconds: 31));
    await tester.pumpAndSettle();
    expect(find.text('核对接待名单'), findsNothing);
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
